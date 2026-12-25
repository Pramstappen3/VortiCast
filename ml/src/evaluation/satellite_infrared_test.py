#!/usr/bin/env python3
"""Compare the colour and infrared T-number model with the served live model on the same images.

    python -m src.evaluation.satellite_infrared_test images_dir index.csv report.json --served a.pt b.pt --new c.pt d.pt
        [--sid-from 2024]

The class follows from the mean estimated wind and the cut-offs chosen on training storms.
Rules: ml/evaluation_reports/satellite_live/pass_mark_infrared.md
"""

import argparse
import json
import math
from pathlib import Path

import numpy as np
import torch
from sklearn.metrics import precision_recall_fscore_support

from src.preprocessing.tcir_preprocessor import CLASS_UPPER_KMH, KMH_PER_KNOT, wind_to_class
from src.training.satellite_live import train as colour
from src.training.satellite_live import train_infrared as infrared

STARTS = (22.0, 26.0, 42.0, 62.0, 93.0, CLASS_UPPER_KMH[5] / KMH_PER_KNOT, CLASS_UPPER_KMH[6] / KMH_PER_KNOT)
SPREAD = (6.9, 0.032)  # typical error of the estimated wind in knots: a + b * wind, from the held-out training storms
CLASSES = ("T1.5", "T2", "T3", "T4", "T5", "T6", "T7", "T8")


def confidence(wind: np.ndarray, guess: np.ndarray) -> np.ndarray:
    """Chance that the recorded wind lies in the chosen class, for normal errors around the estimate."""
    edges = [-1e9, *(v / KMH_PER_KNOT for v in CLASS_UPPER_KMH), 1e9]
    below = lambda x: 0.5 * (1 + math.erf(x / math.sqrt(2)))  # noqa: E731
    return np.array([below((edges[g + 1] - w) / s) - below((edges[g] - w) / s)
                     for w, g, s in zip(wind, guess, SPREAD[0] + SPREAD[1] * wind, strict=True)])


def weights(path: Path) -> tuple[str, dict]:
    saved = torch.load(path, map_location="cpu", weights_only=True)
    return saved["backbone"], {k: v.float() if v.is_floating_point() else v for k, v in saved["state"].items()}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", type=Path)
    parser.add_argument("index")
    parser.add_argument("report", type=Path)
    parser.add_argument("--served", type=Path, nargs="+", required=True)
    parser.add_argument("--new", type=Path, nargs="+", required=True)
    parser.add_argument("--sid-from", default="0")
    args = parser.parse_args()
    device = "cuda" if torch.cuda.is_available() else "cpu"

    rows, first = colour.load(args.folder, args.index)
    data = infrared.Images(first, infrared.load_infrared(args.folder, args.index, rows))
    pick = np.array([i for i, r in enumerate(rows) if r["sid"] >= args.sid_from])
    wind = np.array([float(rows[i]["wind"]) for i in pick])
    sid = np.array([rows[i]["sid"] for i in pick])
    true = wind_to_class(wind)

    old = []
    for path in args.served:
        name, state = weights(path)
        net = colour.build(name, None)
        net.load_state_dict(state)
        old.append(colour.predict(net.to(device), first, pick, device))
    new = []
    for path in args.new:
        name, state = weights(path)
        net = infrared.build(name, pretrained=False)
        net.load_state_dict(state)
        new.append(infrared.predict(net.to(device), data, pick, device))
    estimate = np.mean([w for _, w in new], axis=0)
    guess = {"served": np.mean([p for p, _ in old], axis=0).argmax(1), "infrared": np.searchsorted(STARTS, estimate, "right")}

    report: dict = {"images": len(pick), "storms": len(set(sid)), "per_class": np.bincount(true, minlength=8).tolist()}
    for name, g in guess.items():
        p, r, f, _ = precision_recall_fscore_support(true, g, labels=range(8), zero_division=0)
        report[name] = colour.scores(true, np.eye(8)[g]) | {
            "macro_precision": round(float(p.mean()), 3), "macro_recall": round(float(r.mean()), 3),
            "per_class": {c: [round(float(v[k]), 2) for v in (p, r, f)] for k, c in enumerate(CLASSES)}}
    report["served"]["wind_mae_kts"] = round(float(np.abs(np.mean([w for _, w in old], axis=0) - wind).mean()), 2)
    report["infrared"]["wind_mae_kts"] = round(float(np.abs(estimate - wind).mean()), 2)
    report["infrared_most_likely_class"] = colour.scores(true, np.mean([p for p, _ in new], axis=0))
    storms, where = np.unique(sid, return_inverse=True)
    gap = np.abs(guess["infrared"] - true) - np.abs(guess["served"] - true)
    total, count = np.bincount(where, gap), np.bincount(where)
    draw = np.random.default_rng(0).integers(0, len(storms), (5000, len(storms)))
    report["distance_change_95"] = [round(float(v), 3) for v in np.percentile(total[draw].sum(1) / count[draw].sum(1), [2.5, 97.5])]
    a, b = report["infrared"], report["served"]
    report["passed"] = report["distance_change_95"][1] < 0 and a["macro_f1"] >= b["macro_f1"] and a["accuracy"] >= b["accuracy"]
    stated = confidence(estimate, guess["infrared"])
    report["confidence"] = {
        f"{lo:.1f}-{hi:.1f}": {"images": int(m.sum()), "stated": round(float(stated[m].mean()), 2), "right": round(float((guess["infrared"] == true)[m].mean()), 2)}
        for lo, hi in ((0, .3), (.3, .5), (.5, .6), (.6, .7), (.7, 1.01)) if (m := (stated >= lo) & (stated < hi)).any()}
    args.report.write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()
