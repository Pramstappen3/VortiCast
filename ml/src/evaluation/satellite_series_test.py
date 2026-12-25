#!/usr/bin/env python3
"""Score the storm series model on the test storms, next to the averaged estimates that were served before.

    python -m src.evaluation.satellite_series_test images_dir index.csv adt.npz series.joblib report.json --nets a.pt b.pt

Rules: ml/evaluation_reports/satellite_live/pass_mark_infrared.md
"""

import argparse
import json
from pathlib import Path

import joblib
import numpy as np
import torch
from sklearn.metrics import confusion_matrix, f1_score, precision_recall_fscore_support

from src.evaluation.satellite_history_test import with_history
from src.preprocessing.tcir_preprocessor import wind_to_class
from src.training.satellite_live import train as colour
from src.training.satellite_live import train_infrared as infrared
from src.training.satellite_live.train_series import GROUPS, INPUTS, STARTS, estimate, scores, table, when


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", type=Path)
    parser.add_argument("index")
    parser.add_argument("adt", type=Path)
    parser.add_argument("series", type=Path)
    parser.add_argument("report", type=Path)
    parser.add_argument("--nets", type=Path, nargs="+", required=True)
    parser.add_argument("--alone", type=Path, help="saved estimates of the same networks (.test.npz), instead of running them again")
    args = parser.parse_args()
    device = "cuda" if torch.cuda.is_available() else "cpu"

    rows, first = colour.load(args.folder, args.index)
    wind, sid = np.array([float(r["wind"]) for r in rows]), np.array([r["sid"] for r in rows])
    if args.alone:
        saved = np.load(args.alone)
        if not (np.array_equal(saved["sid"], sid) and np.allclose(saved["wind"], wind)):
            raise SystemExit("The saved estimates belong to other images.")
        alone = saved["alone"]
    else:
        data = infrared.Images(first, infrared.load_infrared(args.folder, args.index, rows))
        alone = np.zeros(len(rows))
        for path in args.nets:
            saved = torch.load(path, map_location="cpu", weights_only=True)
            net = infrared.build(saved["backbone"], pretrained=False)
            net.load_state_dict({k: v.float() if v.is_floating_point() else v for k, v in saved["state"].items()})
            alone += infrared.predict(net.to(device), data, np.arange(len(rows)), device, batch=8)[1] / len(args.nets)
    x = table(rows, alone, np.load(args.adt))
    has = ~np.isnan(x[:, INPUTS.index("adt_wind")])
    hours = np.array([when(r).timestamp() / 3600 for r in rows])
    new, old = estimate(joblib.load(args.series)["models"], x), with_history(alone, sid, hours)
    np.savez(args.series.with_suffix(".test.npz"), sid=sid, wind=wind, alone=alone, old=old, new=new)

    report: dict = {"images": len(rows), "storms": len(set(sid)), "with_adt": int(has.sum()), "nets": [p.name for p in args.nets],
                    "served": scores(wind, old), "series": scores(wind, new),
                    "images_with_adt": {"served": scores(wind[has], old[has]), "series": scores(wind[has], new[has])},
                    "images_without_adt": {"served": scores(wind[~has], old[~has]), "series": scores(wind[~has], new[~has])}}
    for name, true, said, count in (
        ("classes", wind_to_class(wind), np.searchsorted(STARTS, new, "right"), 8),
        ("groups", np.searchsorted(GROUPS, wind, "right"), np.searchsorted(GROUPS, new, "right"), 4),
    ):
        p, r, _, n = precision_recall_fscore_support(true, said, labels=range(count), zero_division=0)
        report[name] = {"images": n.tolist(), "precision": p.round(2).tolist(), "recall": r.round(2).tolist(),
                        "macro_precision": round(float(p.mean()), 3), "macro_recall": round(float(r.mean()), 3),
                        "true_by_said": confusion_matrix(true, said, labels=range(count)).tolist()}

    storms, where = np.unique(sid, return_inverse=True)
    changes = []
    for draw in np.random.default_rng(0).integers(0, len(storms), (2000, len(storms))):
        weight = np.bincount(draw, minlength=len(storms))[where]
        change = [np.average(abs(new - wind) - abs(old - wind), weights=weight)]
        for true, cuts, count in ((wind_to_class(wind), STARTS, 8), (np.searchsorted(GROUPS, wind, "right"), GROUPS, 4)):
            f = [f1_score(true, np.searchsorted(cuts, v, "right"), labels=range(count), average="macro", sample_weight=weight, zero_division=0)
                 for v in (new, old)]
            change += [f[0] - f[1], f[0]]
        changes.append(change)
    low, high = np.percentile(changes, [2.5, 97.5], axis=0).round(3).tolist()
    names = ("wind_mae_change", "macro_f1_change", "macro_f1", "groups_macro_f1_change", "groups_macro_f1")
    report["interval_95"] = dict(zip(names, map(list, zip(low, high)), strict=True))
    report["passed"] = high[0] < 0 and all(report["series"][k] >= report["served"][k] for k in ("macro_f1", "groups_macro_f1"))
    args.report.write_text(json.dumps(report, indent=1) + "\n")
    print(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()
