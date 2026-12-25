#!/usr/bin/env python3
"""Save ECMWF sea-level pressure around every stored storm position. Can be stopped and restarted.

    python -m src.training.forecast_v3.download_ecmwf storms.csv out_dir [--off-hours] [--from 2024-01-16]
"""

import argparse
import csv
import sys
import time
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime
from pathlib import Path

import httpx
import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[4] / "ml-service"))
from app.ml.ecmwf import AGE, HALF, LEADS, cut, load_pressure, run_for  # noqa: E402

SIZE = 2 * HALF + 1


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("storms", type=Path)
    parser.add_argument("out", type=Path)
    parser.add_argument("--off-hours", action="store_true")
    parser.add_argument("--from", dest="start", default="2024-01-16")
    parser.add_argument("--workers", type=int, default=16)
    parser.add_argument("--limit", type=int)
    args = parser.parse_args()
    jobs = defaultdict(list)
    with args.storms.open() as f:
        for r in csv.DictReader(f):
            when = datetime.fromisoformat(r["ISO_TIME"].replace("Z", ""))
            if r["ISO_TIME"] >= args.start and not when.minute and when.hour % 3 == 0 and (when.hour % 6 != 0) == args.off_hours:
                jobs[when].append((r["SID"], float(r["LAT"]), float(r["LON"])))
    args.out.mkdir(parents=True, exist_ok=True)
    todo = [t for t in sorted(jobs, reverse=True) if not (args.out / f"{t:%Y%m%d%H}.npz").exists()][: args.limit]
    client = httpx.Client(timeout=40, limits=httpx.Limits(max_connections=args.workers * 2))

    def one(when: datetime) -> str:
        storms = jobs[when]
        patch = np.full((len(storms), len(AGE), len(LEADS), SIZE, SIZE), np.nan, np.float32)
        for m, (model, age) in enumerate(AGE.items()):
            for k, lead in enumerate(LEADS):
                for attempt in range(4):
                    try:
                        field = load_pressure(client, model, run_for(model, when), age + lead)
                        break
                    except (httpx.HTTPError, ValueError):
                        if attempt == 3:
                            return "failed"
                        time.sleep(1 + 2 * attempt)
                if field is not None:
                    for s, (_, lat, lon) in enumerate(storms):
                        patch[s, m, k] = cut(field, lat, lon)
        target = args.out / f"{when:%Y%m%d%H}.npz"
        with target.with_suffix(".part").open("wb") as f:
            np.savez(f, sid=np.array([s[0] for s in storms]), patch=patch.astype(np.float16))
        target.with_suffix(".part").rename(target)
        return "+".join(n for m, n in enumerate(AGE) if not np.isnan(patch[:, m]).all()) or "nothing"

    counts, start = Counter(), time.time()
    with ThreadPoolExecutor(args.workers) as pool:
        for i, result in enumerate(as_completed([pool.submit(one, t) for t in todo]), 1):
            counts[result.result()] += 1
            if i % 100 == 0 or i == len(todo):
                rate = i / (time.time() - start)
                print(i, "of", len(todo), dict(counts), f"{(len(todo) - i) / rate / 60:.0f} min left", flush=True)


if __name__ == "__main__":
    main()
