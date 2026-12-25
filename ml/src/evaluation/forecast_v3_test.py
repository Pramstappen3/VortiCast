#!/usr/bin/env python3
"""Score the v3 forecast models once on the 124 test storms, next to v2 on the same forecasts.

    python -m src.evaluation.forecast_v3_test storms.csv gfs_folder forecast_v3.joblib v2_models_folder report.json

Rules: ml/evaluation_reports/forecast_v3/pass_mark.md
"""

import json
import sys
from pathlib import Path

import joblib
import numpy as np
import pandas as pd

from src.training.forecast_v3.data import TEST_FROM, TEST_TO, add_gfs, history_table, load_storms
from src.training.forecast_v3.train import apply_gfs, run

from app.ml.features_v3 import move  # noqa: E402
from app.ml.forecast_v3 import with_history  # noqa: E402


def km(lat1, lon1, lat2, lon2) -> np.ndarray:
    a, b, c, d = (np.radians(np.asarray(v, float)) for v in (lat1, lon1, lat2, lon2))
    h = np.sin((c - a) / 2) ** 2 + np.cos(a) * np.cos(c) * np.sin((d - b) / 2) ** 2
    return 2 * 6371 * np.arcsin(np.sqrt(h))


def interval(table: pd.DataFrame, new: str, old: str, rounds: int = 5000) -> list[float]:
    """95% interval of the change in mean error, resampling storms."""
    t = table[["sid", new, old]].dropna()
    g = (t[new] - t[old]).groupby(t.sid).agg(["sum", "count"]).to_numpy()
    pick = np.random.default_rng(0).integers(0, len(g), (rounds, len(g)))
    return [round(float(v), 2) for v in np.percentile(g[pick, 0].sum(1) / g[pick, 1].sum(1), [2.5, 97.5])]


def main() -> None:
    storms_file, gfs_folder, model_file, old_folder, report_file = map(Path, sys.argv[1:6])
    storms = {
        s: o for s, o in load_storms(storms_file, "2025").items()
        if TEST_FROM <= f"{min(x['timestamp_utc'] for x in o):%Y-%m-%d}" < TEST_TO
    }
    t = history_table(storms, old=True)
    t["time"] = pd.to_datetime(t["time"], utc=True)
    m = joblib.load(model_file)
    old_track = joblib.load(old_folder / "baseline_track_model_v2.joblib")
    old_wind = joblib.load(old_folder / "baseline_intensity_model_v2.joblib")
    old = [{k[3:]: v for k, v in r.items()} for r in t[[c for c in t if c.startswith("v2_")]].to_dict("records")]
    t = t[[c for c in t if not c.startswith("v2_")]].copy()
    where = np.array([old_track.predict(f) for f in old])
    t["v2_km"] = km(where[:, 0], where[:, 1], t.to_lat, t.to_lon)
    t["v2_kt"] = np.abs(np.array([old_wind.predict(f) for f in old]) - t.to_wind)

    x = t[m.history_inputs]
    t["hx"], t["hy"] = run(m.history["x"], x) * 100 + t.vx * 24, run(m.history["y"], x) * 100 + t.vy * 24
    t["hw"] = run(m.history["wind"], x)
    g = add_gfs(t, gfs_folder)
    g = pd.DataFrame(with_history({c: g[c] for c in g}, g.hx, g.hy, g.hw))
    g["fx"], g["fy"], g["fw"] = apply_gfs(g, m.gfs, m.gfs_inputs).T
    for name in ("track", "wind"):
        g[f"{name}_scale"] = np.exp(run(m.spread[name], g[m.gfs_inputs]))
    # A forecast without GFS data falls back to the history models, as in the app
    t = t.merge(g[["sid", "time", "fx", "fy", "fw", "gfs_dx24", "gfs_dy24", "track_scale", "wind_scale"]],
                on=["sid", "time"], how="left")
    has = t.fx.notna()

    def score(name: str, x: pd.Series, y: pd.Series, change: pd.Series | float) -> None:
        ends = np.array([move(*v) for v in zip(t.lat, t.now_lon, x, y, strict=True)])
        t[f"{name}_km"] = km(ends[:, 0], ends[:, 1], t.to_lat, t.to_lon)
        t[f"{name}_kt"] = np.abs(np.maximum(0, t.wind + change) - t.to_wind)

    score("same", t.vx * 24, t.vy * 24, 0)
    score("history", t.hx, t.hy, t.hw)
    score("gfs_alone", t.gfs_dx24.fillna(t.hx), t.gfs_dy24.fillna(t.hy), 0)
    score("v3", t.fx.fillna(t.hx), t.fy.fillna(t.hy), t.fw.fillna(t.hw))
    # v3 gives no wind without a recent wind reading, so those forecasts are left out for every model
    t.loc[t.v3_kt.isna(), "v2_kt"] = np.nan
    report = {"storms": t.sid.nunique(), "forecasts": len(t), "with_gfs": int(has.sum()), "wind_forecasts": int(t.v3_kt.notna().sum())}
    for unit in ("km", "kt"):
        for name in ("same", "v2", "history", "gfs_alone", "v3"):
            if (name, unit) == ("gfs_alone", "kt"):
                continue
            e = t[f"{name}_{unit}"]
            report[f"{name}_{unit}"] = {"mean": round(e.mean(), 2), "median": round(e.median(), 2), "p90": round(e.quantile(0.9), 2),
                                       "mean_6_hourly": round(e[t.hour == 0].mean(), 2)}
        for name in ("v3", "history"):
            report[f"{name}_minus_v2_{unit}_95"] = interval(t, f"{name}_{unit}", f"v2_{unit}")
    report["v3_minus_gfs_alone_km_95"] = interval(t, "v3_km", "gfs_alone_km")
    by_storm = t.groupby("sid")[["v3_km", "v2_km"]].mean()
    report["storms_where_v3_track_is_better"] = int((by_storm.v3_km < by_storm.v2_km).sum())
    for name, unit in (("track", "km"), ("wind", "kt")):
        ok = has & t[f"v3_{unit}"].notna()
        ratio = t.loc[ok, f"v3_{unit}"] / t.loc[ok, f"{name}_scale"]
        report[f"{name}_share_inside_range"] = {q: round(float((ratio <= v).mean()), 3) for q, v in m.ranges[name].items()}
        r = t.loc[ok, f"{name}_scale"] * m.ranges[name]["0.7"]
        report[f"{name}_70_range"] = {"smallest_tenth": round(r.quantile(0.1), 1), "median": round(r.median(), 1), "largest_tenth": round(r.quantile(0.9), 1)}
    # For the strengthen / hold / weaken label
    known = t.wind.notna() & t.to_wind.notna() & t.fw.notna()
    t[known][["sid", "time", "hour", "wind", "to_wind", "fw"]].to_csv(report_file.with_suffix(".changes.csv"), index=False)
    report_file.write_text(json.dumps(report, indent=2, default=float) + "\n")
    print(json.dumps(report, indent=1, default=float))


if __name__ == "__main__":
    main()
