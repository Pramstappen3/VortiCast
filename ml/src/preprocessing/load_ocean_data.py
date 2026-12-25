#!/usr/bin/env python3
"""Load real sea surface temperature and ocean heat around the stored storm tracks.

SST:  NOAA OISST v2.1, daily, 0.25 degree. The newest two weeks or so are preliminary files.
TCHP: NOAA/AOML Tropical Cyclone Heat Potential, daily, 0.25 degree.

    python -m src.preprocessing.load_ocean_data fetch sst track_points.csv work_dir
    python -m src.preprocessing.load_ocean_data load track_points.csv work_dir

track_points.csv has no header: storm id, storm code, seconds since 1970, latitude, longitude.
`fetch` keeps one small file per day in work_dir, so it can be stopped and started again.
`load` sends the values to the backend, which matches them to the track points. It needs
VORTICAST_INTERNAL_IMPORT_TOKEN in the environment.
"""

import argparse
import csv
import io
import json
import math
import os
import sys
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from pathlib import Path

import h5py
import requests
from scipy.io import netcdf_file

OISST = "https://www.ncei.noaa.gov/data/sea-surface-temperature-optimum-interpolation/v2.1/access/avhrr"
AOML = "https://cwcgom.aoml.noaa.gov/erddap/griddap/aomlTCHP"
STEP = 0.25
# Center of the first grid cell above zero, and downloads at the same time
GRIDS = {"sst": (0.125, 6), "tchp": (0.0, 3)}
DATASETS = {
    "sst": {
        "dataset_key": "noaa-oisst-v2.1-storm-tracks",
        "dataset_type": "SST",
        "data_category": "OBSERVATIONAL",
        "source_name": "NOAA OISST",
        "source_version": "v2.1",
        "variable_name": "sst",
        "units": "degC",
        "storage_reference": OISST,
        "provenance": "NOAA/NCEI daily 1/4 degree OISST v2.1. Only the grid cells around stored storm positions.",
    },
    "tchp": {
        "dataset_key": "noaa-aoml-tchp-storm-tracks",
        "dataset_type": "TCHP",
        "data_category": "OBSERVATIONAL",
        "source_name": "NOAA AOML TCHP",
        "source_version": "V2.1",
        "variable_name": "Tropical_Cyclone_Heat_Potential",
        "units": "kJ/cm2",
        "storage_reference": AOML,
        "provenance": "NOAA/AOML daily TCHP V2.1. Only the grid cells around stored storm positions.",
    },
}


def last_noon(seconds: int) -> datetime:
    """The newest daily value (12:00 UTC) that existed at this time, so no value comes from the future."""
    t = datetime.fromtimestamp(seconds, timezone.utc)
    noon = t.replace(hour=12, minute=0, second=0, microsecond=0)
    return noon if t >= noon else noon - timedelta(days=1)


def corners(lat: float, lon: float, offset: float) -> set[tuple[float, float]]:
    """The four grid cells around a position."""
    lat0 = math.floor((lat - offset) / STEP) * STEP + offset
    lon0 = math.floor((lon - offset) / STEP) * STEP + offset
    return {(a, (b + 180) % 360 - 180) for a in (lat0, lat0 + STEP) for b in (lon0, lon0 + STEP)}


def cells_by_day(points: Path, offset: float) -> dict[datetime, set[tuple[float, float]]]:
    days: dict[datetime, set[tuple[float, float]]] = defaultdict(set)
    with points.open() as f:
        for _, _, seconds, lat, lon in csv.reader(f):
            days[last_noon(int(seconds))] |= corners(float(lat), float(lon), offset)
    return days


def read_sst(day: datetime, cells: set) -> list | None:
    for suffix in ("", "_preliminary"):
        r = requests.get(f"{OISST}/{day:%Y%m}/oisst-avhrr-v02r01.{day:%Y%m%d}{suffix}.nc", timeout=60)
        if r.status_code == 404:
            continue
        r.raise_for_status()
        with h5py.File(io.BytesIO(r.content)) as f:
            raw = f["sst"][0, 0]
            fill, scale = int(f["sst"].attrs["_FillValue"][0]), float(f["sst"].attrs["scale_factor"][0])
        out = []
        for lat, lon in cells:
            v = raw[round((lat + 89.875) / STEP), round((lon % 360 - 0.125) / STEP)]
            if v != fill:
                out.append([lat, lon, round(float(v) * scale, 2)])
        return out
    return None


def read_tchp(day: datetime, cells: set) -> list | None:
    query = f"Tropical_Cyclone_Heat_Potential[({day:%Y-%m-%dT12:00:00Z})][(-90):(90)][(-180):(180)]"
    r = requests.get(f"{AOML}.nc?{query}", timeout=90)
    if r.status_code == 404:
        return None
    r.raise_for_status()
    with netcdf_file(io.BytesIO(r.content), mmap=False) as f:
        # The server answers with the nearest day it has, which can be another one.
        if abs(float(f.variables["time"][0]) - day.timestamp()) > 3600:
            return None
        raw = f.variables["Tropical_Cyclone_Heat_Potential"][0].copy()
    out = []
    for lat, lon in cells:
        v = float(raw[round((lat + 90) / STEP), round((lon + 180) / STEP)])
        if math.isfinite(v):
            out.append([lat, lon, round(v, 2)])
    return out


def fetch(kind: str, points: Path, work: Path) -> None:
    offset, workers = GRIDS[kind]
    folder = work / kind
    folder.mkdir(parents=True, exist_ok=True)
    days = cells_by_day(points, offset)
    todo = [d for d in sorted(days, reverse=True) if not (folder / f"{d:%Y%m%d}.json").exists()]
    read = read_sst if kind == "sst" else read_tchp

    def one(day: datetime) -> str:
        for attempt in range(3):
            try:
                values = read(day, days[day])
                break
            except (requests.RequestException, OSError) as error:
                if attempt == 2:
                    return f"failed {day:%Y-%m-%d}: {type(error).__name__}"
        target = folder / f"{day:%Y%m%d}.json"
        target.with_suffix(".part").write_text(json.dumps(values))
        target.with_suffix(".part").rename(target)
        return "missing" if values is None else "ok"

    done: dict[str, int] = defaultdict(int)
    with ThreadPoolExecutor(workers) as pool:
        for i, result in enumerate(pool.map(one, todo), 1):
            done[result] += 1
            if i % 100 == 0 or i == len(todo):
                print(kind, i, "of", len(todo), dict(done), flush=True)


def load(points: Path, work: Path, url: str) -> None:
    session = requests.Session()
    session.headers["X-Internal-Token"] = os.environ["VORTICAST_INTERNAL_IMPORT_TOKEN"]

    def post(path: str, body: dict) -> dict:
        r = session.post(f"{url}/internal/{path}", json=body, timeout=600)
        if not r.ok:
            sys.exit(f"{path}: {r.status_code} {r.text[:300]}")
        return r.json()

    loaded = []
    for kind, dataset in DATASETS.items():
        observations = []
        for file in sorted((work / kind).glob("*.json")):
            time = f"{datetime.strptime(file.stem, '%Y%m%d'):%Y-%m-%d}T12:00:00Z"
            for lat, lon, value in json.loads(file.read_text()) or []:
                observations.append({"valid_time_utc": time, "latitude": lat, "longitude": lon, "value": value})
        if not observations:
            continue
        info = dataset | {
            "spatial_resolution": "0.25 degree",
            "temporal_resolution": "daily",
            "coverage_start_utc": observations[0]["valid_time_utc"],
            "coverage_end_utc": observations[-1]["valid_time_utc"],
            "is_synthetic": False,
        }
        rejected = 0
        for i in range(0, len(observations), 10000):
            rejected += post("environmental/ingest", info | {"observations": observations[i : i + 10000]})["records_rejected"]
        loaded.append(dataset["dataset_key"])
        print(kind, len(observations), "values sent,", rejected, "rejected", flush=True)

    with points.open() as f:
        storms = sorted({int(row[0]) for row in csv.reader(f)}, reverse=True)
    options = {
        "datasetKeys": loaded,
        "maxTimeOffsetHours": 24,
        "historicalAsOf": True,
    }
    for storm in storms:
        # Recalculate, so that running this again with more days replaces the old matches.
        post(f"storms/{storm}/environmental-links/recalculate", options)
        post(f"storms/{storm}/environmental-features/generate", {"historicalAsOfMode": True})
    print(len(storms), "storms matched")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    p = commands.add_parser("fetch")
    p.add_argument("kind", choices=GRIDS)
    p.add_argument("points", type=Path)
    p.add_argument("work", type=Path)
    p = commands.add_parser("load")
    p.add_argument("points", type=Path)
    p.add_argument("work", type=Path)
    p.add_argument("--url", default="http://localhost:8000/api/v1")
    args = parser.parse_args()
    if args.command == "fetch":
        fetch(args.kind, args.points, args.work)
    else:
        load(args.points, args.work, args.url)
