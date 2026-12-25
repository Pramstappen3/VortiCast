#!/usr/bin/env python3
"""Collect NASA colour images like those of the live feed, labelled with IBTrACS winds.

    python -m src.preprocessing.live_image_collector tracks.csv out_dir --from 2002-07-04 --to 2025-10-03

`tracks.csv` is the raw IBTrACS file. Each image is centred on the storm and wider than what the feed uses, so
that training can shift and turn it. The run can be stopped and started again.
"""

import argparse
import csv
import io
import random
import threading
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta
from pathlib import Path

import numpy as np
import requests
from PIL import Image

GIBS_URL = "https://gibs.earthdata.nasa.gov/wms/epsg4326/best/wms.cgi"
# Local solar hour of the daytime pass, and the first day with images.
SATELLITES = {
    "TERRA": ("MODIS_Terra_CorrectedReflectance_TrueColor", 10.5, datetime(2000, 2, 24)),
    "AQUA": ("MODIS_Aqua_CorrectedReflectance_TrueColor", 13.5, datetime(2002, 7, 4)),
    "SNPP": ("VIIRS_SNPP_CorrectedReflectance_TrueColor", 13.5, datetime(2015, 11, 24)),
    "NOAA20": ("VIIRS_NOAA20_CorrectedReflectance_TrueColor", 13.5, datetime(2018, 1, 5)),
    "NOAA21": ("VIIRS_NOAA21_CorrectedReflectance_TrueColor", 13.5, datetime(2023, 2, 10)),
}
HALF, PIXELS = 7.7, 448  # the feed uses 5.5; 5.5 * sqrt(2) leaves room to turn the image
STEP = timedelta(hours=6)


def wrap(lon: float) -> float:
    return (lon + 180) % 360 - 180


def passes(track_file: Path, start: str, end: str) -> list[dict]:
    """Daytime passes between two six-hourly fixes, of storms whose first position is in [start, end)."""
    tracks: dict[str, list] = defaultdict(list)
    first: dict[str, str] = {}
    with track_file.open(encoding="utf-8", newline="") as f:
        rows = csv.DictReader(f)
        next(rows)  # units
        for r in rows:
            first.setdefault(r["SID"], r["ISO_TIME"])
            when = datetime.fromisoformat(r["ISO_TIME"])
            if when.hour % 6 or when.minute or r["NATURE"].strip() == "ET":
                continue
            if r["TRACK_TYPE"].strip().lower().startswith("spur"):
                continue
            wind = r["USA_WIND"].strip() or r["WMO_WIND"].strip()
            if wind:
                tracks[r["SID"]].append((when, float(r["LAT"]), float(r["LON"]), float(wind)))
    found = []
    for sid, fixes in tracks.items():
        if not start <= first[sid] < end:
            continue
        for (t0, lat0, lon0, w0), (t1, lat1, lon1, w1) in zip(fixes, fixes[1:]):
            if t1 - t0 != STEP:
                continue
            dlon = wrap(lon1 - lon0)
            middle = wrap(lon0 + dlon / 2)
            for name, (_, hour, first_day) in SATELLITES.items():
                for shift in (-1, 0, 1):
                    day = datetime(t0.year, t0.month, t0.day) + timedelta(days=shift)
                    when = day + timedelta(hours=hour - middle / 15)
                    if day < first_day or not t0 <= when < t1:
                        continue
                    part = (when - t0) / STEP
                    found.append({
                        "file": f"{sid}_{when:%Y%m%d%H%M}_{name}.jpg", "sid": sid, "source": name, "day": day,
                        "time": when, "lat": lat0 + part * (lat1 - lat0), "lon": wrap(lon0 + part * dlon),
                        "wind": round(w0 + part * (w1 - w0), 1),
                    })
    return found


def parts(p: dict) -> list[tuple[float, float, datetime]]:
    """West edge, east edge and day of each request. Two are needed for a storm near the date line."""
    west, east = p["lon"] - HALF, p["lon"] + HALF
    if west < -180:
        return [(west + 360, 180.0, p["day"] + timedelta(days=1)), (-180.0, east, p["day"])]
    if east > 180:
        return [(west, 180.0, p["day"]), (-180.0, east - 360, p["day"] - timedelta(days=1))]
    return [(west, east, p["day"])]


def usable(image: Image.Image) -> bool:
    """The feed's rule on the part it uses: few black gaps, and none over the centre."""
    a = np.asarray(image).max(axis=2)
    edge = round(PIXELS * (1 - 5.5 / HALF) / 2)
    a = a[edge:-edge, edge:-edge]
    n = len(a)
    return bool((a < 8).mean() < 0.15 and (a[3 * n // 8 : 5 * n // 8, 3 * n // 8 : 5 * n // 8] < 8).mean() < 0.02)


local = threading.local()


def fetch(p: dict, folder: Path) -> str:
    target = folder / p["file"]
    if target.exists():
        return "ok"
    if not hasattr(local, "session"):
        local.session = requests.Session()
    south = p["lat"] - HALF
    canvas, x, pieces = Image.new("RGB", (PIXELS, PIXELS)), 0, parts(p)
    for i, (west, east, day) in enumerate(pieces):
        width = PIXELS - x if i == len(pieces) - 1 else round(PIXELS * (east - west) / (2 * HALF))
        if width < 1:
            continue
        for attempt in range(3):
            try:
                answer = local.session.get(GIBS_URL, timeout=(5, 40), params={
                    "SERVICE": "WMS", "REQUEST": "GetMap", "VERSION": "1.3.0", "STYLES": "", "CRS": "EPSG:4326",
                    "LAYERS": SATELLITES[p["source"]][0], "FORMAT": "image/jpeg", "TIME": f"{day:%Y-%m-%d}",
                    "BBOX": f"{south:.3f},{west:.3f},{south + 2 * HALF:.3f},{east:.3f}",
                    "WIDTH": width, "HEIGHT": PIXELS,
                })
                answer.raise_for_status()
                canvas.paste(Image.open(io.BytesIO(answer.content)).convert("RGB"), (x, 0))
                break
            except (requests.RequestException, OSError):
                if attempt == 2:
                    return "error"
        x += width
    if not usable(canvas):
        return "gap"
    canvas.save(target.with_suffix(".part"), "JPEG", quality=90)
    target.with_suffix(".part").rename(target)
    return "ok"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("tracks", type=Path)
    parser.add_argument("out", type=Path)
    parser.add_argument("--from", dest="start", required=True)
    parser.add_argument("--to", dest="end", required=True)
    parser.add_argument("--limit", type=int, default=0, help="stop after this many usable images")
    parser.add_argument("--weak-per-storm", type=int, default=0, help="most passes under 65 kt to try per storm")
    parser.add_argument("--workers", type=int, default=10)
    args = parser.parse_args()

    todo = passes(args.tracks, args.start, args.end)
    random.Random(1).shuffle(todo)
    if args.weak_per_storm:
        seen: Counter[str] = Counter()
        kept = []
        for p in todo:
            if p["wind"] < 65:
                seen[p["sid"]] += 1
                if seen[p["sid"]] > args.weak_per_storm:
                    continue
            kept.append(p)
        todo = kept
    images = args.out / "images"
    images.mkdir(parents=True, exist_ok=True)
    print(len(todo), "passes of", len({p["sid"] for p in todo}), "storms", flush=True)
    log = args.out / f"index_{args.start}_{args.end}.csv"
    counts: Counter[str] = Counter()
    with log.open("w", newline="") as f, ThreadPoolExecutor(args.workers) as pool:
        writer = csv.DictWriter(f, ["file", "sid", "source", "day", "time", "lat", "lon", "wind"])
        writer.writeheader()
        for start in range(0, len(todo), 200):
            batch = todo[start : start + 200]
            for p, result in zip(batch, pool.map(lambda q: fetch(q, images), batch), strict=True):
                counts[result] += 1
                if result == "ok":
                    writer.writerow(p)
            f.flush()
            print(start + len(batch), dict(counts), flush=True)
            if args.limit and counts["ok"] >= args.limit:
                break


if __name__ == "__main__":
    main()
