#!/usr/bin/env python3
"""Save the GFS surroundings of every stored storm position. One small file per GFS run; can be stopped and restarted.

    python -m src.training.forecast_v3.download_gfs storms.csv out_dir [--off-hours] [--from 2021-03-24] [--to ...]
"""

import argparse
import csv
import sys
import threading
import time
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime
from pathlib import Path

import httpx
import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[4] / "ml-service"))
from app.ml.gfs import FIELDS, HALF, LEADS, cut, load_run, run_for  # noqa: E402


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("storms", type=Path)
    parser.add_argument("out", type=Path)
    parser.add_argument("--off-hours", action="store_true", help="positions between the 6-hourly reports")
    parser.add_argument("--from", dest="start", default="2021-03-24")
    parser.add_argument("--to", dest="end", default="2100")
    parser.add_argument("--workers", type=int, default=24)
    parser.add_argument("--limit", type=int)
    args = parser.parse_args()

    jobs = defaultdict(list)
    with args.storms.open() as f:
        for row in csv.DictReader(f):
            if not args.start <= row["ISO_TIME"] < args.end:
                continue
            when = datetime.fromisoformat(row["ISO_TIME"].replace("Z", ""))
            if when.minute or when.hour % 3 or (when.hour % 6 != 0) != args.off_hours:
                continue
            jobs[when].append((row["SID"], float(row["LAT"]), float(row["LON"])))
    args.out.mkdir(parents=True, exist_ok=True)
    todo = [t for t in sorted(jobs, reverse=True) if not (args.out / f"{t:%Y%m%d%H}.npz").exists()][: args.limit]
    client = httpx.Client(timeout=40, limits=httpx.Limits(max_connections=args.workers * 2), http2=False)
    received = [0]
    lock = threading.Lock()

    def one(when: datetime) -> str:
        run, age = run_for(when)
        storms = jobs[when]
        patches = np.empty((len(storms), len(LEADS), len(FIELDS), 2 * HALF + 1, 2 * HALF + 1), np.float32)
        for k, lead in enumerate(LEADS):
            for attempt in range(4):
                try:
                    fields = load_run(client, run, age + lead)
                    break
                except httpx.HTTPStatusError as error:
                    if error.response.status_code == 404:
                        return "missing"
                    if attempt == 3:
                        return "failed"
                except (httpx.HTTPError, ValueError):
                    if attempt == 3:
                        return "failed"
                time.sleep(1 + attempt)
            for s, (_, lat, lon) in enumerate(storms):
                patches[s, k] = cut(fields, lat, lon)
        patches[:, :, 0] = patches[:, :, 0] / 100 - 1000  # hPa above 1000, so that half precision is enough
        target = args.out / f"{when:%Y%m%d%H}.npz"
        with target.with_suffix(".part").open("wb") as f:
            np.savez(f, sid=np.array([s[0] for s in storms]), patch=patches.astype(np.float16))
        target.with_suffix(".part").rename(target)
        with lock:
            received[0] += 1
        return "ok"

    done, start = defaultdict(int), time.time()
    with ThreadPoolExecutor(args.workers) as pool:
        for i, result in enumerate(as_completed([pool.submit(one, t) for t in todo]), 1):
            done[result.result()] += 1
            if i % 100 == 0 or i == len(todo):
                rate = i / (time.time() - start)
                print(i, "of", len(todo), dict(done), f"{rate:.1f}/s, {(len(todo) - i) / rate / 60:.0f} min left", flush=True)


if __name__ == "__main__":
    main()
