#!/usr/bin/env python3
"""Prepare the Kaggle subset of TCIR (thecycloneimagedataset) for satellite model pretraining.

Keeps the visible and infrared channels, removes the exact duplicate half of the files, turns
wind speeds into the project's T classes, and drops storms that could overlap with the
validation or test images. Source: Chen, Chen and Lin, KDD 2018 (TCIR).
"""

import argparse
import csv
import pickle
import re
from datetime import datetime, timedelta
from pathlib import Path
from typing import Any

import h5py
import numpy as np

ML_ROOT = Path(__file__).resolve().parents[2]
KMH_PER_KNOT = 1.852
# Upper wind limits in km/h of T1.5 to T7, from the class folder names of the photo dataset.
CLASS_UPPER_KMH = (45, 55, 83, 120, 167, 213, 260)
VISIBLE, INFRARED = 2, 0


class _NumpyOnlyUnpickler(pickle.Unpickler):
    """The label file is a pickled array, so refuse to load anything except numpy arrays."""

    def find_class(self, module: str, name: str) -> Any:
        if (module, name) == ("numpy.core.multiarray", "_reconstruct"):
            return np.empty(0).__reduce__()[0]
        if module == "numpy" and name in {"ndarray", "dtype"}:
            return getattr(np, name)
        raise pickle.UnpicklingError(f"Refusing to load {module}.{name}")


def load_labels(path: Path) -> np.ndarray:
    """Rows of dataset, storm id, longitude, latitude, YYYYMMDDHH, wind (kt), R35, pressure."""
    with path.open("rb") as f:
        version = np.lib.format.read_magic(f)
        reader = np.lib.format.read_array_header_1_0 if version == (1, 0) else np.lib.format.read_array_header_2_0
        shape, _, _ = reader(f)
        return np.asarray(_NumpyOnlyUnpickler(f).load()).reshape(shape)


def wind_to_class(wind_kts: np.ndarray) -> np.ndarray:
    return np.digitize(wind_kts * KMH_PER_KNOT, CLASS_UPPER_KMH)


def image_date(file_name: str) -> datetime | None:
    """Reads names such as Rita_2005-09-21_1915Z, 14W_Aug_18_1979_0418Z or 19970726_2100Z_GOES9."""
    if m := re.search(r"(\d{4})-(\d{2})-(\d{2})", file_name):
        parts, fmt = m.groups(), "%Y %m %d"
    elif m := re.search(r"([A-Za-z]{3})[a-z]*_(\d{1,2})_(\d{4})", file_name):
        parts, fmt = m.groups(), "%b %d %Y"
    elif m := re.search(r"(?<!\d)((?:19|20)\d{2})(\d{2})(\d{2})(?!\d)", file_name):
        parts, fmt = m.groups(), "%Y %m %d"
    else:
        return None
    try:
        return datetime.strptime(" ".join(parts), fmt)
    except ValueError:
        return None


def storms_overlapping_evaluation(ids: np.ndarray, times: np.ndarray, manifest: Path) -> set[str]:
    """Storms seen within a day of any validation or test image.

    The two datasets name storms differently, so this drops every storm active at the time.
    """
    with manifest.open(encoding="utf-8", newline="") as f:
        rows = [r for r in csv.DictReader(f) if r["dataset_split"] in {"validation", "test"}]
    days: set[str] = set()
    years: set[str] = set()
    for row in rows:
        date = image_date(Path(row["original_path"]).name)
        if date is None:
            years.add(row["storm_year"])
            continue
        days.update((date + timedelta(days=d)).strftime("%Y%m%d") for d in (-1, 0, 1))
    return {i for i, t in zip(ids, times, strict=True) if t[:8] in days or t[:4] in years}


def prepare(images: Path, labels: Path, manifest: Path, output: Path) -> dict[str, Any]:
    rows = load_labels(labels)
    _, keep = np.unique([f"{r[1]}_{r[4]}" for r in rows], return_index=True)
    ids, times = rows[:, 1].astype(str), rows[:, 4].astype(str)
    overlapping = storms_overlapping_evaluation(ids, times, manifest)
    keep = np.sort(np.array([i for i in keep if ids[i] not in overlapping]))

    visible = np.empty((len(keep), 128, 128), dtype=np.uint8)
    infrared = np.empty_like(visible)
    with h5py.File(images, "r") as f:
        data = f["Images"]
        for start in range(0, len(keep), 500):
            index = keep[start : start + 500]
            block = np.nan_to_num(data[index])
            visible[start : start + len(index)] = block[..., VISIBLE].clip(0, 255)
            # Cold cloud tops are dark in the source; invert them to look like the photos.
            infrared[start : start + len(index)] = 255 - block[..., INFRARED].clip(0, 255)

    wind = rows[keep, 5].astype(np.float32)
    classes = wind_to_class(wind)
    output.parent.mkdir(parents=True, exist_ok=True)
    np.savez(output, visible=visible, infrared=infrared, wind=wind, label=classes, storm=ids[keep])
    return {
        "source_rows": len(rows),
        "unique_rows": len({f"{a}_{b}" for a, b in zip(ids, times, strict=True)}),
        "storms_dropped_for_overlap": len(overlapping),
        "images": len(keep),
        "storms": len(set(ids[keep])),
        "per_class": np.bincount(classes, minlength=8).tolist(),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--images", type=Path, required=True)
    parser.add_argument("--labels", type=Path, required=True)
    parser.add_argument("--manifest", type=Path, default=ML_ROOT / "datasets/processed/satellite/satellite_manifest.csv")
    parser.add_argument("--output", type=Path, default=ML_ROOT / "datasets/processed/tcir/tcir_128.npz")
    args = parser.parse_args()
    print(prepare(args.images, args.labels, args.manifest, args.output))


if __name__ == "__main__":
    main()
