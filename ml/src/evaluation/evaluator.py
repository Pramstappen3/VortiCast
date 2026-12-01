"""Model evaluation metrics and structured JSON report exporter."""

import json
import math
import uuid
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

import numpy as np


def haversine_distance_km(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Calculates great-circle distance in kilometers between two coordinates."""
    r = 6371.0
    phi1, phi2 = math.radians(lat1), math.radians(lat2)
    dphi = math.radians(lat2 - lat1)
    dlambda = math.radians(lon2 - lon1)
    a = math.sin(dphi / 2.0) ** 2 + math.cos(phi1) * math.cos(phi2) * math.sin(dlambda / 2.0) ** 2
    return round(2.0 * r * math.atan2(math.sqrt(a), math.sqrt(1.0 - a)), 2)


def _is_valid_coord(coord: tuple[float | None, float | None] | None) -> bool:
    if coord is None or len(coord) != 2:
        return False
    lat, lon = coord
    if lat is None or lon is None:
        return False
    if math.isnan(lat) or math.isnan(lon):
        return False
    return -90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0


def evaluate_forecasts(
    y_true_coords: list[tuple[float | None, float | None] | None],
    y_pred_coords: list[tuple[float | None, float | None] | None],
    y_true_winds: list[float | None],
    y_pred_winds: list[float | None],
    *,
    model_name: str,
    model_version: str,
    dataset_name: str = "IBTrACS",
    dataset_split: str = "test",
    evaluation_method: str = "storm_aware_chronological_holdout",
    forecast_horizon_hours: int = 24,
    limitations: list[str] | None = None,
) -> dict[str, Any]:
    """Calculates genuine validation metrics with separate track/intensity sample counts.

    Raises ValueError on mismatched input lengths.
    Uses None (JSON null) for any unavailable metric; never substitutes 0.
    """
    if len(y_true_coords) != len(y_pred_coords):
        raise ValueError(
            f"Mismatched coordinate lengths: y_true_coords ({len(y_true_coords)}) != y_pred_coords ({len(y_pred_coords)})"
        )
    if len(y_true_winds) != len(y_pred_winds):
        raise ValueError(
            f"Mismatched wind lengths: y_true_winds ({len(y_true_winds)}) != y_pred_winds ({len(y_pred_winds)})"
        )

    valid_coord_pairs: list[tuple[tuple[float, float], tuple[float, float]]] = [
        ((float(t[0]), float(t[1])), (float(p[0]), float(p[1])))
        for t, p in zip(y_true_coords, y_pred_coords, strict=True)
        if t is not None and p is not None and _is_valid_coord(t) and _is_valid_coord(p)
    ]
    excluded_coords = len(y_true_coords) - len(valid_coord_pairs)

    valid_wind_pairs = [
        (float(t), float(p))
        for t, p in zip(y_true_winds, y_pred_winds, strict=True)
        if t is not None and p is not None and not math.isnan(float(t)) and not math.isnan(float(p))
    ]
    excluded_winds = len(y_true_winds) - len(valid_wind_pairs)

    track_metrics: dict[str, float | None] = {
        "mean_error_km": None,
        "median_error_km": None,
        "max_error_km": None,
        "latitude_mae_deg": None,
        "longitude_mae_deg": None,
    }
    if valid_coord_pairs:
        track_errors = [haversine_distance_km(t[0], t[1], p[0], p[1]) for t, p in valid_coord_pairs]
        lat_errors = [abs(t[0] - p[0]) for t, p in valid_coord_pairs]
        lon_errors = [abs(t[1] - p[1]) for t, p in valid_coord_pairs]
        track_metrics = {
            "mean_error_km": round(float(np.mean(track_errors)), 2),
            "median_error_km": round(float(np.median(track_errors)), 2),
            "max_error_km": round(float(np.max(track_errors)), 2),
            "latitude_mae_deg": round(float(np.mean(lat_errors)), 3),
            "longitude_mae_deg": round(float(np.mean(lon_errors)), 3),
        }

    intensity_metrics: dict[str, float | None] = {
        "wind_mae_kts": None,
        "wind_rmse_kts": None,
    }
    if valid_wind_pairs:
        wind_diffs = [p - t for t, p in valid_wind_pairs]
        intensity_metrics = {
            "wind_mae_kts": round(float(np.mean([abs(d) for d in wind_diffs])), 2),
            "wind_rmse_kts": round(float(np.sqrt(np.mean([d**2 for d in wind_diffs]))), 2),
        }

    notes = list(limitations) if limitations is not None else [
        "Evaluation reflects held-out storm-aware split performance and does not guarantee operational forecast skill.",
    ]
    if excluded_coords > 0:
        notes.append(f"Excluded {excluded_coords} coordinate pair(s) due to missing or invalid lat/lon values.")
    if excluded_winds > 0:
        notes.append(f"Excluded {excluded_winds} wind pair(s) due to missing/NaN observations.")
    if not valid_coord_pairs and not valid_wind_pairs:
        notes.append("No valid evaluation samples were available; all metrics are null.")

    return {
        "evaluation_id": str(uuid.uuid4()),
        "evaluated_at_utc": datetime.now(UTC).isoformat(),
        "model_name": model_name,
        "model_version": model_version,
        "dataset_name": dataset_name,
        "dataset_split": dataset_split,
        "evaluation_method": evaluation_method,
        "forecast_horizon_hours": forecast_horizon_hours,
        "track_sample_count": len(valid_coord_pairs),
        "intensity_sample_count": len(valid_wind_pairs),
        "track_metrics": track_metrics,
        "intensity_metrics": intensity_metrics,
        "limitations": notes,
    }


def export_evaluation_report(
    report: dict[str, Any],
    output_dir: str | Path = Path(__file__).resolve().parents[2] / "evaluation_reports",
) -> Path:
    """Exports an evaluation report to a unique versioned JSON file without overwriting prior reports."""
    out_path = Path(output_dir)
    out_path.mkdir(parents=True, exist_ok=True)
    ts = datetime.now(UTC).strftime("%Y%m%dT%H%M%SZ")
    short_id = str(report.get("evaluation_id", uuid.uuid4()))[:8]
    file_path = out_path / f"eval_{ts}_{short_id}.json"
    file_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    return file_path


def _extract_meta_field(report: dict[str, Any], key: str) -> Any:
    if key in report and report.get(key) is not None:
        return report.get(key)
    meta = report.get("additional_metadata")
    if isinstance(meta, dict) and key in meta:
        return meta.get(key)
    return None


def _extract_sample_count(report: dict[str, Any], top_key: str, metrics_key: str) -> int | None:
    raw = report.get(top_key)
    if raw is None:
        metrics = report.get(metrics_key)
        if isinstance(metrics, dict):
            raw = metrics.get("sample_count")
    if raw is None:
        return None
    try:
        return int(raw)
    except (TypeError, ValueError):
        return None


def compare_evaluation_reports(report_a: dict[str, Any], report_b: dict[str, Any]) -> dict[str, Any]:
    """Compare two evaluation reports only when dataset, split, horizon, configuration, and sample counts are compatible."""
    dataset_a = report_a.get("dataset_name")
    dataset_b = report_b.get("dataset_name")
    if not dataset_a or dataset_a != dataset_b:
        raise ValueError("Cannot compare evaluations from different or missing datasets.")

    if report_a.get("dataset_version") != report_b.get("dataset_version"):
        raise ValueError("Cannot compare evaluations with different dataset_version values.")

    sha_a = _extract_meta_field(report_a, "dataset_sha256")
    sha_b = _extract_meta_field(report_b, "dataset_sha256")
    if sha_a != sha_b:
        raise ValueError("Cannot compare evaluations with different dataset_sha256 checksums.")

    split_a = report_a.get("dataset_split")
    split_b = report_b.get("dataset_split")
    if not split_a or split_a != split_b:
        raise ValueError("Cannot compare evaluations from different or missing dataset splits.")

    horizon_a = report_a.get("forecast_horizon_hours")
    horizon_b = report_b.get("forecast_horizon_hours")
    if horizon_a is None or horizon_a != horizon_b:
        raise ValueError("Cannot compare evaluations with different or missing forecast_horizon_hours.")

    if report_a.get("evaluation_method") != report_b.get("evaluation_method"):
        raise ValueError("Cannot compare evaluations with different evaluation_method values.")

    for config_key in ("feature_configuration", "feature_columns", "target_configuration", "evaluation_period"):
        val_a = _extract_meta_field(report_a, config_key)
        val_b = _extract_meta_field(report_b, config_key)
        if val_a != val_b:
            raise ValueError(f"Cannot compare evaluations with different {config_key}.")

    track_count_a = _extract_sample_count(report_a, "track_sample_count", "track_metrics")
    track_count_b = _extract_sample_count(report_b, "track_sample_count", "track_metrics")
    if not track_count_a or track_count_a <= 0 or not track_count_b or track_count_b <= 0:
        raise ValueError("Cannot compare evaluations with missing or non-positive track_sample_count.")

    int_count_a = _extract_sample_count(report_a, "intensity_sample_count", "intensity_metrics")
    int_count_b = _extract_sample_count(report_b, "intensity_sample_count", "intensity_metrics")
    if not int_count_a or int_count_a <= 0 or not int_count_b or int_count_b <= 0:
        raise ValueError("Cannot compare evaluations with missing or non-positive intensity_sample_count.")

    tm_a = report_a.get("track_metrics") or {}
    tm_b = report_b.get("track_metrics") or {}
    im_a = report_a.get("intensity_metrics") or {}
    im_b = report_b.get("intensity_metrics") or {}

    def _delta(key: str, a: dict[str, Any], b: dict[str, Any]) -> float | None:
        va, vb = a.get(key), b.get(key)
        if va is None or vb is None:
            return None
        return round(float(vb) - float(va), 4)

    return {
        "dataset_name": dataset_a,
        "dataset_version": report_a.get("dataset_version"),
        "dataset_sha256": sha_a,
        "dataset_split": split_a,
        "forecast_horizon_hours": horizon_a,
        "model_a": f"{report_a.get('model_name')} v{report_a.get('model_version')}",
        "model_b": f"{report_b.get('model_name')} v{report_b.get('model_version')}",
        "track_mean_error_km_delta": _delta("mean_error_km", tm_a, tm_b),
        "wind_mae_kts_delta": _delta("wind_mae_kts", im_a, im_b),
        "wind_rmse_kts_delta": _delta("wind_rmse_kts", im_a, im_b),
    }
