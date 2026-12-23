#!/usr/bin/env python3
"""Collect labelled true-colour storm images from NASA GIBS, using IBTrACS positions and winds.

Each image is centred near the storm at the time the satellite passes over. Storms that could
overlap with the validation or test photos are left out. Writes a manifest that adds the images
to the training split and keeps the existing validation and test photos unchanged.
"""

import argparse
import csv
import io
import json
import random
import time
import urllib.parse
import urllib.request
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from datetime import datetime, timedelta
from pathlib import Path

import numpy as np
from PIL import Image

from src.models.efficientnet_b0 import SATELLITE_CLASSES
from src.preprocessing.tcir_preprocessor import storms_overlapping_evaluation, wind_to_class

GIBS_URL = "https://gibs.earthdata.nasa.gov/wms/epsg4326/best/wms.cgi"
# Local solar time of the daytime pass, and the first day with images.
SATELLITES = {
    "MODIS_Terra_CorrectedReflectance_TrueColor": (10.5, datetime(2000, 2, 24)),
    "MODIS_Aqua_CorrectedReflectance_TrueColor": (13.5, datetime(2002, 7, 4)),
    "VIIRS_SNPP_CorrectedReflectance_TrueColor": (13.5, datetime(2015, 11, 24)),
}
STEP = timedelta(hours=6)


@dataclass(frozen=True)
class Pass:
    storm: str
    layer: str
    day: datetime
    time: datetime
    lat: float
    lon: float
    wind: float
    label: int

    @property
    def file_name(self) -> str:
        return f"{self.storm}_{self.time:%Y%m%d_%H%MZ}_{self.layer.split('_')[1]}.jpg"


def wrap(lon: float) -> float:
    return (lon + 180) % 360 - 180


def satellite_passes(track_file: Path) -> list[Pass]:
    """Every daytime satellite pass between two six-hourly fixes of a storm."""
    tracks: dict[str, list[tuple[datetime, float, float, float]]] = defaultdict(list)
    with track_file.open(encoding="utf-8", newline="") as f:
        rows = csv.DictReader(f)
        next(rows)  # units
        for row in rows:
            when = datetime.fromisoformat(row["ISO_TIME"])
            # Rows between the six-hourly fixes are filled in by IBTrACS, not analysed.
            if when.hour % 6 or when.minute or not row["USA_WIND"].strip() or row["NATURE"].strip() == "ET":
                continue
            if row["TRACK_TYPE"].strip().lower().startswith("spur"):
                continue
            tracks[row["SID"]].append((when, float(row["LAT"]), float(row["LON"]), float(row["USA_WIND"])))

    passes = []
    for storm, fixes in tracks.items():
        fixes.sort()
        for (t0, lat0, lon0, wind0), (t1, lat1, lon1, wind1) in zip(fixes, fixes[1:]):
            if t1 - t0 != STEP:
                continue
            dlon = wrap(lon1 - lon0)
            middle = wrap(lon0 + dlon / 2)
            for layer, (local_hour, first_day) in SATELLITES.items():
                for shift in (-1, 0, 1):
                    day = datetime(t0.year, t0.month, t0.day) + timedelta(days=shift)
                    when = day + timedelta(hours=local_hour - middle / 15)
                    if day < first_day or not t0 <= when < t1:
                        continue
                    part = (when - t0) / STEP
                    wind = wind0 + part * (wind1 - wind0)
                    passes.append(Pass(storm, layer, day, when, lat0 + part * (lat1 - lat0),
                                       wrap(lon0 + part * dlon), wind, int(wind_to_class(np.array(wind)))))
    return passes


def choose(passes: list[Pass], per_class: int, per_storm: int, seed: int) -> dict[int, list[Pass]]:
    """Shuffled candidates per class: one per storm and day, at most `per_storm` per storm.

    The rarest class keeps every pass, because it has too few storms to be picky.
    """
    rng = random.Random(seed)
    chosen = {}
    for label in range(len(SATELLITE_CLASSES)):
        pool = [p for p in passes if p.label == label]
        rng.shuffle(pool)
        if len(pool) > per_class:
            storms: Counter[str] = Counter()
            days: set[tuple[str, datetime]] = set()
            kept = []
            for p in pool:
                if storms[p.storm] < per_storm and (p.storm, p.day) not in days:
                    storms[p.storm] += 1
                    days.add((p.storm, p.day))
                    kept.append(p)
            pool = kept
        chosen[label] = pool
    return chosen


def is_usable(image: Image.Image) -> bool:
    """Few black gaps between satellite passes, and none over the storm's centre."""
    brightness = np.asarray(image).max(axis=2)
    h, w = brightness.shape
    centre = brightness[3 * h // 8 : 5 * h // 8, 3 * w // 8 : 5 * w // 8]
    return bool((brightness < 8).mean() < 0.15 and (centre < 8).mean() < 0.02)


def fetch(p: Pass, folder: Path) -> str:
    """Returns ok, gap or error. Existing files are kept, so a stopped run can continue."""
    target = folder / p.file_name
    if target.exists():
        return "ok"
    # The photos vary in zoom and centring, so these do too. The file name fixes the choice.
    rng = random.Random(p.file_name)
    half = rng.uniform(4.0, 7.0)
    lat = max(-89 + half, min(89 - half, p.lat + rng.uniform(-0.5, 0.5)))
    lon = p.lon + rng.uniform(-0.5, 0.5)
    if lon - half < -180 or lon + half > 180:
        return "gap"
    query = urllib.parse.urlencode({
        "SERVICE": "WMS", "REQUEST": "GetMap", "VERSION": "1.3.0", "LAYERS": p.layer, "STYLES": "",
        "CRS": "EPSG:4326", "BBOX": f"{lat - half:.3f},{lon - half:.3f},{lat + half:.3f},{lon + half:.3f}",
        "WIDTH": 448, "HEIGHT": 448, "FORMAT": "image/jpeg", "TIME": f"{p.day:%Y-%m-%d}",
    })
    for attempt in range(3):
        try:
            with urllib.request.urlopen(f"{GIBS_URL}?{query}", timeout=40) as response:
                image = Image.open(io.BytesIO(response.read())).convert("RGB")
            break
        except OSError:
            time.sleep(2 * (attempt + 1))
    else:
        return "error"
    if not is_usable(image):
        return "gap"
    partial = target.with_suffix(".part")
    image.resize((224, 224), Image.Resampling.LANCZOS).save(partial, "JPEG", quality=95)
    partial.replace(target)
    return "ok"


def write_manifest(photos: Path, images: list[Pass], folder: Path, output: Path, photo_copies: int) -> None:
    with photos.open(encoding="utf-8", newline="") as f:
        reader = csv.DictReader(f)
        fields, rows = list(reader.fieldnames or []), list(reader)
    rows += [r for r in rows if r["dataset_split"] == "train"] * (photo_copies - 1)
    for p in images:
        path = folder / p.file_name
        rows.append(dict.fromkeys(fields, "") | {
            "original_path": str(path), "processed_path": str(path), "original_class": SATELLITE_CLASSES[p.label],
            "storm_name": p.storm, "storm_year": str(p.time.year), "dataset_split": "train",
            "processing_status": "PROCESSED",
        })
    with output.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fields)
        writer.writeheader()
        writer.writerows(rows)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tracks", type=Path, default=Path("ml/data/raw/ibtracs.since1980.list.v04r01.csv"))
    parser.add_argument("--photos", type=Path, default=Path("ml/datasets/processed/satellite/satellite_manifest.csv"))
    parser.add_argument("--output", type=Path, default=Path("ml/datasets/processed/gibs"))
    parser.add_argument("--per-class", type=int, default=500)
    parser.add_argument("--per-storm", type=int, default=3)
    parser.add_argument("--workers", type=int, default=6)
    args = parser.parse_args()

    passes = satellite_passes(args.tracks)
    held = storms_overlapping_evaluation(
        np.array([p.storm for p in passes]), np.array([f"{p.time:%Y%m%d%H}" for p in passes]), args.photos)
    chosen = choose([p for p in passes if p.storm not in held], args.per_class, args.per_storm, seed=42)

    folder = args.output / "images"
    folder.mkdir(parents=True, exist_ok=True)
    images: list[Pass] = []
    summary: dict[str, object] = {"storms_dropped_for_overlap": len(held)}
    with ThreadPoolExecutor(args.workers) as pool:
        for label, name in enumerate(SATELLITE_CLASSES):
            kept: list[Pass] = []
            results: Counter[str] = Counter()
            queue = chosen[label]
            while queue and len(kept) < args.per_class:
                batch, queue = queue[: args.per_class - len(kept)], queue[args.per_class - len(kept) :]
                for p, result in zip(batch, pool.map(lambda q: fetch(q, folder), batch), strict=True):
                    results[result] += 1
                    if result == "ok":
                        kept.append(p)
            images += kept
            summary[name] = {"images": len(kept), "storms": len({p.storm for p in kept}), **results}
            print(name, summary[name], flush=True)
    write_manifest(args.photos, images, folder, args.output / "manifest.csv", photo_copies=2)
    (args.output / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")


if __name__ == "__main__":
    main()
