#!/usr/bin/env python3
"""Train the model that corrects the averaged wind with a storm's whole series of day and night passes.

    python -m src.training.satellite_live.train_series images_dir index.csv out.joblib report.json \\
        --folds fold_0.pt fold_1.pt fold_2.pt --night night_training.csv night_validation.csv

The fold networks come from `train_infrared --validate --fold K`, so every estimate used here is of a storm that its network
has not seen. Rules: ml/evaluation_reports/satellite_live/pass_mark_infrared.md
"""

import argparse
import json
from collections import defaultdict
from datetime import datetime
from pathlib import Path

import joblib
import numpy as np
import torch
import xgboost as xgb
from sklearn.metrics import f1_score
from sklearn.model_selection import GroupKFold

from src.preprocessing.tcir_preprocessor import wind_to_class
from src.training.satellite_live import train as colour
from src.training.satellite_live import train_infrared as infrared
from src.training.satellite_live.storm_series import HOURS, INPUTS, features

STARTS = (22.0, 26.0, 42.0, 62.0, 93.0, 115.0, 140.4)
GROUPS = (34.0, 64.0, 96.0)
BASE = INPUTS.index("day_10")
PARAMS = {"objective": "reg:absoluteerror", "max_depth": 5, "learning_rate": 0.03, "subsample": 0.6, "colsample_bytree": 0.4,
          "min_child_weight": 30, "reg_lambda": 10, "tree_method": "hist", "nthread": 6}
ROUNDS, SEEDS = 400, 3


def hours(rows: list[dict]) -> np.ndarray:
    return np.array([datetime.fromisoformat(r["time"]).timestamp() / 3600 for r in rows])


def table(day: list[dict], day_wind: np.ndarray, night: list[dict], night_wind: np.ndarray) -> np.ndarray:
    """One row of inputs per day image, from this storm's passes up to that moment."""
    groups = []
    for rows, wind in ((day, day_wind), (night, night_wind)):
        g = defaultdict(list)
        for r, t, w in zip(rows, hours(rows), wind, strict=True):
            g[r["sid"]].append((t, float(w)))
        groups.append(g)
    out = []
    for r, now, wind in zip(day, hours(day), day_wind, strict=True):
        d, n = ([(now - t, w) for t, w in g.get(r["sid"], []) if 0 <= now - t <= HOURS] for g in groups)
        d = [(0.0, float(wind)), *(x for x in d if x[0] > 0)]
        out.append(features(d, n, float(r["lat"]), float(r["lon"]), datetime.fromisoformat(r["time"])))
    return np.array(out, np.float32)


def night_winds(rows: list[dict], nets: list[Path], device: str, chunk: int = 2000) -> np.ndarray:
    """Mean estimate of the networks, from the infrared image alone."""
    winds = np.zeros(len(rows))
    for path in nets:
        saved = torch.load(path, map_location="cpu", weights_only=True)
        net = infrared.build(saved["backbone"], pretrained=False)
        net.load_state_dict({k: v.float() if v.is_floating_point() else v for k, v in saved["state"].items()})
        net = net.to(device)
        for i in range(0, len(rows), chunk):
            part = rows[i : i + chunk]
            x = np.stack([infrared.night_image(r["path"], float(r["lat"]) < 0)[0] for r in part])
            winds[i : i + chunk] += infrared.predict(net, infrared.Images(np.zeros_like(x), x), np.arange(len(x)), device, turns=2, batch=8)[1]
    return winds / len(nets)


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
    parser.add_argument("--night", nargs="+", required=True)
    args = parser.parse_args()
    device = "cuda" if torch.cuda.is_available() else "cpu"

    rows = colour.load(args.folder, args.index)[0]
    wind = np.array([float(r["wind"]) for r in rows])
    sid = np.array([r["sid"] for r in rows])
    alone = np.full(len(rows), np.nan)
    net_of = {}
    for path in args.folds:
        saved = np.load(path.with_suffix(".npz"))
        alone[saved["pick"]] = saved["wind"]
        net_of |= dict.fromkeys(sid[saved["pick"]].tolist(), path)
    if np.isnan(alone).any():
        raise SystemExit("The folds do not cover every image.")

    cache = args.out.with_suffix(".night.npz")
    night = [r for r in infrared.load_night(args.folder, args.night) if r["sid"] in net_of]
    if not cache.exists():
        dark = np.full(len(night), np.nan)
        for path in args.folds:
            mine = [i for i, r in enumerate(night) if net_of[r["sid"]] == path]
            dark[mine] = night_winds([night[i] for i in mine], [path], device)
        np.savez(cache, wind=dark, names=[r["file"] for r in night])
    saved = np.load(cache)
    if saved["names"].tolist() != [r["file"] for r in night]:
        raise SystemExit(f"{cache} belongs to other images. Remove it and start again.")

    x = table(rows, alone, night, saved["wind"])
    held = np.zeros(len(rows))
    for a, b in GroupKFold(5).split(x, groups=sid):
        held[b] = estimate(train(x[a], wind[a], 1), x[b])
    # Typical error for a given estimate: spread = a + b * wind
    level = np.clip(held, 0, None)
    b, a = np.polyfit(level, np.abs(held - wind) * np.sqrt(np.pi / 2), 1)
    models = train(x, wind)
    joblib.dump({"inputs": INPUTS, "models": models}, args.out, compress=3)
    report = {
        "images": len(rows), "night_images": len(night), "storms": len(set(sid)), "spread": [round(float(a), 2), round(float(b), 4)],
        "average_only": scores(wind, x[:, BASE]), "series_cv": scores(wind, held),
        "largest_gains": sorted(((round(v), INPUTS[int(k[1:])]) for k, v in models[0].get_score(importance_type="total_gain").items()), reverse=True)[:8],
    }
    args.report.write_text(json.dumps(report, indent=1) + "\n")
    print(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()
