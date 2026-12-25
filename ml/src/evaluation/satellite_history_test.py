#!/usr/bin/env python3
"""Compare the colour and infrared T-number model with and without the storm's earlier passes.

    python -m src.evaluation.satellite_history_test images_dir index.csv report.json --served a.pt b.pt [--new a.pt b.pt c.pt]

Rules: ml/evaluation_reports/satellite_live/pass_mark_infrared.md
"""

import argparse
import json
from datetime import datetime
from pathlib import Path

import numpy as np
import torch
from sklearn.metrics import precision_recall_fscore_support

from src.evaluation.satellite_infrared_test import CLASSES, STARTS, confidence, weights
from src.preprocessing.tcir_preprocessor import wind_to_class
from src.training.satellite_live import train as colour
from src.training.satellite_live import train_infrared as infrared

HOURS, DECAY = 36.0, 10.0


def with_history(estimate: np.ndarray, sid: np.ndarray, hours: np.ndarray) -> np.ndarray:
    """Weighted mean of each image's estimate and those of the same storm's passes in the 36 hours before it."""
    age = hours[:, None] - hours[None]
    share = np.where((sid[:, None] == sid[None]) & (age >= 0) & (age <= HOURS), np.exp(-age / DECAY), 0.0)
    return (share @ estimate) / share.sum(1)


def summary(true: np.ndarray, guess: np.ndarray, estimate: np.ndarray, wind: np.ndarray) -> dict:
    p, r, f, _ = precision_recall_fscore_support(true, guess, labels=range(8), zero_division=0)
    return colour.scores(true, np.eye(8)[guess]) | {
        "macro_precision": round(float(p.mean()), 3), "macro_recall": round(float(r.mean()), 3),
        "wind_mae_kts": round(float(np.abs(estimate - wind).mean()), 2),
        "per_class": {c: [round(float(v[k]), 2) for v in (p, r, f)] for k, c in enumerate(CLASSES)}}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", type=Path)
    parser.add_argument("index")
    parser.add_argument("report", type=Path)
    parser.add_argument("--served", type=Path, nargs="+", required=True)
    parser.add_argument("--new", type=Path, nargs="+", help="default: the served checkpoints")
    args = parser.parse_args()
    device = "cuda" if torch.cuda.is_available() else "cpu"

    rows, first = colour.load(args.folder, args.index)
    data = infrared.Images(first, infrared.load_infrared(args.folder, args.index, rows))
    pick = np.arange(len(rows))
    wind = np.array([float(r["wind"]) for r in rows])
    sid = np.array([r["sid"] for r in rows])
    hours = np.array([datetime.fromisoformat(r["time"]).timestamp() / 3600 for r in rows])
    true = wind_to_class(wind)

    winds = {}
    for path in {*args.served, *(args.new or args.served)}:
        name, state = weights(path)
        net = infrared.build(name, pretrained=False)
        net.load_state_dict(state)
        winds[path] = infrared.predict(net.to(device), data, pick, device)[1]
    old = np.mean([winds[p] for p in args.served], axis=0)
    new = with_history(np.mean([winds[p] for p in args.new or args.served], axis=0), sid, hours)
    a, b = (np.searchsorted(STARTS, v, "right") for v in (new, old))

    report: dict = {"images": len(rows), "storms": len(set(sid)), "per_class": np.bincount(true, minlength=8).tolist(),
                    "checkpoints": [p.name for p in args.new or args.served],
                    "served": summary(true, b, old, wind), "with_history": summary(true, a, new, wind)}
    storms, where = np.unique(sid, return_inverse=True)
    draws = np.random.default_rng(0).integers(0, len(storms), (2000, len(storms)))
    change = []
    for draw in draws:
        weight = np.bincount(draw, minlength=len(storms))[where]
        f = [precision_recall_fscore_support(true, g, labels=range(8), sample_weight=weight, zero_division=0)[2].mean() for g in (a, b)]
        change.append([np.average(np.abs(a - true) * 1.0 - np.abs(b - true), weights=weight), f[0] - f[1]])
    low, high = np.percentile(change, [2.5, 97.5], axis=0).round(3).tolist()
    report["distance_change_95"], report["macro_f1_change_95"] = [low[0], high[0]], [low[1], high[1]]
    n, o = report["with_history"], report["served"]
    report["passed"] = high[0] < 0 and n["macro_f1"] >= o["macro_f1"] and n["accuracy"] >= o["accuracy"]
    stated = confidence(new, a)
    report["confidence"] = {
        f"{lo:.1f}-{hi:.1f}": {"images": int(m.sum()), "stated": round(float(stated[m].mean()), 2), "right": round(float((a == true)[m].mean()), 2)}
        for lo, hi in ((0, .3), (.3, .5), (.5, .6), (.6, .7), (.7, 1.01)) if (m := (stated >= lo) & (stated < hi)).any()}
    args.report.write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()
