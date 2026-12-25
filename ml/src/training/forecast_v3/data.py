"""Builds the training tables of the v3 forecast models."""

import csv
import sys
from collections import defaultdict
from concurrent.futures import ProcessPoolExecutor
from datetime import datetime, timedelta
from pathlib import Path

import numpy as np
import pandas as pd

ML = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ML.parent / "ml-service"))
from app.ml.features import extract_features_from_sequence  # noqa: E402
from app.ml.features_v3 import gfs_features, history_features, offset  # noqa: E402
from app.ml.gap_filling import fill_missing_readings  # noqa: E402

TEST_FROM, TEST_TO = "2025-10-03", "2026-11-20"
AHEAD = 24


def load_storms(path: Path, start: str = "1980") -> dict[str, list[dict]]:
    storms = defaultdict(list)
    with path.open() as f:
        for r in csv.DictReader(f):
            if r["ISO_TIME"] >= start:
                storms[r["SID"]].append({
                    "timestamp_utc": datetime.fromisoformat(r["ISO_TIME"].replace("Z", "+00:00")),
                    "latitude": float(r["LAT"]), "longitude": float(r["LON"]),
                    "wind_speed_kts": float(r["WMO_WIND"]) if r["WMO_WIND"] else None,
                    "central_pressure_mb": float(r["WMO_PRES"]) if r["WMO_PRES"] else None,
                    "basin": r["BASIN"],
                })
    return dict(storms)


def _rows(item: tuple[str, list[dict], bool]) -> list[dict]:
    sid, obs, old = item
    by_time = {o["timestamp_utc"]: o for o in obs}
    rows = []
    for i in range(1, len(obs)):
        now = obs[i]
        target = by_time.get(now["timestamp_utc"] + timedelta(hours=AHEAD))
        if target is None:
            continue
        past = obs[: i + 1]
        row = {"sid": sid, "time": now["timestamp_utc"], "basin": now["basin"], "now_lon": now["longitude"]}
        row |= history_features(past)
        row["dx"], row["dy"] = offset(now["latitude"], now["longitude"], target["latitude"], target["longitude"])
        row["to_lat"], row["to_lon"] = target["latitude"], target["longitude"]
        row["to_wind"] = np.nan if target["wind_speed_kts"] is None else target["wind_speed_kts"]
        if old:  # what v2 receives in the app
            row |= {f"v2_{k}": v for k, v in extract_features_from_sequence(fill_missing_readings(past)).items()}
        rows.append(row)
    return rows


def history_table(storms: dict[str, list[dict]], old: bool = False) -> pd.DataFrame:
    with ProcessPoolExecutor(12) as pool:
        parts = pool.map(_rows, [(s, o, old) for s, o in storms.items()], chunksize=16)
        return pd.DataFrame([r for part in parts for r in part])


def _gfs_rows(file: Path) -> list[dict]:
    with np.load(file) as z:
        sids, patches = z["sid"], z["patch"]
    when = datetime.strptime(file.stem, "%Y%m%d%H")
    return [(str(s), when, p) for s, p in zip(sids, patches, strict=True)]


def _gfs_part(job: tuple[Path, dict]) -> list[dict]:
    file, wanted = job
    return [
        {"sid": s, "time": when, **gfs_features(p, *wanted[s])}
        for s, when, p in _gfs_rows(file) if s in wanted
    ]


def add_gfs(table: pd.DataFrame, folder: Path) -> pd.DataFrame:
    wanted: dict[str, dict] = defaultdict(dict)
    for r in table[["sid", "time", "lat", "now_lon", "vx", "vy"]].itertuples():
        wanted[f"{r.time:%Y%m%d%H}"][r.sid] = (r.lat, r.now_lon, r.vx, r.vy)
    jobs = [(folder / f"{t}.npz", s) for t, s in wanted.items() if (folder / f"{t}.npz").exists()]
    with ProcessPoolExecutor(8) as pool:
        rows = [r for part in pool.map(_gfs_part, jobs, chunksize=8) for r in part]
    extra = pd.DataFrame(rows)
    extra["time"] = pd.to_datetime(extra["time"], utc=True)
    return table.merge(extra, on=["sid", "time"], how="inner")
