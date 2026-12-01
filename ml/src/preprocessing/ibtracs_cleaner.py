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


def clean_ibtracs_csv(input_csv: Path, output_csv: Path) -> dict[str, Any]:
    """Cleans raw IBTrACS CSV and writes standardized rows preserving storm identity."""
    raw_rows = 0
    invalid_rows = 0
    duplicate_rows = 0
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

            if lat is None or lon is None or not (-90.0 <= lat <= 90.0) or not (-180.0 <= lon <= 180.0):
                invalid_rows += 1
                continue

            key = (sid, ts)
            if key in seen_keys:
                duplicate_rows += 1
                continue
            seen_keys.add(key)

            wind = _parse_float(row.get("WMO_WIND") or row.get("USA_WIND") or row.get("wind_speed_kts"))
            if wind is not None and wind < 0:
                wind = None
            pres = _parse_float(row.get("WMO_PRES") or row.get("USA_PRES") or row.get("central_pressure_mb"))
            if pres is not None and pres <= 0:
                pres = None

            storms.setdefault(sid, []).append({
                "SID": sid,
                "NAME": (row.get("NAME") or "").strip(),
                "BASIN": (row.get("BASIN") or "").strip(),
                "ISO_TIME": ts.isoformat().replace("+00:00", "Z"),
                "LAT": lat,
                "LON": lon,
                "WMO_WIND": "" if wind is None else wind,
                "WMO_PRES": "" if pres is None else pres,
                "_ts": ts,
            })

    output_csv.parent.mkdir(parents=True, exist_ok=True)
    clean_rows = 0
    fieldnames = ["SID", "NAME", "BASIN", "ISO_TIME", "LAT", "LON", "WMO_WIND", "WMO_PRES"]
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

