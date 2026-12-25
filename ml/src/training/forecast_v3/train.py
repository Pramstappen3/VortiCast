#!/usr/bin/env python3
"""Train the v3 forecast models. The 124 test storms are never loaded into a model or a choice.

    python -m src.training.forecast_v3.train storms.csv gfs_folder out.joblib

Rules: ml/evaluation_reports/forecast_v3/pass_mark.md
"""

import json
import sys
from pathlib import Path

import joblib
import numpy as np
import pandas as pd
import xgboost as xgb
from sklearn.model_selection import GroupKFold

from src.training.forecast_v3.data import TEST_FROM, add_gfs, history_table, load_storms

from app.ml.forecast_v3 import ForecastModels, track_start, with_history  # noqa: E402  (path set by data.py)

HISTORY_UNTIL = "2021-01-01"  # the history models never see the storms that the GFS models learn from
NOT_INPUTS = {"sid", "time", "basin", "now_lon", "dx", "dy", "to_lat", "to_lon", "to_wind", "first"}
HUBER, MAE = "reg:pseudohubererror", "reg:absoluteerror"
SETTINGS = json.loads((Path(__file__).parent / "settings.json").read_text())
RANGES = (0.5, 0.7, 0.9)


def fit(x: pd.DataFrame, y: np.ndarray, objective: str, seed: int = 0, **settings) -> xgb.Booster:
    rounds = settings.pop("rounds")
    params = {"objective": objective, "subsample": 0.6, "tree_method": "hist", "max_bin": 128, "nthread": 12, "seed": seed}
    return xgb.train(params | settings, xgb.DMatrix(x.astype(np.float32), y), rounds)


def run(model: xgb.Booster, x: pd.DataFrame) -> np.ndarray:
    return model.predict(xgb.DMatrix(x.astype(np.float32)))


def history_models(table: pd.DataFrame, inputs: list[str]) -> dict[str, xgb.Booster]:
    s, w = SETTINGS["history"], SETTINGS["history_wind"]
    known = (table.to_wind.notna() & table.wind.notna()).to_numpy()
    return {
        "x": fit(table[inputs], ((table.dx - table.vx * 24) / 100).to_numpy(), HUBER, **s),
        "y": fit(table[inputs], ((table.dy - table.vy * 24) / 100).to_numpy(), HUBER, **s),
        "wind": fit(table.loc[known, inputs], (table.to_wind - table.wind).to_numpy()[known], MAE, **w),
    }


def add_history(table: pd.DataFrame, models: dict[str, xgb.Booster], inputs: list[str]) -> pd.DataFrame:
    x = table[inputs]
    hx, hy = run(models["x"], x) * 100 + table.vx * 24, run(models["y"], x) * 100 + table.vy * 24
    return pd.DataFrame(with_history({c: table[c] for c in table}, hx, hy, run(models["wind"], x)))


def gfs_models(table: pd.DataFrame, inputs: list[str], seeds: int) -> dict[str, list[xgb.Booster]]:
    sx, sy = track_start(table)
    known = (table.to_wind.notna() & table.wind.notna()).to_numpy()
    out: dict[str, list[xgb.Booster]] = {"x": [], "y": [], "wind": []}
    for seed in range(seeds):
        out["x"].append(fit(table[inputs], ((table.dx - sx) / 100).to_numpy(), HUBER, seed, **SETTINGS["track"]))
        out["y"].append(fit(table[inputs], ((table.dy - sy) / 100).to_numpy(), HUBER, seed, **SETTINGS["track"]))
        y = (table.to_wind - table.wind).to_numpy()[known]
        out["wind"].append(fit(table.loc[known, inputs], y, SETTINGS["wind_objective"], seed, **SETTINGS["wind"]))
    return out


def apply_gfs(table: pd.DataFrame, models: dict[str, list[xgb.Booster]], inputs: list[str]) -> np.ndarray:
    """Columns: km east, km north, change of wind."""
    x, (sx, sy) = table[inputs], track_start(table)
    mean = {k: np.mean([run(m, x) for m in v], axis=0) for k, v in models.items()}
    return np.stack([sx + 100 * mean["x"], sy + 100 * mean["y"], mean["wind"]], 1)


def errors(table: pd.DataFrame, forecast: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    return (np.hypot(forecast[:, 0] - table.dx, forecast[:, 1] - table.dy).to_numpy(),
            np.abs(forecast[:, 2] - (table.to_wind - table.wind)).to_numpy())


def spread_model(table: pd.DataFrame, inputs: list[str], error: np.ndarray, floor: float) -> xgb.Booster:
    """Expected error of a forecast, learned from errors on storms that the forecast had not seen."""
    known = ~np.isnan(error)
    return fit(table.loc[known, inputs], np.log(error[known] + floor), "reg:squarederror", **SETTINGS["spread"])


def main() -> None:
    storms_file, gfs_folder, out = map(Path, sys.argv[1:4])
    storms = {s: o for s, o in load_storms(storms_file).items() if f"{o[0]['timestamp_utc']:%Y-%m-%d}" < TEST_FROM}
    table = history_table(storms)
    table["time"] = pd.to_datetime(table["time"], utc=True)
    table["first"] = table.groupby("sid").time.transform("min")
    history_inputs = [c for c in table if c not in NOT_INPUTS]
    early = table["first"] < HISTORY_UNTIL
    history = history_models(table[early], history_inputs)
    late = add_history(add_gfs(table[~early], gfs_folder).reset_index(drop=True), history, history_inputs)
    gfs_inputs = [c for c in late if c not in NOT_INPUTS]
    print(f"{early.sum()} history forecasts, {len(late)} GFS forecasts of {late.sid.nunique()} storms", flush=True)

    folds = list(GroupKFold(5, shuffle=True, random_state=0).split(late, groups=late.sid))
    held = np.empty((len(late), 3))
    for a, b in folds:
        held[b] = apply_gfs(late.iloc[b], gfs_models(late.iloc[a], gfs_inputs, 1), gfs_inputs)
    report = {}
    models = ForecastModels(history_inputs, gfs_inputs, history, gfs_models(late, gfs_inputs, SETTINGS["seeds"]))
    for name, error, floor in zip(("track", "wind"), errors(late, held), (10.0, 1.0), strict=True):
        known = ~np.isnan(error)
        ratio = np.full(len(late), np.nan)
        for a, b in folds:  # error ranges are also checked on storms they were not made from
            ratio[b] = error[b] / np.exp(run(spread_model(late.iloc[a], gfs_inputs, error[a], floor), late.iloc[b][gfs_inputs]))
        models.spread[name] = spread_model(late, gfs_inputs, error, floor)
        models.ranges[name] = {str(q): float(np.nanquantile(ratio, q)) for q in RANGES}
        inside = {q: round(float(np.mean([  # range from four folds, checked on the fifth
            (ratio[b][known[b]] <= np.nanquantile(np.delete(ratio, b), q)).mean() for _, b in folds])), 3) for q in RANGES}
        report[name] = {"cv_mean_error": round(float(np.nanmean(error)), 2), "cv_median_error": round(float(np.nanmedian(error)), 2),
                        "forecasts": int(known.sum()), "cv_share_inside_range": inside, "ranges": models.ranges[name]}
    # Without GFS the app uses the history models alone. These storms were unknown to them.
    own = np.abs(late.hw - (late.to_wind - late.wind))
    for name, error in (("history_track", np.hypot(late.hx - late.dx, late.hy - late.dy)), ("history_wind", own)):
        models.ranges[name] = {str(q): float(np.nanquantile(error, q)) for q in RANGES}
        report[name] = {"mean_error": round(float(np.nanmean(error)), 2), "ranges": models.ranges[name]}
    out.parent.mkdir(parents=True, exist_ok=True)
    joblib.dump(models, out, compress=3)
    print(json.dumps(report, indent=1), out.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main()
