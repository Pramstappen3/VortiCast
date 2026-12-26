#!/usr/bin/env python3
"""Score version 3.2.0 (hurricane models, "not sure") on the test storms, next to 3.1.0 on the same forecasts.

    python -m src.evaluation.forecast_v32_test storms.csv ibtracs.csv gfs_folder ecmwf_folder adeck_folder forecast_v3_2.joblib report.json

Rules: ml/evaluation_reports/forecast_v3/pass_mark.md
"""

import json
import sys
from collections import Counter
from pathlib import Path

import joblib
import numpy as np
import pandas as pd
from sklearn.metrics import f1_score, precision_recall_fscore_support

from src.evaluation.forecast_v3_test import interval
from src.training.forecast_v3.data import TEST_FROM, TEST_TO, add_gfs, history_table, load_storms
from src.training.forecast_v3.train import add_history, apply_gfs, run
from src.training.forecast_v3.train_expert import add_aids, label, mean
from src.training.forecast_v3.train_final import apply_second, with_ecmwf

CUTOFF = 7.0  # of 3.1.0, on its wind forecast
HIGH = 0.82  # chance from which a label is called high confidence


def main() -> None:
    storms_file, tracks, gfs_folder, ecmwf_folder, adecks, model_file, report_file = map(Path, sys.argv[1:8])
    m = joblib.load(model_file)
    storms = {s: o for s, o in load_storms(storms_file, "2025").items()
              if TEST_FROM <= f"{min(x['timestamp_utc'] for x in o):%Y-%m-%d}" < TEST_TO}
    t = history_table(storms)
    t["time"] = pd.to_datetime(t["time"], utc=True)
    g = add_history(add_gfs(t, gfs_folder).reset_index(drop=True), m.history, m.history_inputs)
    first = apply_gfs(g, m.gfs, m.gfs_inputs)
    g["old"] = first[:, 2]
    e = with_ecmwf(g.drop(columns="old"), first, ecmwf_folder)
    e["old"] = apply_second(e, m.final, list(m.final_inputs))[:, 2]
    e = add_aids(e, adecks, tracks)
    inputs = list(m.expert_inputs)
    e["new"] = e.v3w + mean(m.expert["wind"], e[inputs])
    chances = mean(m.expert["label"], e[inputs])
    e["said"], e["chance"] = chances.argmax(1), chances.max(1)
    e["range"] = np.exp(run(m.spread["expert_wind"], e[inputs])) * m.ranges["expert_wind"]["0.7"]
    e["aids"], e["chips"] = e.aid_mean24.notna(), e.aid_chips24.notna()
    k = g[["sid", "time", "wind", "to_wind", "old"]].merge(
        e[["sid", "time", "old", "new", "said", "chance", "range", "aids", "chips"]], on=["sid", "time"], how="left", suffixes=("_v3", ""))
    k = k[k.wind.notna() & k.to_wind.notna()].reset_index(drop=True)
    own = k.new.notna()  # the others have no ECMWF data: v3 and the cut-off are used, as in the app
    k["old"] = k.old.fillna(k.old_v3)
    k["new"] = k.new.fillna(k.old)

    cut = lambda v: (v >= CUTOFF).astype(int) - (v <= -CUTOFF).astype(int) + 1  # noqa: E731
    true, old = label((k.to_wind - k.wind).to_numpy()), cut(k.old.to_numpy())
    said = np.where(own, k.said.fillna(0), old).astype(int)
    sure = (own & (k.chance >= m.sure)).to_numpy()
    k["old_kt"] = np.abs(np.maximum(0, k.wind + k.old) - k.to_wind)
    k["new_kt"] = np.abs(np.maximum(0, k.wind + k.new) - k.to_wind)

    def describe(guess: np.ndarray, use: np.ndarray) -> dict:
        p, r, f, n = precision_recall_fscore_support(true[use], guess[use], labels=range(3), zero_division=0)
        return {"forecasts": int(use.sum()), "macro_f1": f1_score(true[use], guess[use], average="macro"), "accuracy": (true == guess)[use].mean(),
                "macro_precision": p.mean(), "macro_recall": r.mean(), "wrong_way": (np.abs(true - guess)[use] == 2).mean(),
                **{c: {"precision": p[i], "recall": r[i], "f1": f[i], "n": int(n[i])} for i, c in enumerate(("weaken", "hold", "strengthen"))}}

    everything = np.ones(len(k), bool)
    where, change = np.unique(k.sid, return_inverse=True)[1], []
    for draw in np.random.default_rng(0).integers(0, where.max() + 1, (2000, where.max() + 1)):
        w = np.bincount(draw, minlength=where.max() + 1)[where]
        change.append(f1_score(true, said, average="macro", sample_weight=w) - f1_score(true, old, average="macro", sample_weight=w))
    report = {
        "storms": k.sid.nunique(), "forecasts": len(k), "with_label_model": int(own.sum()),
        "with_hurricane_models": float((k.aids == True).mean()), "with_chips": float((k.chips == True).mean()),  # noqa: E712
        "wind_mae": {"v3.1": k.old_kt.mean(), "v3.2": k.new_kt.mean(), "change_95": interval(k, "new_kt", "old_kt")},
        "wind_inside_70_range": float((k.new_kt <= k.range)[own].mean()),
        "label_v3.1": describe(old, everything), "label_v3.2_all": describe(said, everything),
        "macro_f1_change_95": np.percentile(change, [2.5, 97.5]).tolist(),
        "sure_share": sure.mean(), "label_v3.2_sure": describe(said, sure), "label_v3.2_not_sure": describe(said, ~sure),
        "said": dict(Counter(np.array(["weaken", "hold", "strengthen"])[said[sure]].tolist())),
    }
    high = (own & (k.chance >= HIGH)).to_numpy()
    report |= {"high_share": high.mean(), "label_v3.2_high": describe(said, high), "label_v3.2_sure_not_high": describe(said, sure & ~high)}
    changes = np.array([f1_score(true[high], said[high], average="macro", sample_weight=np.bincount(d, minlength=where.max() + 1)[where][high])
                        for d in np.random.default_rng(1).integers(0, where.max() + 1, (2000, where.max() + 1))])
    report["high_macro_f1_95"] = np.percentile(changes, [2.5, 97.5]).tolist()
    report["passed"] = bool(report["wind_mae"]["change_95"][1] < 0 and report["label_v3.2_all"]["macro_f1"] >= report["label_v3.1"]["macro_f1"])
    report = json.loads(json.dumps(report, default=float), parse_float=lambda v: round(float(v), 4))
    report_file.write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()
