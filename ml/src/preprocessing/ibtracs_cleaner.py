#!/usr/bin/env python3
"""IBTrACS CSV cleaning, validation, deduplication, and storm-aware sorting."""

import argparse
import csv
import json
import math
import sys
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

ML_ROOT = Path(__file__).resolve().parents[2]


def _parse_utc(ts_str: str) -> datetime:
    dt = datetime.fromisoformat(ts_str.strip().replace("Z", "+00:00"))
    if dt.tzinfo is None:
        return dt.replace(tzinfo=UTC)
    return dt.astimezone(UTC)


def _parse_float(val: str | None) -> float | None:
    if val is None:
        return None
    s = val.strip()
    if not s or s in {"NA", "N/A", "null", "None", "-999", "-999.0"}:
        return None
    parsed = float(s)
    return None if math.isnan(parsed) else parsed


def _usa_reading_is_observed(row: dict[str, str | None]) -> bool:
    """True unless IBTrACS flags the US agency's values as interpolated.

    The first IFLAG character describes the US values, and "O" marks an original report. The
    3-hourly values in between are midpoints of their neighbours, so they contain future data.
    """
    flag = (row.get("IFLAG") or "").strip()
    return not flag or flag[0] == "O"


def _reading(row: dict[str, str | None], quantity: str, fallback_column: str) -> tuple[float | None, str]:
    """Returns the official (WMO) value, or an observed US value when the official one is blank."""
    official = _parse_float(row.get(f"WMO_{quantity}"))
    if official is not None:
        return official, "WMO"
    usa = _parse_float(row.get(f"USA_{quantity}"))
    if usa is not None and _usa_reading_is_observed(row):
        return usa, "USA"
    other = _parse_float(row.get(fallback_column))
    return other, "" if other is None else "OTHER"


def clean_ibtracs_csv(input_csv: Path, output_csv: Path) -> dict[str, Any]:
    """Cleans raw IBTrACS CSV and writes standardized rows preserving storm identity."""
    raw_rows = 0
    invalid_rows = 0
    duplicate_rows = 0
    usa_wind_rows = 0
    storms: dict[str, list[dict[str, Any]]] = {}
    seen_keys: set[tuple[str, datetime]] = set()

    with input_csv.open("r", encoding="utf-8", errors="replace") as f:
        reader = csv.DictReader(f)
        for row in reader:
            raw_rows += 1
            sid = (row.get("SID") or row.get("storm_id") or "").strip()
            ts_raw = (row.get("ISO_TIME") or row.get("timestamp_utc") or "").strip()
            # Skip IBTrACS units header row (e.g. SID=" ", ISO_TIME=" ")
            if sid in {"", " "} or ts_raw in {"", " ", "UTC"}:
                invalid_rows += 1
                continue

            try:
                ts = _parse_utc(ts_raw)
                lat = _parse_float(row.get("LAT") or row.get("latitude"))
                lon = _parse_float(row.get("LON") or row.get("longitude"))
            except ValueError:
                invalid_rows += 1
                continue

            # IBTrACS keeps tracks continuous across the date line by writing longitudes up to 360.
            if lon is not None and 180.0 < lon <= 360.0:
                lon = round(lon - 360.0, 4)

            if lat is None or lon is None or not (-90.0 <= lat <= 90.0) or not (-180.0 <= lon <= 180.0):
                invalid_rows += 1
                continue

            key = (sid, ts)
            if key in seen_keys:
                duplicate_rows += 1
                continue
            seen_keys.add(key)

            wind, wind_source = _reading(row, "WIND", "wind_speed_kts")
            if wind is not None and wind < 0:
                wind, wind_source = None, ""
            pres, _ = _reading(row, "PRES", "central_pressure_mb")
            if pres is not None and pres <= 0:
                pres = None
            if wind_source == "USA":
                usa_wind_rows += 1

            storms.setdefault(sid, []).append({
                "SID": sid,
                "NAME": (row.get("NAME") or "").strip(),
                "BASIN": (row.get("BASIN") or "").strip(),
                "ISO_TIME": ts.isoformat().replace("+00:00", "Z"),
                "LAT": lat,
                "LON": lon,
                "WMO_WIND": "" if wind is None else wind,
                "WMO_PRES": "" if pres is None else pres,
                "WIND_SOURCE": wind_source,
                "_ts": ts,
            })

    output_csv.parent.mkdir(parents=True, exist_ok=True)
    clean_rows = 0
    fieldnames = ["SID", "NAME", "BASIN", "ISO_TIME", "LAT", "LON", "WMO_WIND", "WMO_PRES", "WIND_SOURCE"]
    with output_csv.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        for sid in sorted(storms.keys(), key=lambda s: min(r["_ts"] for r in storms[s])):
            storms[sid].sort(key=lambda r: r["_ts"])
            for r in storms[sid]:
                writer.writerow({k: r[k] for k in fieldnames})
                clean_rows += 1

    summary = {
        "input_csv": str(input_csv),
        "output_csv": str(output_csv),
        "raw_rows": raw_rows,
        "clean_rows": clean_rows,
        "invalid_rows": invalid_rows,
        "duplicate_rows": duplicate_rows,
        "wind_rows_from_usa": usa_wind_rows,
        "unique_storms": len(storms),
    }
    summary_path = output_csv.with_suffix(".summary.json")
    summary_path.write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    return summary


def main() -> int:
    parser = argparse.ArgumentParser(description="Clean raw IBTrACS CSV.")
    parser.add_argument("--input", type=Path, required=True)
    parser.add_argument("--output", type=Path, default=ML_ROOT / "data" / "processed" / "ibtracs_clean.csv")
    args = parser.parse_args()

    summary = clean_ibtracs_csv(args.input, args.output)
    print(json.dumps(summary, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())

