#!/usr/bin/env python3
"""Score the strength groups that the live model is confident about, from the saved estimates of the test storms.

    python -m src.evaluation.satellite_confidence_test series_adt.test.npz report.json

Rules: ml/evaluation_reports/satellite_live/pass_mark_infrared.md
"""

import json
import sys
from pathlib import Path

import numpy as np
from sklearn.metrics import f1_score, precision_recall_fscore_support

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "ml-service"))
from app.services.live_classifier import GROUP_LIMITS, GROUPS, SERIES_SPREAD, group_of_wind  # noqa: E402

HIGH = 0.75


def main() -> None:
    saved = np.load(sys.argv[1])
    true = np.searchsorted(GROUP_LIMITS, saved["wind"], "right")
    read = [group_of_wind(float(w), SERIES_SPREAD) for w in saved["new"]]
    said, chance = np.array([GROUPS.index(g) for g, _ in read]), np.array([c for _, c in read])
    storm = np.unique(saved["sid"], return_inverse=True)[1]
    report = {"images": len(true), "storms": int(storm.max()) + 1, "high_from": HIGH, "high_share": round(float((chance >= HIGH).mean()), 3)}
    for name, use in (("all", chance >= 0), ("high", chance >= HIGH), ("other", chance < HIGH)):
        p, r, f, n = precision_recall_fscore_support(true[use], said[use], labels=range(4), zero_division=0)
        draws = np.random.default_rng(0).integers(0, storm.max() + 1, (2000, storm.max() + 1))
        spread = [f1_score(true[use], said[use], average="macro", sample_weight=np.bincount(d, minlength=storm.max() + 1)[storm][use]) for d in draws]
        report[name] = {
            "images": int(use.sum()), "macro_f1": round(float(f.mean()), 3), "macro_f1_95": np.percentile(spread, [2.5, 97.5]).round(3).tolist(),
            "accuracy": round(float((true == said)[use].mean()), 3), "stated": round(float(chance[use].mean()), 3),
            "macro_precision": round(float(p.mean()), 3), "macro_recall": round(float(r.mean()), 3),
            "f1_per_group": f.round(2).tolist(), "images_per_group": n.tolist(),
        }
    report["passed"] = report["high"]["accuracy"] >= 0.85 and report["high"]["macro_f1"] >= 0.85
    Path(sys.argv[2]).write_text(json.dumps(report, indent=1) + "\n")
    print(json.dumps(report))


if __name__ == "__main__":
    main()
