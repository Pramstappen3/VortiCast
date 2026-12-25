#!/usr/bin/env python3
"""Download CIMSS's ADT wind estimates and sort them by IBTrACS storm.

    python -m src.preprocessing.adt_collector out_dir tracks.csv      # about 2,000 files, 15 minutes, 70 MB

`tracks.csv` is the raw IBTrACS file. The result is out_dir/adt.npz with one table per storm, see app/ml/storm_series.py.
The files are matched by place and time, because the storm numbers start again every season. Can be stopped and started again.
"""

import argparse
import csv
import re
import sys
import time
from collections import defaultdict
from concurrent.futures import ProcessPoolExecutor, ThreadPoolExecutor
from datetime import UTC, datetime
from pathlib import Path

import numpy as np
import requests

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "ml-service"))
from app.ml.storm_series import read_adt  # noqa: E402

URL = "https://tropic.ssec.wisc.edu/real-time/adt/"
FIRST_YEAR, LAST_YEAR = 2003, datetime.now(UTC).year
FARTHEST = 1.5  # degrees between the two tracks, as the median over the storm


def get(session: requests.Session, path: str) -> str | None:
    for attempt in range(3):
        try:
            answer = session.get(URL + path, timeout=40)
            if answer.status_code == 404:
                return None
            answer.raise_for_status()
            return answer.text
        except requests.RequestException:
            time.sleep(2 + 3 * attempt)
    return None


def download(folder: Path) -> None:
    with requests.Session() as session, ThreadPoolExecutor(5) as pool:
        names = [(year, name) for year in range(FIRST_YEAR, LAST_YEAR + 1)
                 for name in sorted(set(re.findall(r"(\d\d[A-Z])-list\.txt", get(session, f"archive{year}/") or "")))]

        def one(item: tuple[int, str]) -> None:
            target = folder / f"{item[0]}_{item[1]}.txt"
            if not target.exists() and (text := get(session, f"archive{item[0]}/{item[1]}-list.txt")):
                target.write_text(text)

        list(pool.map(one, names))


def read(path: Path) -> np.ndarray:
    return read_adt(path.read_text(errors="replace"))


def tracks(path: Path) -> dict[str, np.ndarray]:
    found = defaultdict(list)
    with path.open(encoding="utf-8", newline="") as f:
        rows = csv.DictReader(f)
        next(rows)  # units
        for r in rows:
            if r["ISO_TIME"] >= str(FIRST_YEAR - 1):
                when = datetime.fromisoformat(r["ISO_TIME"]).replace(tzinfo=UTC)
                found[r["SID"]].append((when.timestamp() / 3600, float(r["LAT"]), float(r["LON"])))
    return {sid: np.array(v) for sid, v in found.items()}


def nearest(table: np.ndarray, storms: dict[str, np.ndarray]) -> tuple[float, str | None]:
    best: tuple[float, str | None] = (float("inf"), None)
    for sid, track in storms.items():
        if track[0, 0] > table[-1, 0] or track[-1, 0] < table[0, 0]:
            continue
        m = (table[:, 0] >= track[0, 0]) & (table[:, 0] <= track[-1, 0])
        if m.sum() < 3:
            continue
        north = table[m, 1] - np.interp(table[m, 0], track[:, 0], track[:, 1])
        east = table[m, 2] - np.interp(table[m, 0], track[:, 0], np.unwrap(track[:, 2], period=360))
        best = min(best, (float(np.median(np.hypot(north, (east + 180) % 360 - 180))), sid))
    return best


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", type=Path)
    parser.add_argument("tracks", type=Path)
    parser.add_argument("--no-download", action="store_true", help="only sort the files that are there")
    args = parser.parse_args()
    folder = args.out / "files"
    folder.mkdir(parents=True, exist_ok=True)
    if not args.no_download:
        download(folder)
    storms, found, lost = tracks(args.tracks), defaultdict(list), 0
    with ProcessPoolExecutor(6) as pool:
        for table in pool.map(read, sorted(folder.glob("*.txt")), chunksize=8):
            distance, sid = nearest(table, storms) if len(table) > 2 else (float("inf"), None)
            if sid is None or distance > FARTHEST:
                lost += 1
            else:
                found[sid].append(table)
    tables = {sid: np.concatenate(v) for sid, v in found.items()}
    np.savez_compressed(args.out / "adt.npz", **{sid: t[np.argsort(t[:, 0], kind="stable")] for sid, t in tables.items()})
    print("storms", len(tables), "estimates", sum(map(len, tables.values())), "files without a storm", lost)


if __name__ == "__main__":
    main()
