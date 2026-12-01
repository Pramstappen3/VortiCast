#!/usr/bin/env python3
"""Sync cleaned IBTrACS CSV records into PostgreSQL via the Java backend ingestion API."""

import argparse
import csv
import hashlib
import json
import os
import sys
from collections import defaultdict
from pathlib import Path
from typing import Any

import requests

ML_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_CSV = ML_ROOT / "data" / "processed" / "ibtracs_last3years_clean.csv"
DEFAULT_META = ML_ROOT / "data" / "raw" / "ibtracs.last3years.list.v04r01.csv.meta.json"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def _opt_float(val: str | None) -> float | None:
    if val is None:
        return None
    s = val.strip()
    if not s:
        return None
    return float(s)


def load_storm_groups(csv_path: Path) -> list[dict[str, Any]]:
    grouped: dict[str, dict[str, Any]] = {}
    observations_by_sid: dict[str, list[dict[str, Any]]] = defaultdict(list)

    with csv_path.open("r", encoding="utf-8") as f:
        reader = csv.DictReader(f)
        for row in reader:
            sid = (row.get("SID") or "").strip()
            if not sid:
                continue
            name = (row.get("NAME") or "").strip()
            basin = (row.get("BASIN") or "UNK").strip() or "UNK"
            if sid not in grouped:
                grouped[sid] = {
                    "external_id": sid,
                    "name": name or None,
                    "basin": basin[:16],
                    "data_source": "IBTrACS",
                }
            elif name and not grouped[sid]["name"]:
                grouped[sid]["name"] = name

            observations_by_sid[sid].append({
                "timestamp_utc": row["ISO_TIME"].strip(),
                "latitude": float(row["LAT"]),
                "longitude": float(row["LON"]),
                "wind_speed_kts": _opt_float(row.get("WMO_WIND")),
                "central_pressure_mb": _opt_float(row.get("WMO_PRES")),
                "source_record_id": f"{sid}:{row['ISO_TIME'].strip()}"[:64],
            })

    storms: list[dict[str, Any]] = []
    for sid, storm in grouped.items():
        obs = observations_by_sid[sid]
        if obs:
            storm["observations"] = obs
            storms.append(storm)
    return storms


def sync_to_backend(
    csv_path: Path,
    meta_path: Path | None,
    api_url: str,
    token: str,
    batch_storms: int = 25,
    dry_run: bool = False,
) -> dict[str, int]:
    storms = load_storm_groups(csv_path)
    dataset_version = "v04r01"
    checksum = sha256_file(csv_path)
    if meta_path and meta_path.exists():
        meta = json.loads(meta_path.read_text(encoding="utf-8"))
        dataset_version = str(meta.get("dataset_version") or dataset_version)
        checksum = str(meta.get("sha256") or checksum)

    totals = {
        "storms_upserted": 0,
        "observations_inserted": 0,
        "observations_updated": 0,
        "rows_rejected": 0,
        "batches": 0,
    }

    endpoint = f"{api_url.rstrip('/')}/internal/ingestion/storms"
    headers = {"X-Internal-Token": token, "Content-Type": "application/json"}

    for idx in range(0, len(storms), max(1, batch_storms)):
        chunk = storms[idx : idx + max(1, batch_storms)]
        payload = {
            "source_name": "IBTrACS",
            "dataset_version": dataset_version,
            "dataset_checksum_sha256": checksum,
            "metadata": {"batch_index": totals["batches"], "csv": csv_path.name},
            "storms": chunk,
        }
        totals["batches"] += 1
        if dry_run:
            totals["storms_upserted"] += len(chunk)
            totals["observations_inserted"] += sum(len(s["observations"]) for s in chunk)
            continue

        resp = requests.post(endpoint, headers=headers, json=payload, timeout=60)
        resp.raise_for_status()
        body = resp.json()
        totals["storms_upserted"] += int(body.get("storms_upserted", 0))
        totals["observations_inserted"] += int(body.get("observations_inserted", 0))
        totals["observations_updated"] += int(body.get("observations_updated", 0))
        totals["rows_rejected"] += int(body.get("rows_rejected", 0))

    return totals


def main() -> int:
    parser = argparse.ArgumentParser(description="Sync cleaned IBTrACS CSV to VortiCast Java backend.")
    parser.add_argument("--csv", type=Path, default=DEFAULT_CSV)
    parser.add_argument("--meta", type=Path, default=DEFAULT_META)
    parser.add_argument("--api-url", default=os.getenv("VORTICAST_API_URL", "http://localhost:8000/api/v1"))
    parser.add_argument("--token", default=os.getenv("VORTICAST_INTERNAL_IMPORT_TOKEN", ""))
    parser.add_argument("--batch-storms", type=int, default=25)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    if not args.dry_run and not args.token:
        print("[ERROR] VORTICAST_INTERNAL_IMPORT_TOKEN or --token is required unless --dry-run is set.", file=sys.stderr)
        return 2

    totals = sync_to_backend(
        csv_path=args.csv,
        meta_path=args.meta,
        api_url=args.api_url,
        token=args.token,
        batch_storms=args.batch_storms,
        dry_run=args.dry_run,
    )
    print(json.dumps(totals, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
