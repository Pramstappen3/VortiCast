#!/usr/bin/env python3
"""Train version 3.1.0: a second stage on top of v3 that adds the storm movement in ECMWF's AIFS and IFS.

    python -m src.training.forecast_v3.train_final storms.csv gfs_folder ecmwf_folder forecast_v3.joblib out.joblib

The first stage is taken from v3 unchanged. The second stage learns from forecasts of storms that the first stage had
not seen. The 124 test storms are never loaded. Rules: ml/evaluation_reports/forecast_v3/pass_mark.md
"""

import json
import sys
from pathlib import Path

import joblib
import numpy as np
import pandas as pd
from sklearn.metrics import f1_score
from sklearn.model_selection import GroupKFold

from src.training.forecast_v3.compare_ecmwf import add_ecmwf
from src.training.forecast_v3.data import TEST_FROM, add_gfs, history_table, load_storms
from src.training.forecast_v3.train import (
    HISTORY_UNTIL, HUBER, MAE, NOT_INPUTS, RANGES, add_history, apply_gfs, errors, fit, gfs_models, run, spread_model,
)

from app.ml.forecast_v3 import has_ecmwf, weather_mean, with_first_forecast  # noqa: E402

SECOND = {"rounds": 300, "max_depth": 3, "learning_rate": 0.03, "colsample_bytree": 0.3, "min_child_weight": 20, "reg_lambda": 10}


def starts(t: pd.DataFrame) -> dict[str, np.ndarray]:
    return {c: 0.5 * weather_mean(t, c) + 0.5 * t[f"v3{c}"].to_numpy() for c in "xy"}


def second_stage(t: pd.DataFrame, inputs: list[str], seeds: int) -> dict[str, list]:
    s = starts(t)
    change = (t.to_wind - t.wind - t.v3w).to_numpy()
    known = ~np.isnan(change)
    return {
        "x": [fit(t[inputs], (t.dx.to_numpy() - s["x"]) / 100, HUBER, i, **SECOND) for i in range(seeds)],
        "y": [fit(t[inputs], (t.dy.to_numpy() - s["y"]) / 100, HUBER, i, **SECOND) for i in range(seeds)],
        "wind": [fit(t.loc[known, inputs], change[known], MAE, i, **SECOND) for i in range(seeds)],
    }


def apply_second(t: pd.DataFrame, models: dict[str, list], inputs: list[str]) -> np.ndarray:
    mean = {k: np.mean([run(m, t[inputs]) for m in v], axis=0) for k, v in models.items()}
    s = starts(t)
    return np.stack([s["x"] + 100 * mean["x"], s["y"] + 100 * mean["y"], t.v3w.to_numpy() + mean["wind"]], 1)


def with_ecmwf(late: pd.DataFrame, first: np.ndarray, folder: Path) -> pd.DataFrame:
    """Only the forecasts for which at least one ECMWF model shows the storm."""
    t = add_ecmwf(late.assign(_x=first[:, 0], _y=first[:, 1], _w=first[:, 2]), folder)
    t = pd.DataFrame(with_first_forecast({c: t[c] for c in t if c[0] != "_"}, t._x, t._y, t._w))
    return t[has_ecmwf(t)].reset_index(drop=True)


def main() -> None:
    storms_file, gfs_folder, ecmwf_folder, first_file, out = map(Path, sys.argv[1:6])
    models = joblib.load(first_file)
    storms = {s: o for s, o in load_storms(storms_file, "2020").items() if f"{o[0]['timestamp_utc']:%Y-%m-%d}" < TEST_FROM}
    table = history_table(storms)
    table["time"] = pd.to_datetime(table["time"], utc=True)
    table["first"] = table.groupby("sid").time.transform("min")
    table = table[table["first"] >= HISTORY_UNTIL]
    late = add_history(add_gfs(table, gfs_folder).reset_index(drop=True), models.history, models.history_inputs)
    first = np.empty((len(late), 3))
    for a, b in GroupKFold(5, shuffle=True, random_state=0).split(late, groups=late.sid):
        first[b] = apply_gfs(late.iloc[b], gfs_models(late.iloc[a], models.gfs_inputs, 1), models.gfs_inputs)
    t = with_ecmwf(late, first, ecmwf_folder)
    inputs = [c for c in t if c not in NOT_INPUTS]

    folds = list(GroupKFold(5, shuffle=True, random_state=1).split(t, groups=t.sid))
    held = np.empty((len(t), 3))
    for a, b in folds:
        held[b] = apply_second(t.iloc[b], second_stage(t.iloc[a], inputs, 1), inputs)
    report: dict = {"forecasts": len(t), "storms": t.sid.nunique()}
    models.final_inputs, models.final, models.version = tuple(inputs), second_stage(t, inputs, 3), "3.1.0"
    for name, error, floor in zip(("track", "wind"), errors(t, held), (10.0, 1.0), strict=True):
        ratio = np.full(len(t), np.nan)
        for a, b in folds:
            ratio[b] = error[b] / np.exp(run(spread_model(t.iloc[a], inputs, error[a], floor), t.iloc[b][inputs]))
        models.spread[f"final_{name}"] = spread_model(t, inputs, error, floor)
        models.ranges[f"final_{name}"] = {str(q): float(np.nanquantile(ratio, q)) for q in RANGES}
        report[name] = {"cv_mean_error": round(float(np.nanmean(error)), 2), "ranges": models.ranges[f"final_{name}"]}

    # Cut-off of the strengthen / hold / weaken label
    true = (t.to_wind - t.wind).to_numpy()
    ok = ~np.isnan(true)
    label = lambda v, c: (v >= c).astype(int) - (v <= -c).astype(int)  # noqa: E731
    f1 = {c: round(float(f1_score(label(true[ok], 10), label(held[ok, 2], c), average="macro")), 3) for c in range(3, 12)}
    report["label_cutoff_kts"], report["label_cv_macro_f1"] = max(f1, key=f1.get), f1
    joblib.dump(models, out, compress=3)
    print(json.dumps(report, indent=1), out.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main()
