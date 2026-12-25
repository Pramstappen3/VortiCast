#!/usr/bin/env python3
"""Train version 3.2.0: the wind and the strengthen / hold / weaken label also use the hurricane models.

    python -m src.training.forecast_v3.train_expert storms.csv ibtracs.csv gfs_folder ecmwf_folder adeck_folder \\
        forecast_v3_1.joblib out.joblib report.json

The track is taken from 3.1.0 unchanged. Forecasts from before ECMWF's archive (2021 to 2023) are used for learning, with
those inputs left empty, but all results below come from the later ones. The test storms are never loaded. Rules: ml/evaluation_reports/forecast_v3/pass_mark.md
"""

import csv
import gzip
import json
import sys
from collections import defaultdict
from pathlib import Path

import joblib
import numpy as np
import pandas as pd
import xgboost as xgb
from sklearn.metrics import f1_score
from sklearn.model_selection import GroupKFold

from src.training.forecast_v3.data import TEST_FROM, add_gfs, history_table, load_storms
from src.training.forecast_v3.train import HISTORY_UNTIL, MAE, NOT_INPUTS, RANGES, add_history, apply_gfs, fit, gfs_models, run, spread_model
from src.training.forecast_v3.train_final import with_ecmwf

from app.ml.forecast_v3 import has_ecmwf, with_first_forecast  # noqa: E402
from app.ml.hurricane_models import AIDS, INPUTS, LEADS, aid_features  # noqa: E402

WIND = {"rounds": 500, "max_depth": 3, "learning_rate": 0.03, "colsample_bytree": 0.3, "min_child_weight": 20, "reg_lambda": 10}
LABEL = {"rounds": 450, "max_depth": 4, "learning_rate": 0.03, "colsample_bytree": 0.3, "min_child_weight": 20, "reg_lambda": 10}
COVERAGE = 0.6  # share of the forecasts that get a label


def storm_numbers(tracks: Path) -> dict[tuple[str, str], str]:
    """ATCF number, such as al052025, by IBTrACS storm and hour."""
    out = {}
    with tracks.open(encoding="utf-8", newline="") as f:
        for r in csv.DictReader(f):
            if r["SID"][:4] >= "2020" and r["SID"][:1] == "2" and r["USA_ATCF_ID"].strip():
                out[r["SID"], r["ISO_TIME"][:13].replace("-", "").replace(" ", "")] = r["USA_ATCF_ID"].strip().lower()
    return out


def add_aids(table: pd.DataFrame, folder: Path, tracks: Path) -> pd.DataFrame:
    winds: dict[tuple[str, str], dict] = defaultdict(dict)
    for file in folder.glob("*.csv.gz"):
        with gzip.open(file, "rt") as f:
            for storm, cycle, aid, hours, _, _, wind, _ in csv.reader(f):
                if aid in AIDS and int(hours) in LEADS and wind not in ("", "0"):
                    winds[storm, cycle][aid, int(hours)] = float(wind)
    numbers = storm_numbers(tracks)
    rows = []
    for sid, time, wind in zip(table.sid, table.time, table.wind, strict=True):
        cycle = f"{time:%Y%m%d%H}"
        rows.append(aid_features(winds.get((numbers.get((sid, cycle), ""), cycle), {}), wind))
    return pd.concat([table.reset_index(drop=True), pd.DataFrame(rows)[list(INPUTS)].astype(np.float32)], axis=1)


def label(change: np.ndarray) -> np.ndarray:
    return (change >= 10).astype(int) - (change <= -10).astype(int) + 1  # weaken, hold, strengthen


def label_models(x: pd.DataFrame, y: np.ndarray, seeds: int) -> list[xgb.Booster]:
    settings = {k: v for k, v in LABEL.items() if k != "rounds"} | {
        "objective": "multi:softprob", "num_class": 3, "subsample": 0.6, "tree_method": "hist", "max_bin": 128, "nthread": 12}
    data = xgb.DMatrix(x.astype(np.float32), y)
    return [xgb.train(settings | {"seed": s}, data, LABEL["rounds"]) for s in range(seeds)]


def mean(models: list[xgb.Booster], x: pd.DataFrame) -> np.ndarray:
    return np.mean([run(m, x) for m in models], axis=0)


def scores(true: np.ndarray, chances: np.ndarray, sure: float) -> dict:
    said, best = chances.argmax(1), chances.max(1)
    out = {"macro_f1": f1_score(true, said, average="macro"), "accuracy": (true == said).mean()}
    m = best >= sure
    return out | {"sure_share": m.mean(), "sure_macro_f1": f1_score(true[m], said[m], average="macro"), "sure_accuracy": (true == said)[m].mean(),
                  "unsure_accuracy": (true == said)[~m].mean()}


def main() -> None:
    storms_file, tracks, gfs_folder, ecmwf_folder, adecks, first_file, out, report_file = map(Path, sys.argv[1:9])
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
    new = with_ecmwf(late, first, ecmwf_folder)
    old = late.assign(_x=first[:, 0], _y=first[:, 1], _w=first[:, 2]).merge(new[["sid", "time"]].assign(_in=1), on=["sid", "time"], how="left")
    old = old[old._in.isna()].reindex(columns=[*late.columns, "_x", "_y", "_w", *(c for c in new if c[:4] in ("aifs", "ifs_") and "_v3" not in c)])
    old = pd.DataFrame(with_first_forecast({c: old[c] for c in old if c[0] != "_"}, old._x, old._y, old._w))
    t = pd.concat([new, old], ignore_index=True)
    t = add_aids(t[t.wind.notna() & t.to_wind.notna()].reset_index(drop=True), adecks, tracks)
    weather = list(models.final_inputs)
    inputs = weather + [c for c in INPUTS if t[c].notna().mean() > 0.02]

    change = (t.to_wind - t.wind).to_numpy()
    y, rest = label(change), change - t.v3w.to_numpy()
    late = np.asarray(has_ecmwf(t))
    held, chances = np.empty(len(t)), np.empty((len(t), 3))
    folds = list(GroupKFold(5, shuffle=True, random_state=1).split(t, groups=t.sid))
    for a, b in folds:
        x, new = t.iloc[a][inputs], t.iloc[b][inputs]
        held[b] = t.v3w.to_numpy()[b] + run(fit(x, rest[a], MAE, 0, **WIND), new)
        chances[b] = mean(label_models(x, y[a], 2), new)
    error = np.abs(held - change)
    sure = float(np.quantile(chances[late].max(1), 1 - COVERAGE))
    ratio = np.full(len(t), np.nan)
    for a, b in folds:
        ratio[b] = error[b] / np.exp(run(spread_model(t.iloc[a], inputs, error[a], 1.0), t.iloc[b][inputs]))

    models.expert_inputs, models.version, models.sure = tuple(inputs), "3.2.0", sure
    models.expert = {"wind": [fit(t[inputs], rest, MAE, s, **WIND) for s in range(3)], "label": label_models(t[inputs], y, 3)}
    models.spread["expert_wind"] = spread_model(t, inputs, error, 1.0)
    models.ranges["expert_wind"] = {str(q): float(np.nanquantile(ratio[late], q)) for q in RANGES}
    joblib.dump(models, out, compress=3)
    report = {"learned_from": len(t), "storms": t.sid.nunique(), "forecasts": int(late.sum()), "with_hurricane_models": float(t.aid_mean24[late].notna().mean()),
              "with_chips": float(t.aid_chips24[late].notna().mean()), "cv_wind_mae": float(error[late].mean()), "sure_from": sure,
              "cv_label": scores(y[late], chances[late], sure), "wind_ranges": models.ranges["expert_wind"]}
    report_file.write_text(json.dumps(report, indent=2, default=float) + "\n")
    print(json.dumps(report, indent=1, default=float), out.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main()
