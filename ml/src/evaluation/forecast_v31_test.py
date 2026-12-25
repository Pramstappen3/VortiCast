#!/usr/bin/env python3
"""Score version 3.1.0 (v3 plus ECMWF) once on the 124 test storms, next to v3 and v2 on the same forecasts.

    python -m src.evaluation.forecast_v31_test storms.csv gfs_folder ecmwf_folder forecast_v3_1.joblib v2_folder report.json CUTOFF

CUTOFF is the strengthen/hold/weaken cut-off that train_final chose. Rules: ml/evaluation_reports/forecast_v3/pass_mark.md
"""

import json
import sys
from pathlib import Path

import joblib
import numpy as np
import pandas as pd
from sklearn.metrics import f1_score

from src.evaluation.forecast_v3_test import interval, km
from src.training.forecast_v3.data import TEST_FROM, TEST_TO, add_gfs, history_table, load_storms
from src.training.forecast_v3.train import add_history, apply_gfs, run
from src.training.forecast_v3.train_final import apply_second, with_ecmwf

from app.ml.features_v3 import move  # noqa: E402


def main() -> None:
    storms_file, gfs_folder, ecmwf_folder, model_file, old_folder, report_file = map(Path, sys.argv[1:7])
    cutoff = float(sys.argv[7])
    m = joblib.load(model_file)
    storms = {s: o for s, o in load_storms(storms_file, "2025").items()
              if TEST_FROM <= f"{min(x['timestamp_utc'] for x in o):%Y-%m-%d}" < TEST_TO}
    t = history_table(storms, old=True)
    t["time"] = pd.to_datetime(t["time"], utc=True)
    v2 = [{k[3:]: v for k, v in r.items()} for r in t[[c for c in t if c.startswith("v2_")]].to_dict("records")]
    old_track = joblib.load(old_folder / "baseline_track_model_v2.joblib")
    old_wind = joblib.load(old_folder / "baseline_intensity_model_v2.joblib")
    where = np.array([old_track.predict(f) for f in v2])
    t = t[[c for c in t if not c.startswith("v2_")]].copy()
    t["v2_km"] = km(where[:, 0], where[:, 1], t.to_lat, t.to_lon)
    t["v2_kt"] = np.abs(np.array([old_wind.predict(f) for f in v2]) - t.to_wind)

    g = add_history(add_gfs(t, gfs_folder).reset_index(drop=True), m.history, m.history_inputs)
    first = apply_gfs(g, m.gfs, m.gfs_inputs)
    for i, c in enumerate(("x", "y", "w")):
        g[f"first_{c}"] = first[:, i]
    for n in ("track", "wind"):
        g[f"{n}_range"] = np.exp(run(m.spread[n], g[m.gfs_inputs])) * m.ranges[n]["0.7"]
    e = with_ecmwf(g.drop(columns=["v2_km", "v2_kt", "first_x", "first_y", "first_w", "track_range", "wind_range"]), first, ecmwf_folder)
    inputs = list(m.final_inputs)
    e["final_x"], e["final_y"], e["final_w"] = apply_second(e, m.final, inputs).T
    for n in ("track", "wind"):
        e[f"final_{n}_range"] = np.exp(run(m.spread[f"final_{n}"], e[inputs])) * m.ranges[f"final_{n}"]["0.7"]
    extra = ["final_x", "final_y", "final_w", "final_track_range", "final_wind_range", "aifs_dx24", "aifs_dy24", "ifs_dx24", "ifs_dy24"]
    g = g.merge(e[["sid", "time", *extra]], on=["sid", "time"], how="left")
    used = g.final_x.notna()
    for a, b in (("final_x", "first_x"), ("final_y", "first_y"), ("final_w", "first_w"),
                 ("final_track_range", "track_range"), ("final_wind_range", "wind_range")):
        g[a] = g[a].fillna(g[b])  # without ECMWF, v3 is used, as in the app

    for name, x, y, w in (("v3", g.first_x, g.first_y, g.first_w), ("v31", g.final_x, g.final_y, g.final_w),
                          ("gfs_alone", g.gfs_dx24, g.gfs_dy24, None), ("aifs_alone", g.aifs_dx24, g.aifs_dy24, None),
                          ("ifs_alone", g.ifs_dx24, g.ifs_dy24, None)):
        ends = np.array([move(*v) for v in zip(g.lat, g.now_lon, x, y, strict=True)])
        g[f"{name}_km"] = km(ends[:, 0], ends[:, 1], g.to_lat, g.to_lon)
        if w is not None:
            g[f"{name}_kt"] = np.abs(np.maximum(0, g.wind + w) - g.to_wind)
    g.loc[g.v31_kt.isna(), "v2_kt"] = np.nan

    report: dict = {"storms": g.sid.nunique(), "forecasts": len(g), "of_all": len(t), "with_ecmwf": int(used.sum()),
                    "wind_forecasts": int(g.v31_kt.notna().sum())}
    for name in ("v2_km", "gfs_alone_km", "aifs_alone_km", "ifs_alone_km", "v3_km", "v31_km", "v2_kt", "v3_kt", "v31_kt"):
        report[name] = {"mean": g[name].mean(), "median": g[name].median(), "p90": g[name].quantile(0.9), "n": int(g[name].notna().sum())}
    for unit in ("km", "kt"):
        for other in ("v3", "v2"):
            report[f"v31_minus_{other}_{unit}_95"] = interval(g, f"v31_{unit}", f"{other}_{unit}")
    for n, unit in (("track", "km"), ("wind", "kt")):
        ok = g[f"v31_{unit}"].notna()
        report[f"{n}_inside_70_range"] = float((g[f"v31_{unit}"] <= g[f"final_{n}_range"])[ok].mean())
        report[f"{n}_70_range_median"] = float(g.loc[ok, f"final_{n}_range"].median())
    k = g[g.wind.notna() & g.to_wind.notna() & g.final_w.notna()]
    label = lambda v, c: (v >= c).astype(int) - (v <= -c).astype(int)  # noqa: E731
    true, said = label((k.to_wind - k.wind).to_numpy(), 10), label(k.final_w.to_numpy(), cutoff)
    report["label"] = {"cutoff_kts": cutoff, "accuracy": float((true == said).mean()), "macro_f1": float(f1_score(true, said, average="macro")),
                       "wrong_way": float((np.abs(true - said) == 2).mean()),
                       **{f"{w}_right": float((true[said == v] == v).mean()) for w, v in (("weaken", -1), ("hold", 0), ("strengthen", 1))}}
    text = json.dumps(report, indent=1, default=lambda v: float(v))
    report_file.write_text(text + "\n")
    print(text)


if __name__ == "__main__":
    main()
