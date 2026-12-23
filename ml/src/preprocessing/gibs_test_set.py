#!/usr/bin/env python3
"""Collect a separate NASA test set from storms that no compared model has trained on.

Leaves out every storm in the NASA training images, and every storm active within a day of any
photo, whichever split the photo is in. Takes one image per storm in each class.
"""

import argparse
import csv
import json
import tempfile
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np

from src.models.efficientnet_b0 import SATELLITE_CLASSES
from src.preprocessing.gibs_collector import Pass, choose, fetch, satellite_passes
from src.preprocessing.tcir_preprocessor import storms_overlapping_evaluation


def unseen_passes(passes: list[Pass], photos: Path, training: Path) -> list[Pass]:
    with training.open(encoding="utf-8", newline="") as f:
        trained = {r["storm_name"] for r in csv.DictReader(f) if "/gibs/images/" in r["processed_path"]}
    with photos.open(encoding="utf-8", newline="") as f:
        reader = csv.DictReader(f)
        rows = [r | {"dataset_split": "test"} for r in reader if r["dataset_split"] in {"train", "validation", "test"}]
    with tempfile.TemporaryDirectory() as folder:
        every_photo = Path(folder) / "photos.csv"
        with every_photo.open("w", encoding="utf-8", newline="") as f:
            writer = csv.DictWriter(f, list(rows[0]))
            writer.writeheader()
            writer.writerows(rows)
        near_photos = storms_overlapping_evaluation(
            np.array([p.storm for p in passes]), np.array([f"{p.time:%Y%m%d%H}" for p in passes]), every_photo)
    return [p for p in passes if p.storm not in trained | near_photos]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tracks", type=Path, default=Path("ml/data/raw/ibtracs.since1980.list.v04r01.csv"))
    parser.add_argument("--photos", type=Path, default=Path("ml/datasets/processed/satellite/satellite_manifest.csv"))
    parser.add_argument("--training", type=Path, default=Path("ml/datasets/processed/gibs/manifest.csv"))
    parser.add_argument("--output", type=Path, default=Path("ml/datasets/processed/gibs_test"))
    parser.add_argument("--per-class", type=int, default=60)
    parser.add_argument("--count-only", action="store_true")
    args = parser.parse_args()

    passes = unseen_passes(satellite_passes(args.tracks), args.photos, args.training)
    print("unseen storms per class", {n: len({p.storm for p in passes if p.label == i})
                                      for i, n in enumerate(SATELLITE_CLASSES)})
    if args.count_only:
        return
    # A limit of 0 makes `choose` apply the one-per-storm rule to every class, T8 included.
    chosen = choose(passes, per_class=0, per_storm=1, seed=7)
    folder = args.output / "images"
    folder.mkdir(parents=True, exist_ok=True)
    rows, summary = [], {}
    with ThreadPoolExecutor(6) as pool:
        for label, name in enumerate(SATELLITE_CLASSES):
            kept: list[Pass] = []
            results: Counter[str] = Counter()
            queue = chosen[label]
            while queue and len(kept) < args.per_class:
                need = args.per_class - len(kept)
                batch, queue = queue[:need], queue[need:]
                for p, result in zip(batch, pool.map(lambda q: fetch(q, folder), batch), strict=True):
                    results[result] += 1
                    if result == "ok":
                        kept.append(p)
            summary[name] = {"images": len(kept), **results}
            print(name, summary[name], flush=True)
            rows += [{"processed_path": str(folder / p.file_name), "original_class": name, "storm": p.storm,
                      "dataset_split": "test", "processing_status": "PROCESSED"} for p in kept]
    with (args.output / "manifest.csv").open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
    (args.output / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")


if __name__ == "__main__":
    main()
