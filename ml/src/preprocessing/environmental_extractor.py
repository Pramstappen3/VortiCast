#!/usr/bin/env python3
"""Scientific NetCDF reader & point extractor for VortiCast environmental datasets (SST, TCHP)."""

import argparse
import hashlib
import json
import math
import os
import sys
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

import numpy as np
import requests

try:
    from netCDF4 import Dataset, num2date
except ImportError:  # pragma: no cover
    Dataset = None
    num2date = None

SUPPORTED_UNITS: dict[str, set[str]] = {
    "SST": {"degc", "c", "celsius", "k", "kelvin"},
    "TCHP": {"kj/cm2", "kj/cm^2", "kj cm-2"},
}

PHYSICAL_BOUNDS: dict[str, dict[str, tuple[float, float]]] = {
    "SST": {
        "degc": (-2.0, 42.0),
        "c": (-2.0, 42.0),
        "celsius": (-2.0, 42.0),
        "k": (271.15, 315.15),
        "kelvin": (271.15, 315.15),
    },
    "TCHP": {
        "kj/cm2": (0.0, 350.0),
        "kj/cm^2": (0.0, 350.0),
        "kj cm-2": (0.0, 350.0),
    },
}

VALID_DEPTH_UNITS = {"m", "meter", "meters", "metre", "metres", "db", "dbar", "hpa"}


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def _normalize_lon(lon: float, grid_lons: np.ndarray) -> float:
    if np.min(grid_lons) >= 0.0 and lon < 0.0:
        return lon + 360.0
    if np.max(grid_lons) <= 180.0 and lon > 180.0:
        return ((lon + 180.0) % 360.0) - 180.0
    return lon


def _validate_units(dataset_type: str, units: str) -> None:
    dt = dataset_type.strip().upper()
    u = units.strip().lower()
    if dt in SUPPORTED_UNITS and u not in SUPPORTED_UNITS[dt]:
        raise ValueError(f"Unsupported units '{units}' for {dt}. Supported: {sorted(SUPPORTED_UNITS[dt])}")


def extract_from_netcdf(
    nc_path: Path,
    dataset_key: str,
    dataset_type: str,
    data_category: str,
    source_name: str,
    variable_name: str,
    units: str,
    points: list[dict[str, Any]],
    lat_var: str = "lat",
    lon_var: str = "lon",
    time_var: str = "time",
    depth_var: str = "depth",
    depth_index: int | None = None,
    depth_value: float | None = None,
    source_version: str | None = None,
    spatial_resolution: str | None = None,
    temporal_resolution: str | None = None,
    geographic_coverage: str | None = None,
    is_synthetic: bool = False,
) -> dict[str, Any]:
    if Dataset is None or num2date is None:
        raise RuntimeError("netCDF4 is required to read NetCDF files.")

    norm_type = dataset_type.strip().upper()
    _validate_units(norm_type, units)
    bounds = PHYSICAL_BOUNDS.get(norm_type, {}).get(units.strip().lower())
    checksum = sha256_file(nc_path)

    extracted: list[dict[str, Any]] = []
    seen_keys: set[tuple[str, float, float]] = set()
    coverage_start_utc: str | None = None
    coverage_end_utc: str | None = None

    with Dataset(str(nc_path), mode="r") as ds:
        # Ensure netCDF4 decodes scale_factor, add_offset, _FillValue, and missing_value exactly once
        ds.set_auto_maskandscale(True)

        if lat_var not in ds.variables or lon_var not in ds.variables or variable_name not in ds.variables:
            raise ValueError(f"NetCDF missing required variables ({lat_var}, {lon_var}, {variable_name}).")

        lats = np.asarray(ds.variables[lat_var][:], dtype=float)
        lons = np.asarray(ds.variables[lon_var][:], dtype=float)
        var = ds.variables[variable_name]

        if var.ndim not in {2, 3, 4}:
            raise ValueError(f"Unsupported variable dimensionality {var.ndim}D for '{variable_name}'. Expected 2D, 3D, or 4D.")

        resolved_depth_idx: int | None = None
        if var.ndim == 4:
            depth_len = var.shape[1]
            eff_depth_var = depth_var if depth_var in ds.variables else ("zlev" if "zlev" in ds.variables else depth_var)
            if depth_index is None and depth_value is None:
                if depth_len == 1:
                    resolved_depth_idx = 0
                else:
                    raise ValueError(
                        f"Ambiguous 4D variable '{variable_name}': explicit --depth-index or --depth-value is required."
                    )
            else:
                if eff_depth_var not in ds.variables:
                    raise ValueError(f"4D variable '{variable_name}' requires depth coordinate '{eff_depth_var}'.")
                d_var = ds.variables[eff_depth_var]
                d_units = str(getattr(d_var, "units", "")).strip().lower()
                if not d_units or d_units not in VALID_DEPTH_UNITS:
                    raise ValueError(f"Invalid or missing depth units '{d_units}' on '{eff_depth_var}'.")
                depths = np.asarray(d_var[:], dtype=float)
                if depth_index is not None:
                    if depth_index < 0 or depth_index >= len(depths):
                        raise ValueError(f"depth_index {depth_index} out of bounds [0, {len(depths) - 1}].")
                    resolved_depth_idx = depth_index
                else:
                    resolved_depth_idx = int(np.argmin(np.abs(depths - float(depth_value))))

        time_values: list[datetime] = []
        if var.ndim >= 3:
            if time_var not in ds.variables:
                raise ValueError(f"{var.ndim}D variable '{variable_name}' requires time coordinate '{time_var}'.")
            t_var = ds.variables[time_var]
            raw_times = num2date(t_var[:], units=t_var.units, calendar=getattr(t_var, "calendar", "standard"))
            for t in raw_times:
                dt = datetime(t.year, t.month, t.day, t.hour, t.minute, t.second, tzinfo=UTC)
                time_values.append(dt)
            if time_values:
                coverage_start_utc = min(time_values).isoformat().replace("+00:00", "Z")
                coverage_end_utc = max(time_values).isoformat().replace("+00:00", "Z")

        for pt in points:
            target_lat = float(pt["latitude"])
            raw_lon = float(pt["longitude"])
            if not math.isfinite(target_lat) or not math.isfinite(raw_lon):
                continue
            if not (-90.0 <= target_lat <= 90.0) or not (-180.0 <= raw_lon <= 180.0):
                continue

            ts_str = str(pt.get("valid_time_utc", "")).strip()
            try:
                target_time = datetime.fromisoformat(ts_str.replace("Z", "+00:00")).astimezone(UTC)
            except ValueError:
                continue

            target_lon = _normalize_lon(raw_lon, lons)
            lat_idx = int(np.argmin(np.abs(lats - target_lat)))
            lon_idx = int(np.argmin(np.abs(lons - target_lon)))

            if var.ndim == 4:
                t_idx = int(np.argmin([abs((t - target_time).total_seconds()) for t in time_values]))
                raw_val = var[t_idx, resolved_depth_idx, lat_idx, lon_idx]
                valid_iso = time_values[t_idx].isoformat().replace("+00:00", "Z")
            elif var.ndim == 3:
                t_idx = int(np.argmin([abs((t - target_time).total_seconds()) for t in time_values]))
                raw_val = var[t_idx, lat_idx, lon_idx]
                valid_iso = time_values[t_idx].isoformat().replace("+00:00", "Z")
            else:
                raw_val = var[lat_idx, lon_idx]
                valid_iso = target_time.isoformat().replace("+00:00", "Z")

            if raw_val is np.ma.masked or np.ma.is_masked(raw_val):
                continue
            val = float(np.squeeze(raw_val))
            if not math.isfinite(val):
                continue
            if bounds is not None and not (bounds[0] <= val <= bounds[1]):
                continue

            grid_lat = float(lats[lat_idx])
            grid_lon = ((float(lons[lon_idx]) + 180.0) % 360.0) - 180.0
            dedup_key = (valid_iso, grid_lat, grid_lon)
            if dedup_key in seen_keys:
                continue
            seen_keys.add(dedup_key)

            extracted.append({
                "storm_external_id": pt.get("storm_external_id"),
                "valid_time_utc": valid_iso,
                "latitude": grid_lat,
                "longitude": grid_lon,
                "value": round(val, 4),
                "units": units,
                "quality_flag": "SYNTHETIC_VALID" if is_synthetic else "VALID",
            })

    return {
        "dataset_key": dataset_key,
        "dataset_type": norm_type,
        "data_category": data_category.upper(),
        "source_name": source_name,
        "source_version": source_version,
        "variable_name": variable_name,
        "units": units,
        "spatial_resolution": spatial_resolution,
        "temporal_resolution": temporal_resolution,
        "coverage_start_utc": coverage_start_utc,
        "coverage_end_utc": coverage_end_utc,
        "geographic_coverage": geographic_coverage,
        "storage_reference": f"file://{nc_path.resolve()}",
        "checksum_sha256": checksum,
        "provenance": f"Extracted from {nc_path.name} via environmental_extractor.py",
        "is_synthetic": is_synthetic,
        "metadata": {
            "source_file_name": nc_path.name,
            "source_product_id": dataset_key,
        },
        "observations": extracted,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Extract environmental observations from NetCDF and post to Java backend.")
    parser.add_argument("--nc", type=Path, required=True, help="Path to local NetCDF file.")
    parser.add_argument("--points-json", type=Path, required=True, help="JSON list of {latitude, longitude, valid_time_utc, storm_external_id?}.")
    parser.add_argument("--dataset-key", required=True)
    parser.add_argument("--dataset-type", required=True, help="SST, TCHP, etc.")
    parser.add_argument("--data-category", default="OBSERVATIONAL", choices=["OBSERVATIONAL", "FORECAST", "REANALYSIS"])
    parser.add_argument("--source-name", required=True)
    parser.add_argument("--source-version", default=None)
    parser.add_argument("--variable-name", required=True)
    parser.add_argument("--units", required=True)
    parser.add_argument("--spatial-resolution", default=None)
    parser.add_argument("--temporal-resolution", default=None)
    parser.add_argument("--geographic-coverage", default=None)
    parser.add_argument("--lat-var", default="lat")
    parser.add_argument("--lon-var", default="lon")
    parser.add_argument("--time-var", default="time")
    parser.add_argument("--depth-var", default="depth")
    parser.add_argument("--depth-index", type=int, default=None)
    parser.add_argument("--depth-value", type=float, default=None)
    parser.add_argument("--synthetic", action="store_true")
    parser.add_argument("--api-url", default=os.getenv("VORTICAST_API_URL", "http://localhost:8000/api/v1"))
    parser.add_argument("--token", default=os.getenv("VORTICAST_INTERNAL_IMPORT_TOKEN", ""))
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    points = json.loads(args.points_json.read_text(encoding="utf-8"))
    payload = extract_from_netcdf(
        nc_path=args.nc,
        dataset_key=args.dataset_key,
        dataset_type=args.dataset_type,
        data_category=args.data_category,
        source_name=args.source_name,
        variable_name=args.variable_name,
        units=args.units,
        points=points,
        lat_var=args.lat_var,
        lon_var=args.lon_var,
        time_var=args.time_var,
        depth_var=args.depth_var,
        depth_index=args.depth_index,
        depth_value=args.depth_value,
        source_version=args.source_version,
        spatial_resolution=args.spatial_resolution,
        temporal_resolution=args.temporal_resolution,
        geographic_coverage=args.geographic_coverage,
        is_synthetic=args.synthetic,
    )

    if args.dry_run:
        print(json.dumps(payload, indent=2))
        return 0

    if not args.token:
        print("[ERROR] VORTICAST_INTERNAL_IMPORT_TOKEN or --token is required unless --dry-run is set.", file=sys.stderr)
        return 2

    endpoint = f"{args.api_url.rstrip('/')}/internal/environmental/ingest"
    resp = requests.post(
        endpoint,
        headers={"X-Internal-Token": args.token, "Content-Type": "application/json"},
        json=payload,
        timeout=60,
    )
    resp.raise_for_status()
    print(json.dumps(resp.json(), indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
