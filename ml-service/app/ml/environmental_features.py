"""Environmental feature engineering from storm-to-environment mapping links."""

from __future__ import annotations

import math
from datetime import UTC, datetime
from typing import Any

FEATURE_VERSION = "1.0.0"

QUALITY_RANK: dict[str, int] = {
    "EXACT": 3,
    "INTERPOLATED": 2,
    "APPROXIMATE": 1,
    "UNAVAILABLE": 0,
}

VALID_QUALITIES = frozenset(QUALITY_RANK.keys())

SST_CELSIUS_UNITS = frozenset({"degc", "c", "celsius"})
SST_KELVIN_UNITS = frozenset({"k", "kelvin"})
TCHP_UNITS = frozenset({"kj/cm2", "kj/cm^2", "kj cm-2"})

SST_MIN_C = -2.0
SST_MAX_C = 42.0
TCHP_MIN_KJ_CM2 = 0.0
TCHP_MAX_KJ_CM2 = 350.0


def parse_utc(dt: datetime | str) -> datetime:
    """Parse an ISO-8601 string or datetime into a timezone-aware UTC datetime."""
    if isinstance(dt, str):
        dt = datetime.fromisoformat(dt.replace("Z", "+00:00"))
    if dt.tzinfo is None:
        return dt.replace(tzinfo=UTC)
    return dt.astimezone(UTC)


def normalize_sst_to_celsius(value: float, units: str | None) -> float:
    """Convert SST to degrees Celsius and validate physical bounds."""
    if not math.isfinite(value):
        raise ValueError("SST value must be finite.")
    if not units or not units.strip():
        raise ValueError("SST units must not be blank.")
    u = units.strip().lower()
    if u in SST_CELSIUS_UNITS:
        celsius = float(value)
    elif u in SST_KELVIN_UNITS:
        celsius = float(value) - 273.15
    else:
        raise ValueError(f"Unsupported SST units '{units}'.")
    if celsius < SST_MIN_C or celsius > SST_MAX_C:
        raise ValueError(f"SST {celsius:.3f} degC is outside physical bounds [{SST_MIN_C}, {SST_MAX_C}].")
    return round(celsius, 4)


def normalize_tchp(value: float, units: str | None) -> float:
    """Validate TCHP units (kJ/cm^2) and physical bounds."""
    if not math.isfinite(value):
        raise ValueError("TCHP value must be finite.")
    if not units or not units.strip():
        raise ValueError("TCHP units must not be blank.")
    u = units.strip().lower()
    if u not in TCHP_UNITS:
        raise ValueError(f"Unsupported TCHP units '{units}'.")
    val = float(value)
    if val < TCHP_MIN_KJ_CM2 or val > TCHP_MAX_KJ_CM2:
        raise ValueError(f"TCHP {val:.3f} kJ/cm2 is outside physical bounds [{TCHP_MIN_KJ_CM2}, {TCHP_MAX_KJ_CM2}].")
    return round(val, 4)


def _select_best_link(
    candidates: list[dict[str, Any]],
    dataset_type: str,
    obs_time: datetime,
    historical_as_of_mode: bool,
    allow_synthetic: bool,
) -> tuple[dict[str, Any] | None, dict[str, Any]]:
    """Select the highest-quality valid link for a variable, enforcing leakage and synthetic rules."""
    valid_entries: list[tuple[tuple[int, float, float, float], dict[str, Any], float]] = []
    rejected_future_count = 0
    rejected_invalid_count = 0

    for link in candidates:
        if bool(link.get("is_synthetic")) and not allow_synthetic:
            raise ValueError("Synthetic environmental links are prohibited when allow_synthetic is false.")

        quality = str(link.get("match_quality") or "UNAVAILABLE").strip().upper()
        if quality not in VALID_QUALITIES:
            rejected_invalid_count += 1
            continue

        raw_value = link.get("matched_value")
        if quality == "UNAVAILABLE" or raw_value is None:
            continue

        try:
            numeric_val = float(raw_value)
        except (TypeError, ValueError):
            rejected_invalid_count += 1
            continue
        if not math.isfinite(numeric_val):
            rejected_invalid_count += 1
            continue

        raw_env_time = link.get("env_valid_time_utc")
        if raw_env_time is None:
            rejected_invalid_count += 1
            continue
        env_time = parse_utc(raw_env_time)

        # Phase 4: Mandatory historical-as-of future-data leakage protection
        if historical_as_of_mode and env_time > obs_time:
            rejected_future_count += 1
            continue

        try:
            normalized_val = (
                normalize_sst_to_celsius(numeric_val, link.get("units"))
                if dataset_type == "SST"
                else normalize_tchp(numeric_val, link.get("units"))
            )
        except ValueError:
            rejected_invalid_count += 1
            continue

        raw_offset_hours = link.get("temporal_offset_hours")
        offset_hours = (
            float(raw_offset_hours)
            if raw_offset_hours is not None and math.isfinite(float(raw_offset_hours))
            else (env_time - obs_time).total_seconds() / 3600.0
        )
        if historical_as_of_mode and offset_hours > 1e-9:
            rejected_future_count += 1
            continue

        raw_dist = link.get("spatial_distance_km")
        dist_km = (
            float(raw_dist)
            if raw_dist is not None and math.isfinite(float(raw_dist)) and float(raw_dist) >= 0.0
            else float("inf")
        )

        # Rank: higher quality first, smaller |offset| second, earlier timestamp third, smaller distance fourth
        sort_key = (
            -QUALITY_RANK[quality],
            abs(offset_hours),
            env_time.timestamp(),
            dist_km,
        )
        valid_entries.append((sort_key, link, normalized_val))

    meta = {
        "rejected_future_count": rejected_future_count,
        "rejected_invalid_count": rejected_invalid_count,
    }

    if not valid_entries:
        return None, meta

    valid_entries.sort(key=lambda item: item[0])
    _, best_link, best_val = valid_entries[0]
    selected = dict(best_link)
    selected["_normalized_value"] = best_val
    return selected, meta


def extract_environmental_features_batch(
    observations: list[dict[str, Any]],
    historical_as_of_mode: bool = True,
    allow_synthetic: bool = False,
    feature_version: str = FEATURE_VERSION,
) -> dict[str, Any]:
    """Transform mapped storm observations into structured SST/TCHP environmental features.

    Never substitutes zero for missing measurements and enforces historical-as-of
    leakage protection in Python independently of upstream callers.
    """
    if not feature_version or not feature_version.strip():
        raise ValueError("feature_version must not be blank.")

    seen_obs_ids: set[int] = set()
    extracted: list[dict[str, Any]] = []
    complete_count = 0
    partial_count = 0
    unavailable_count = 0
    total_future_rejected = 0
    total_invalid_rejected = 0

    for item in observations:
        obs_id = int(item["storm_observation_id"])
        if obs_id in seen_obs_ids:
            raise ValueError(f"Duplicate storm_observation_id {obs_id} in feature extraction batch.")
        seen_obs_ids.add(obs_id)

        obs_time = parse_utc(item["storm_observation_time_utc"])
        links = item.get("links") or []

        sst_candidates = [
            l for l in links if str(l.get("dataset_type") or "").strip().upper() == "SST"
        ]
        tchp_candidates = [
            l for l in links if str(l.get("dataset_type") or "").strip().upper() == "TCHP"
        ]

        sst_sel, sst_meta = _select_best_link(
            sst_candidates, "SST", obs_time, historical_as_of_mode, allow_synthetic
        )
        tchp_sel, tchp_meta = _select_best_link(
            tchp_candidates, "TCHP", obs_time, historical_as_of_mode, allow_synthetic
        )

        total_future_rejected += sst_meta["rejected_future_count"] + tchp_meta["rejected_future_count"]
        total_invalid_rejected += sst_meta["rejected_invalid_count"] + tchp_meta["rejected_invalid_count"]

        sst_available = sst_sel is not None
        tchp_available = tchp_sel is not None

        if sst_available and tchp_available:
            completeness = "COMPLETE"
            complete_count += 1
        elif sst_available or tchp_available:
            completeness = "PARTIAL"
            partial_count += 1
        else:
            completeness = "UNAVAILABLE"
            unavailable_count += 1

        provenance = {
            "feature_version": feature_version,
            "historical_as_of_mode": historical_as_of_mode,
            "allow_synthetic": allow_synthetic,
            "sst_rejected_future_count": sst_meta["rejected_future_count"],
            "sst_rejected_invalid_count": sst_meta["rejected_invalid_count"],
            "tchp_rejected_future_count": tchp_meta["rejected_future_count"],
            "tchp_rejected_invalid_count": tchp_meta["rejected_invalid_count"],
        }

        extracted.append({
            "storm_observation_id": obs_id,
            "feature_version": feature_version,
            "historical_as_of_mode": historical_as_of_mode,
            "is_synthetic": bool(
                (sst_sel and sst_sel.get("is_synthetic"))
                or (tchp_sel and tchp_sel.get("is_synthetic"))
            ),
            "sst_c": sst_sel["_normalized_value"] if sst_sel else None,
            "sst_available": sst_available,
            "sst_quality": str(sst_sel["match_quality"]).upper() if sst_sel else "UNAVAILABLE",
            "sst_spatial_method": str(sst_sel.get("spatial_method") or "NONE").upper() if sst_sel else "NONE",
            "sst_temporal_method": str(sst_sel.get("temporal_method") or "NONE").upper() if sst_sel else "NONE",
            "sst_distance_km": sst_sel.get("spatial_distance_km") if sst_sel else None,
            "sst_time_offset_hours": sst_sel.get("temporal_offset_hours") if sst_sel else None,
            "sst_env_valid_time_utc": parse_utc(sst_sel["env_valid_time_utc"]).isoformat().replace("+00:00", "Z") if sst_sel else None,
            "sst_link_id": sst_sel.get("link_id") if sst_sel else None,
            "sst_dataset_id": sst_sel.get("dataset_id") if sst_sel else None,
            "sst_source_name": sst_sel.get("source_name") if sst_sel else None,
            "sst_source_version": sst_sel.get("source_version") if sst_sel else None,
            "tchp_kj_cm2": tchp_sel["_normalized_value"] if tchp_sel else None,
            "tchp_available": tchp_available,
            "tchp_quality": str(tchp_sel["match_quality"]).upper() if tchp_sel else "UNAVAILABLE",
            "tchp_spatial_method": str(tchp_sel.get("spatial_method") or "NONE").upper() if tchp_sel else "NONE",
            "tchp_temporal_method": str(tchp_sel.get("temporal_method") or "NONE").upper() if tchp_sel else "NONE",
            "tchp_distance_km": tchp_sel.get("spatial_distance_km") if tchp_sel else None,
            "tchp_time_offset_hours": tchp_sel.get("temporal_offset_hours") if tchp_sel else None,
            "tchp_env_valid_time_utc": parse_utc(tchp_sel["env_valid_time_utc"]).isoformat().replace("+00:00", "Z") if tchp_sel else None,
            "tchp_link_id": tchp_sel.get("link_id") if tchp_sel else None,
            "tchp_dataset_id": tchp_sel.get("dataset_id") if tchp_sel else None,
            "tchp_source_name": tchp_sel.get("source_name") if tchp_sel else None,
            "tchp_source_version": tchp_sel.get("source_version") if tchp_sel else None,
            "feature_completeness": completeness,
            "provenance": provenance,
        })

    return {
        "feature_version": feature_version,
        "historical_as_of_mode": historical_as_of_mode,
        "allow_synthetic": allow_synthetic,
        "observations_evaluated": len(extracted),
        "complete_count": complete_count,
        "partial_count": partial_count,
        "unavailable_count": unavailable_count,
        "future_observations_rejected": total_future_rejected,
        "invalid_observations_rejected": total_invalid_rejected,
        "features": extracted,
    }
