#!/usr/bin/env python3
"""Does the storm movement in ECMWF's AIFS and IFS improve v3? Cross-validation on training storms only.

    python -m src.training.forecast_v3.compare_ecmwf storms.csv gfs_folder ecmwf_folder report.json

Rules: ml/evaluation_reports/forecast_v3/pass_mark.md ("Second candidate"). The 124 test storms are never loaded.
"""

import json
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
import pandas as pd
import xgboost as xgb
from sklearn.model_selection import GroupKFold

from src.training.forecast_v3.data import TEST_FROM, add_gfs, history_table, load_storms
from src.training.forecast_v3.train import (
    HISTORY_UNTIL, HUBER, MAE, NOT_INPUTS, add_history, apply_gfs, gfs_models, history_models,
)

from app.ml.ecmwf import ecmwf_features  # noqa: E402

MODELS = ("gfs", "aifs", "ifs")


def _part(job: tuple[Path, list[tuple]]) -> list[dict]:
    file, rows = job
    with np.load(file) as z:
        sids, patch = list(z["sid"]), z["patch"]
    return [{"row": i, **ecmwf_features(patch[sids.index(s)], *place)} for i, s, *place in rows if s in sids]


def add_ecmwf(table: pd.DataFrame, folder: Path) -> pd.DataFrame:
    jobs: dict[Path, list[tuple]] = {}
    for r in table[["sid", "time", "lat", "now_lon", "vx", "vy"]].itertuples():
        jobs.setdefault(folder / f"{r.time:%Y%m%d%H}.npz", []).append((r.Index, r.sid, r.lat, r.now_lon, r.vx, r.vy))
    with ProcessPoolExecutor(6) as pool:
        rows = [r for part in pool.map(_part, [j for j in jobs.items() if j[0].exists()], chunksize=8) for r in part]
    return table.join(pd.DataFrame(rows).set_index("row"), how="inner").reset_index(drop=True)


def interval(change: np.ndarray, sid: pd.Series) -> list[float]:
    ok = ~np.isnan(change)
    g, names = pd.factorize(sid)
    total, count = np.bincount(g[ok], change[ok], len(names)), np.bincount(g[ok], minlength=len(names))
    draw = np.random.default_rng(0).integers(0, len(names), (4000, len(names)))
    return [round(float(v), 2) for v in np.percentile(total[draw].sum(1) / count[draw].sum(1), [2.5, 97.5])]


def main() -> None:
    storms_file, gfs_folder, ecmwf_folder, report_file = map(Path, sys.argv[1:5])
    storms = {s: o for s, o in load_storms(storms_file).items() if f"{o[0]['timestamp_utc']:%Y-%m-%d}" < TEST_FROM}
    table = history_table(storms)
    table["time"] = pd.to_datetime(table["time"], utc=True)
    table["first"] = table.groupby("sid").time.transform("min")
    inputs = [c for c in table if c not in NOT_INPUTS]
    early = table["first"] < HISTORY_UNTIL
    history = history_models(table[early], inputs)
    late = add_history(add_gfs(table[~early], gfs_folder).reset_index(drop=True), history, inputs)
    gfs_inputs = [c for c in late if c not in NOT_INPUTS]
    held = np.empty((len(late), 3))
    for a, b in GroupKFold(5, shuffle=True, random_state=0).split(late, groups=late.sid):
        held[b] = apply_gfs(late.iloc[b], gfs_models(late.iloc[a], gfs_inputs, 1), gfs_inputs)
    late["v3x"], late["v3y"], late["v3w"] = held.T
    t = add_ecmwf(late, ecmwf_folder)
    t = t[t[["aifs_dx24", "ifs_dx24"]].notna().any(axis=1)].reset_index(drop=True)

    x, y = t.dx.to_numpy(), t.dy.to_numpy()
    km = lambda a, b: np.hypot(np.asarray(a) - x, np.asarray(b) - y)  # noqa: E731
    report: dict = {"forecasts": len(t), "storms": t.sid.nunique(), "from": str(t.time.min())}
    report["track_km"] = {"v3": round(float(km(t.v3x, t.v3y).mean()), 1)}
    for m in MODELS:
        e = km(t[f"{m}_dx24"], t[f"{m}_dy24"])
        report["track_km"][f"{m} alone"] = [round(float(np.nanmean(e)), 1), int((~np.isnan(e)).sum())]
    mean = [np.nanmean(np.stack([t[f"{m}_d{c}24"] for m in MODELS]), axis=0) for c in "xy"]
    report["track_km"]["mean of the three"] = round(float(np.nanmean(km(*mean))), 1)
    start = [0.5 * a + 0.5 * t[f"v3{c}"].to_numpy() for a, c in zip(mean, "xy", strict=True)]
    report["track_km"]["mean of the three and v3"] = round(float(np.nanmean(km(*start))), 1)

    for m in ("aifs", "ifs"):
        for c in "xy":
            t[f"{m}_v3{c}"] = t[f"{m}_d{c}24"] - t[f"v3{c}"]
    data = t[[c for c in t if c not in NOT_INPUTS]].to_numpy(np.float32)
    folds = list(GroupKFold(5, shuffle=True, random_state=1).split(t, groups=t.sid))

    def second_stage(target: np.ndarray, objective: str) -> np.ndarray:
        out, known = np.empty(len(t)), ~np.isnan(target)
        params = {"objective": objective, "max_depth": 3, "learning_rate": 0.03, "subsample": 0.6, "colsample_bytree": 0.3,
                  "min_child_weight": 20, "reg_lambda": 10, "tree_method": "hist", "max_bin": 128, "nthread": 8}
        for a, b in folds:
            a = a[known[a]]
            out[b] = xgb.train(params, xgb.DMatrix(data[a], target[a]), 300).inplace_predict(data[b])
        return out

    new = [s + 100 * second_stage((v - s) / 100, HUBER) for s, v in zip(start, (x, y), strict=True)]
    report["track_km"]["v3 + ECMWF, trained"] = round(float(km(*new).mean()), 1)
    report["track_change_95"] = interval(km(*new) - km(t.v3x, t.v3y), t.sid)
    true = (t.to_wind - t.wind).to_numpy()
    wind = t.v3w.to_numpy() + second_stage(true - t.v3w.to_numpy(), MAE)
    old_kt, new_kt = np.abs(t.v3w.to_numpy() - true), np.abs(wind - true)
    report["wind_kt"] = {"v3": round(float(np.nanmean(old_kt)), 2), "v3 + ECMWF, trained": round(float(np.nanmean(new_kt)), 2)}
    report["wind_change_95"] = interval(new_kt - old_kt, t.sid)
    report_file.write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()
