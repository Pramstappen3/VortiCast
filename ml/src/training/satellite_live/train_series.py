#!/usr/bin/env python3
"""Train the model that corrects the averaged wind with the storm's earlier passes and CIMSS's ADT estimates.

    python -m src.training.satellite_live.train_series images_dir index.csv out.joblib report.json \\
        --folds fold_0.npz fold_1.npz fold_2.npz --adt adt.npz

The fold networks come from `train_infrared --validate --fold K`, so every estimate used here is of a storm that its network
has not seen. Rules: ml/evaluation_reports/satellite_live/pass_mark_infrared.md
"""

import argparse
import json
import sys
from collections import defaultdict
from collections.abc import Mapping
from datetime import UTC, datetime
from pathlib import Path

import joblib
import numpy as np
import xgboost as xgb
from sklearn.metrics import f1_score
from sklearn.model_selection import GroupKFold

from src.preprocessing.tcir_preprocessor import wind_to_class
from src.training.satellite_live import train as colour

sys.path.insert(0, str(Path(__file__).resolve().parents[4] / "ml-service"))
from app.ml.storm_series import HOURS, INPUTS, features  # noqa: E402

STARTS = (22.0, 26.0, 42.0, 62.0, 93.0, 115.0, 140.4)
GROUPS = (34.0, 64.0, 96.0)
BASE = INPUTS.index("day_10")
PARAMS = {"objective": "reg:absoluteerror", "max_depth": 5, "learning_rate": 0.03, "subsample": 0.6, "colsample_bytree": 0.4,
          "min_child_weight": 30, "reg_lambda": 10, "tree_method": "hist", "nthread": 6}
ROUNDS, SEEDS = 400, 3


def when(row: dict) -> datetime:
    return datetime.fromisoformat(row["time"]).replace(tzinfo=UTC)


def table(rows: list[dict], wind: np.ndarray, adt: Mapping[str, np.ndarray]) -> np.ndarray:
    """One row of inputs per image, from what was known about the storm at that moment."""
    passes, tables = defaultdict(list), {}
    for r, w in zip(rows, wind, strict=True):
        passes[r["sid"]].append((when(r).timestamp() / 3600, float(w)))
    out = []
    for r, w in zip(rows, wind, strict=True):
        time = when(r)
        now, sid = time.timestamp() / 3600, r["sid"]
        if sid not in tables:
            tables[sid] = adt[sid] if sid in adt else None
        seen = [(now - t, v) for t, v in passes[sid] if 0 < now - t <= HOURS]
        # Other satellites at the same moment count as well, this image once
        same = [(0.0, v) for t, v in passes[sid] if t == now]
        same.remove((0.0, float(w)))
        out.append(features([(0.0, float(w)), *same, *seen], tables[sid], float(r["lat"]), float(r["lon"]), time))
    return np.array(out, np.float32)


def train(x: np.ndarray, wind: np.ndarray, seeds: int = SEEDS) -> list[xgb.Booster]:
    data = xgb.DMatrix(x, wind - x[:, BASE])
    return [xgb.train(PARAMS | {"seed": k}, data, ROUNDS) for k in range(seeds)]


def estimate(models: list[xgb.Booster], x: np.ndarray) -> np.ndarray:
    return x[:, BASE] + np.mean([m.predict(xgb.DMatrix(x)) for m in models], axis=0)


def scores(wind: np.ndarray, guess: np.ndarray) -> dict:
    true, said = wind_to_class(wind), np.searchsorted(STARTS, guess, "right")
    group, group_said = np.searchsorted(GROUPS, wind, "right"), np.searchsorted(GROUPS, guess, "right")
    f = f1_score(true, said, labels=range(8), average=None, zero_division=0)
    return {
        "macro_f1": round(float(f.mean()), 3), "f1_per_class": f.round(2).tolist(), "accuracy": round(float((true == said).mean()), 3),
        "within_one": round(float((abs(true - said) < 2).mean()), 3), "distance": round(float(abs(true - said).mean()), 3),
        "wind_mae_kts": round(float(abs(wind - guess).mean()), 2),
        "groups_macro_f1": round(float(f1_score(group, group_said, average="macro")), 3),
        "groups_f1": f1_score(group, group_said, average=None).round(2).tolist(),
        "groups_accuracy": round(float((group == group_said).mean()), 3),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", type=Path)
    parser.add_argument("index")
    parser.add_argument("out", type=Path)
    parser.add_argument("report", type=Path)
    parser.add_argument("--folds", type=Path, nargs="+", required=True)
    parser.add_argument("--adt", type=Path, required=True)
    args = parser.parse_args()

    rows = colour.load(args.folder, args.index)[0]
    wind = np.array([float(r["wind"]) for r in rows])
    sid = np.array([r["sid"] for r in rows])
    alone = np.full(len(rows), np.nan)
    for path in args.folds:
        saved = np.load(path)
        alone[saved["pick"]] = saved["wind"]
    if np.isnan(alone).any():
        raise SystemExit("The folds do not cover every image.")
    x = table(rows, alone, np.load(args.adt))
    has = ~np.isnan(x[:, INPUTS.index("adt_wind")])
    held = np.zeros(len(rows))
    for a, b in GroupKFold(5).split(x, groups=sid):
        held[b] = estimate(train(x[a], wind[a], 1), x[b])
    # Typical error for a given estimate: spread = a + b * wind
    level = np.clip(held, 0, None)
    b, a = np.polyfit(level, np.abs(held - wind) * np.sqrt(np.pi / 2), 1)
    models = train(x, wind)
    joblib.dump({"inputs": INPUTS, "models": models}, args.out, compress=3)
    report = {
        "images": len(rows), "with_adt": round(float(has.mean()), 3), "storms": len(set(sid)), "spread": [round(float(a), 2), round(float(b), 4)],
        "average_only": scores(wind, x[:, BASE]), "series_cv": scores(wind, held), "series_cv_with_adt": scores(wind[has], held[has]),
        "largest_gains": sorted(((round(v), INPUTS[int(k[1:])]) for k, v in models[0].get_score(importance_type="total_gain").items()), reverse=True)[:8],
    }
    args.report.write_text(json.dumps(report, indent=1) + "\n")
    print(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()
