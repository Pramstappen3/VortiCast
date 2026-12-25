#!/usr/bin/env python3
"""Add the daytime infrared image of the same satellite pass to each colour image of live_image_collector.

    python -m src.preprocessing.live_infrared_collector out_dir index_2002-07-04_2025-10-03.csv

Same area and size as the colour image. Saved as PNG in out_dir/infrared. Can be stopped and started again.
"""

import argparse
import csv
import io
import threading
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from pathlib import Path

import requests
from PIL import Image

from src.preprocessing.live_image_collector import GIBS_URL, HALF, PIXELS, parts

LAYERS = {
    "TERRA": "MODIS_Terra_Brightness_Temp_Band31_Day", "AQUA": "MODIS_Aqua_Brightness_Temp_Band31_Day",
    "SNPP": "VIIRS_SNPP_Brightness_Temp_BandI5_Day", "NOAA20": "VIIRS_NOAA20_Brightness_Temp_BandI5_Day",
    "NOAA21": "VIIRS_NOAA21_Brightness_Temp_BandI5_Day",
}
SIDE = 288
local = threading.local()


def fetch(row: dict, folder: Path) -> str:
    target = folder / (Path(row["file"]).stem + ".png")
    if target.exists():
        return "ok"
    if not hasattr(local, "session"):
        local.session = requests.Session()
    p = {"lon": float(row["lon"]), "day": datetime.fromisoformat(row["day"])}
    south, canvas, x, pieces = float(row["lat"]) - HALF, Image.new("RGBA", (SIDE, SIDE)), 0, parts(p)
    for i, (west, east, day) in enumerate(pieces):
        width = SIDE - x if i == len(pieces) - 1 else round(SIDE * (east - west) / (2 * HALF))
        if width < 1:
            continue
        for attempt in range(3):
            try:
                answer = local.session.get(GIBS_URL, timeout=(5, 40), params={
                    "SERVICE": "WMS", "REQUEST": "GetMap", "VERSION": "1.3.0", "STYLES": "", "CRS": "EPSG:4326",
                    "LAYERS": LAYERS[row["source"]], "FORMAT": "image/png", "TRANSPARENT": "TRUE", "TIME": f"{day:%Y-%m-%d}",
                    "BBOX": f"{south:.3f},{west:.3f},{south + 2 * HALF:.3f},{east:.3f}", "WIDTH": width, "HEIGHT": SIDE,
                })
                answer.raise_for_status()
                canvas.paste(Image.open(io.BytesIO(answer.content)).convert("RGBA"), (x, 0))
                break
            except (requests.RequestException, OSError):
                if attempt == 2:
                    return "error"
        x += width
    if canvas.getextrema()[3][1] == 0:
        return "empty"
    canvas.save(target.with_suffix(".part"), "PNG")
    target.with_suffix(".part").rename(target)
    return "ok"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", type=Path)
    parser.add_argument("index")
    parser.add_argument("--workers", type=int, default=12)
    args = parser.parse_args()
    with (args.out / args.index).open() as f:
        rows = list(csv.DictReader(f))
    folder = args.out / "infrared"
    folder.mkdir(exist_ok=True)
    counts: Counter[str] = Counter()
    with ThreadPoolExecutor(args.workers) as pool:
        for i, result in enumerate(pool.map(lambda r: fetch(r, folder), rows), 1):
            counts[result] += 1
            if i % 500 == 0 or i == len(rows):
                print(i, "of", len(rows), dict(counts), flush=True)


if __name__ == "__main__":
    main()
