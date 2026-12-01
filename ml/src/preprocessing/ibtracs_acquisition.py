#!/usr/bin/env python3
"""Reproducible NOAA IBTrACS v04r01 dataset acquisition script."""

import argparse
import hashlib
import json
import sys
from datetime import UTC, datetime
from pathlib import Path

import requests

DEFAULT_URL = (
    "https://www.ncei.noaa.gov/data/international-best-track-archive-for-climate-stewardship-ibtracs/"
    "v04r01/access/csv/ibtracs.last3years.list.v04r01.csv"
)
ML_ROOT = Path(__file__).resolve().parents[2]


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def acquire_ibtracs(
    url: str = DEFAULT_URL,
    raw_dir: Path = ML_ROOT / "data" / "raw",
    force: bool = False,
) -> tuple[Path, Path]:
    raw_dir.mkdir(parents=True, exist_ok=True)
    filename = url.rstrip("/").split("/")[-1]
    dest = raw_dir / filename
    meta_path = raw_dir / f"{filename}.meta.json"

    if dest.exists() and not force:
        checksum = sha256_file(dest)
        if meta_path.exists():
            return dest, meta_path
    else:
        with requests.get(url, stream=True, timeout=60) as resp:
            resp.raise_for_status()
            tmp = dest.with_suffix(".tmp")
            with tmp.open("wb") as f:
                for chunk in resp.iter_content(chunk_size=65536):
                    if chunk:
                        f.write(chunk)
            tmp.replace(dest)
        checksum = sha256_file(dest)

    meta = {
        "dataset_name": filename,
        "dataset_version": "v04r01",
        "source_url": url,
        "retrieved_at_utc": datetime.now(UTC).isoformat(),
        "size_bytes": dest.stat().st_size,
        "sha256": checksum,
    }
    meta_path.write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")
    return dest, meta_path


def main() -> int:
    parser = argparse.ArgumentParser(description="Acquire NOAA IBTrACS CSV dataset.")
    parser.add_argument("--url", default=DEFAULT_URL)
    parser.add_argument("--raw-dir", type=Path, default=ML_ROOT / "data" / "raw")
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args()

    dest, meta_path = acquire_ibtracs(url=args.url, raw_dir=args.raw_dir, force=args.force)
    print(f"[OK] Dataset: {dest} ({dest.stat().st_size} bytes)")
    print(f"[OK] Metadata: {meta_path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

