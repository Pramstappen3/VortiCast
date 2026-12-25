#!/usr/bin/env python3
"""Make ml-service/app/ml/data/maps.npz: distance to the coast and the usual sea temperature of each month.

    python -m src.training.forecast_v3.make_maps lsmask.oisst.nc sst.ltm.1991-2020.nc

Both files come from https://downloads.psl.noaa.gov/Datasets/ (noaa.oisst.v2.highres and noaa.oisst.v2).
"""

import sys
from pathlib import Path

import numpy as np
import xarray as xr
from scipy.ndimage import distance_transform_edt
from scipy.spatial import cKDTree

OUT = Path(__file__).resolve().parents[4] / "ml-service" / "app" / "ml" / "data" / "maps.npz"


def sphere(lat: np.ndarray, lon: np.ndarray) -> np.ndarray:
    a, b = np.radians(lat), np.radians(lon)
    return np.stack([np.cos(a) * np.cos(b), np.cos(a) * np.sin(b), np.sin(a)], -1)


def main() -> None:
    mask = xr.open_dataset(sys.argv[1], decode_times=False)["lsmask"][0]
    sea = mask.values > 0.5
    lat, lon = np.meshgrid(mask.lat.values, mask.lon.values, indexing="ij")
    points = sphere(lat, lon)
    distance = np.empty(sea.shape)
    for here in (True, False):
        chord, _ = cKDTree(points[sea != here]).query(points[sea == here], workers=-1)
        distance[sea == here] = 2 * 6371 * np.arcsin(np.minimum(1, chord / 2)) * (1 if here else -1)

    sst = xr.open_dataset(sys.argv[2], decode_times=False)["sst"]
    sst = sst.sortby("lat").values  # 1 degree, from 89.5S and 0.5E
    land = xr.open_dataset(sys.argv[1], decode_times=False)["lsmask"][0].coarsen(lat=4, lon=4).mean().values < 0.3
    for month in sst:
        i, j = distance_transform_edt(land, return_distances=False, return_indices=True)
        month[:] = month[i, j]
    OUT.parent.mkdir(exist_ok=True)
    np.savez_compressed(OUT, coast_km=distance[::2, ::2].round().astype(np.int16), sst_c=sst.astype(np.float16))
    print(OUT, OUT.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main()
