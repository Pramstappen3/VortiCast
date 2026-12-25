#!/usr/bin/env python3
"""Feed the satellite model with new NASA images at regular intervals.

Each cycle:
1. updates storm positions from the IBTrACS list of active storms,
2. asks for a new track and wind forecast for each recent storm whose position is new,
3. adds the sea temperature under each recent storm once NOAA has published that day,
4. finds the daytime satellite passes over each recent storm,
5. sends every image that is new and usable to the backend, which runs the T-number model on it.

The model was trained on daytime colour photos, so only those are used. Each satellite takes about
one a day per storm, which means most cycles find nothing new.
"""

from __future__ import annotations

import argparse
import io
import logging
import os
import tempfile
import time
from collections import defaultdict
from dataclasses import dataclass, replace
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

import numpy as np
import requests
from PIL import Image

from src.preprocessing.ibtracs_cleaner import clean_ibtracs_csv
from src.preprocessing.load_ocean_data import GRIDS, OceanStore, corners, last_noon, read_sst
from src.preprocessing.sync_to_backend import sync_to_backend

logger = logging.getLogger("vorticast.live_feed")

ACTIVE_STORMS_URL = (
    "https://www.ncei.noaa.gov/data/international-best-track-archive-for-climate-stewardship-ibtracs"
    "/v04r01/access/csv/ibtracs.ACTIVE.list.v04r01.csv"
)
GIBS_URL = "https://gibs.earthdata.nasa.gov/wms/epsg4326/best/wms.cgi"
# Local solar hour of the daytime pass, and the first day with images.
SATELLITES = {
    "VIIRS_NOAA20": ("VIIRS_NOAA20_CorrectedReflectance_TrueColor", 13.5, datetime(2018, 1, 5, tzinfo=UTC)),
    "VIIRS_NOAA21": ("VIIRS_NOAA21_CorrectedReflectance_TrueColor", 13.5, datetime(2023, 2, 10, tzinfo=UTC)),
    "VIIRS_SNPP": ("VIIRS_SNPP_CorrectedReflectance_TrueColor", 13.5, datetime(2015, 11, 24, tzinfo=UTC)),
    "MODIS_AQUA": ("MODIS_Aqua_CorrectedReflectance_TrueColor", 13.5, datetime(2002, 7, 4, tzinfo=UTC)),
    "MODIS_TERRA": ("MODIS_Terra_CorrectedReflectance_TrueColor", 10.5, datetime(2000, 2, 24, tzinfo=UTC)),
}
# Cloud-top temperature of the same passes
INFRARED = {
    "VIIRS_NOAA20": "VIIRS_NOAA20_Brightness_Temp_BandI5_Day",
    "VIIRS_NOAA21": "VIIRS_NOAA21_Brightness_Temp_BandI5_Day",
    "VIIRS_SNPP": "VIIRS_SNPP_Brightness_Temp_BandI5_Day",
    "MODIS_AQUA": "MODIS_Aqua_Brightness_Temp_Band31_Day",
    "MODIS_TERRA": "MODIS_Terra_Brightness_Temp_Band31_Day",
}
INFRARED_PIXELS = 206  # the detail of the training images
HALF_WIDTH = 5.5  # degrees, the middle of the range used for the training images
PIXELS = 448
MAX_GAP = timedelta(hours=6)  # a position is trusted for this long after a fix
# Seconds to connect and to read. NOAA has six addresses and one sometimes does not answer, so move on quickly.
DOWNLOAD_TIMEOUT = (5, 60)
PROCESSING_DELAY = timedelta(hours=3)  # NASA publishes an image about this long after the pass


@dataclass(frozen=True)
class Fix:
    time: datetime
    lat: float
    lon: float


@dataclass(frozen=True)
class SatellitePass:
    source: str
    day: datetime
    time: datetime
    lat: float
    lon: float


def wrap(lon: float) -> float:
    return (lon + 180) % 360 - 180


def position_at(fixes: list[Fix], when: datetime) -> tuple[float, float] | None:
    """Storm centre between two fixes, or at the last fix for a few hours after it."""
    for a, b in zip(fixes, fixes[1:]):
        if a.time <= when < b.time:
            if b.time - a.time > MAX_GAP:
                return None
            part = (when - a.time) / (b.time - a.time)
            return a.lat + part * (b.lat - a.lat), wrap(a.lon + part * wrap(b.lon - a.lon))
    if fixes and timedelta(0) <= when - fixes[-1].time <= MAX_GAP:
        return fixes[-1].lat, fixes[-1].lon
    return None


def passes_over(fixes: list[Fix], since: datetime, now: datetime) -> list[SatellitePass]:
    """Daytime passes over the storm from `since` on, newest first, that NASA should have published."""
    found = []
    if not fixes:
        return found
    fixes = sorted(fixes, key=lambda f: f.time)
    start = max(since, fixes[0].time)
    end = min(now - PROCESSING_DELAY, fixes[-1].time + MAX_GAP)
    for source, (_, local_hour, first_day) in SATELLITES.items():
        day = datetime(start.year, start.month, start.day, tzinfo=UTC) - timedelta(days=1)
        while day <= end + timedelta(days=1):
            # NASA files images by local day. The pass time depends on the longitude and the storm
            # moves, so start from the nearest fix and correct once.
            nearest = min(fixes, key=lambda f: abs(f.time - (day + timedelta(hours=local_hour - f.lon / 15))))
            when = day + timedelta(hours=local_hour - nearest.lon / 15)
            position = position_at(fixes, when)
            if position is not None and abs(wrap(position[1] - nearest.lon)) < 10 and position[1] * nearest.lon > 0:
                when = day + timedelta(hours=local_hour - position[1] / 15)
                position = position_at(fixes, when) or position
            if position is not None and day >= first_day and start <= when <= end:
                found.append(SatellitePass(source, day, when.replace(second=0, microsecond=0), *position))
            day += timedelta(days=1)
    return sorted(found, key=lambda p: p.time, reverse=True)


def is_usable(image: Image.Image) -> bool:
    """Few black gaps between satellite passes, and none over the storm's centre."""
    brightness = np.asarray(image).max(axis=2)
    h, w = brightness.shape
    centre = brightness[3 * h // 8 : 5 * h // 8, 3 * w // 8 : 5 * w // 8]
    return bool((brightness < 8).mean() < 0.15 and (centre < 8).mean() < 0.02)


def image_parts(p: SatellitePass) -> list[tuple[float, float, datetime]]:
    """West edge, east edge and day of each request. Two are needed for a storm near the date line."""
    west, east = p.lon - HALF_WIDTH, p.lon + HALF_WIDTH
    if west < -180:
        return [(west + 360, 180.0, p.day + timedelta(days=1)), (-180.0, east, p.day)]
    if east > 180:
        return [(west, 180.0, p.day), (-180.0, east - 360, p.day - timedelta(days=1))]
    return [(west, east, p.day)]


def download(session: requests.Session, p: SatellitePass, infrared: bool = False) -> Image.Image:
    pixels, mode = (INFRARED_PIXELS, "RGBA") if infrared else (PIXELS, "RGB")
    south = max(-90.0, min(90.0 - 2 * HALF_WIDTH, p.lat - HALF_WIDTH))
    canvas = Image.new(mode, (pixels, pixels))
    x = 0
    parts = image_parts(p)
    for i, (west, east, day) in enumerate(parts):
        width = pixels - x if i == len(parts) - 1 else round(pixels * (east - west) / (2 * HALF_WIDTH))
        if width < 1:
            continue
        response = session.get(GIBS_URL, timeout=DOWNLOAD_TIMEOUT, params={
            "SERVICE": "WMS", "REQUEST": "GetMap", "VERSION": "1.3.0", "STYLES": "",
            "LAYERS": INFRARED[p.source] if infrared else SATELLITES[p.source][0], "CRS": "EPSG:4326",
            "FORMAT": "image/png" if infrared else "image/jpeg", "TRANSPARENT": str(infrared).upper(), "TIME": f"{day:%Y-%m-%d}",
            "BBOX": f"{south:.3f},{west:.3f},{south + 2 * HALF_WIDTH:.3f},{east:.3f}",
            "WIDTH": width, "HEIGHT": pixels,
        })
        response.raise_for_status()
        canvas.paste(Image.open(io.BytesIO(response.content)).convert(mode), (x, 0))
        x += width
    return canvas


class LiveFeed:
    def __init__(self, api_url: str, token: str, max_age: timedelta):
        self.api_url = api_url.rstrip("/")
        self.token = token
        self.max_age = max_age
        self.session = requests.Session()
        # Passes with gaps that will not fill in any more, so they are not downloaded every cycle.
        self.unusable: set[tuple[int, str, datetime]] = set()
        self.ocean = OceanStore(api_url, token)
        # Storm positions that were looked up. Those over land never get a value, so do not ask again.
        self.ocean_done: set[tuple[int, datetime]] = set()

    def _get(self, path: str, **params: Any) -> dict[str, Any]:
        response = self.session.get(f"{self.api_url}{path}", params=params, timeout=30)
        response.raise_for_status()
        return response.json()

    def update_positions(self) -> None:
        response = self.session.get(ACTIVE_STORMS_URL, timeout=DOWNLOAD_TIMEOUT)
        response.raise_for_status()
        with tempfile.TemporaryDirectory() as folder:
            raw, clean = Path(folder) / "active.csv", Path(folder) / "clean.csv"
            raw.write_bytes(response.content)
            if clean_ibtracs_csv(raw, clean)["clean_rows"] == 0:
                logger.info("No active storms in IBTrACS")
                return
            totals = sync_to_backend(clean, None, self.api_url, self.token)
        logger.info("Positions updated: %d storms, %d new observations",
                    totals["storms_upserted"], totals["observations_inserted"])

    def recent_storms(self, now: datetime) -> list[dict[str, Any]]:
        storms, skip = [], 0
        while True:
            page = self._get("/storms", skip=skip, limit=100)
            storms += page["items"]
            skip += len(page["items"])
            if not page["items"] or skip >= page["total"]:
                break
        return [s for s in storms if s["end_time"] and datetime.fromisoformat(s["end_time"]) >= now - self.max_age]

    def update_forecast(self, storm: dict[str, Any]) -> bool:
        """Request a 24-hour forecast when the newest position has none yet."""
        items = self._get(f"/storms/{storm['id']}/observations", limit=2000)["items"]
        # Without a measured wind the forecast model would assume 35 kt, so wait for one.
        if len(items) < 2 or items[-1]["wind_speed_kts"] is None:
            return False
        newest = datetime.fromisoformat(items[-1]["timestamp_utc"])
        issued = [datetime.fromisoformat(p["issued_at_utc"])
                  for p in self._get(f"/storms/{storm['id']}/predictions/history")["items"]]
        if newest in issued:
            return False
        response = self.session.post(f"{self.api_url}/predictions", timeout=60,
                                     json={"storm_id": storm["id"], "forecast_horizon_hours": 24})
        response.raise_for_status()
        logger.info("%s: new forecast from the %s position", storm["name"], f"{newest:%Y-%m-%d %H:%MZ}")
        return True

    def update_sea_temperature(self, storms: list[dict[str, Any]]) -> int:
        """Store the sea temperature for positions that have none yet. Returns the number of storms updated."""
        cells: dict[datetime, set[tuple[float, float]]] = defaultdict(set)
        wanted: dict[int, dict[datetime, datetime]] = defaultdict(dict)  # position time -> day, by storm
        for storm in storms:
            features = self._get(f"/storms/{storm['id']}/environmental-features", historical_as_of_mode="true", size=500)
            known = {datetime.fromisoformat(f["storm_observation_time_utc"])
                     for f in features["items"] if f["sst_c"] is not None}
            for o in self._get(f"/storms/{storm['id']}/observations", limit=2000)["items"]:
                time = datetime.fromisoformat(o["timestamp_utc"])
                day = last_noon(int(time.timestamp()))
                if time not in known and (storm["id"], time) not in self.ocean_done:
                    cells[day] |= corners(o["latitude"], o["longitude"], GRIDS["sst"][0])
                    wanted[storm["id"]][time] = day

        found = {}
        for day in sorted(cells):
            try:
                values = read_sst(day, cells[day])
            except (requests.RequestException, OSError) as error:
                logger.warning("Sea temperature of %s: %s", f"{day:%Y-%m-%d}", type(error).__name__)
                continue
            if values is not None:  # NOAA publishes a day about two days later
                found[day] = values
        self.ocean.send("sst", found)

        updated = 0
        for storm in storms:
            times = {time: day for time, day in wanted[storm["id"]].items() if day in found}
            if any(found[day] for day in times.values()):
                self.ocean.match(storm["id"], ["sst"])
                logger.info("%s: sea temperature looked up for %d positions", storm["name"], len(times))
                updated += 1
            self.ocean_done |= {(storm["id"], time) for time in times}
        return updated

    def process_storm(self, storm: dict[str, Any], since: datetime, now: datetime) -> int:
        items = self._get(f"/storms/{storm['id']}/observations", limit=2000)["items"]
        fixes = [Fix(datetime.fromisoformat(o["timestamp_utc"]), o["latitude"], o["longitude"]) for o in items]
        stored = [
            (i["source"], datetime.fromisoformat(i["captured_at_utc"]),
             (i["latest_analysis"] or {}).get("status") == "COMPLETED")
            for i in self._get(f"/storms/{storm['id']}/satellite-images")["items"] if i["captured_at_utc"]
        ]
        sent = 0
        for p in reversed(passes_over(fixes, since, now)):  # oldest first, because later images use its wind
            # A newer position shifts the estimated pass time by minutes, but it is still the same image.
            same = [(t, done) for source, t, done in stored if source == p.source and abs(t - p.time) < MAX_GAP]
            key = (storm["id"], p.source, p.day)
            if any(done for _, done in same) or key in self.unusable:
                continue
            if same:
                p = replace(p, time=same[0][0])
            try:
                image = download(self.session, p)
                if not is_usable(image):
                    if now - p.time > timedelta(days=1):
                        self.unusable.add(key)
                    continue
                result = self._send(storm["id"], p, image, self._infrared(storm["name"], p))
            except (requests.RequestException, OSError) as error:
                logger.warning("%s %s %s: %s", storm["name"], p.source, p.time, type(error).__name__)
                continue
            logger.info("%s %s %s: %s %s", storm["name"], p.source, f"{p.time:%Y-%m-%d %H:%MZ}",
                        result["status"], result.get("predicted_t_number", ""))
            sent += 1
        return sent

    def _infrared(self, name: str, p: SatellitePass) -> Image.Image | None:
        """The infrared image of the pass. Without it the backend uses the model for colour images."""
        try:
            image = download(self.session, p, infrared=True)
        except (requests.RequestException, OSError) as error:
            logger.warning("%s %s %s: no infrared image: %s", name, p.source, p.time, type(error).__name__)
            return None
        seen = np.asarray(image)[..., 3] > 127
        middle = slice(3 * INFRARED_PIXELS // 8, 5 * INFRARED_PIXELS // 8)
        return image if seen.mean() > 0.85 and seen[middle, middle].mean() > 0.98 else None

    def _send(self, storm_id: int, p: SatellitePass, image: Image.Image, infrared: Image.Image | None) -> dict[str, Any]:
        buffer = io.BytesIO()
        image.save(buffer, "JPEG", quality=95)
        files = {"file": ("pass.jpg", buffer.getvalue(), "image/jpeg")}
        if infrared is not None:
            heat = io.BytesIO()
            infrared.save(heat, "PNG")
            files["infrared"] = ("infrared.png", heat.getvalue(), "image/png")
        response = self.session.post(
            f"{self.api_url}/internal/ingestion/satellite-images", timeout=120,
            headers={"X-Internal-Token": self.token},
            data={"storm_id": storm_id, "source": p.source, "captured_at_utc": f"{p.time:%Y-%m-%dT%H:%M:%SZ}"},
            files=files,
        )
        response.raise_for_status()
        return response.json()

    def cycle(self) -> int:
        now = datetime.now(UTC)
        try:
            self.update_positions()
        except (requests.RequestException, OSError, ValueError) as error:
            logger.warning("Positions not updated: %s", type(error).__name__)
        storms = self.recent_storms(now)
        for storm in storms:
            try:
                self.update_forecast(storm)
            except requests.RequestException as error:
                logger.warning("%s: no forecast: %s", storm["name"], type(error).__name__)
        try:
            self.update_sea_temperature(storms)
        except (requests.RequestException, OSError) as error:
            logger.warning("Sea temperature not updated: %s", error)
        sent = sum(self.process_storm(s, now - self.max_age, now) for s in storms)
        logger.info("Cycle done: %d recent storms, %d images analysed", len(storms), sent)
        return sent

    def replay(self, external_id: str) -> int:
        """Analyse the last days of one stored storm, for example to show the feed when no storm is active."""
        found = [s for s in self._get("/storms", search=external_id)["items"] if s["external_id"] == external_id]
        if not found or not found[0]["end_time"]:
            raise SystemExit(f"No storm with positions has the id {external_id}.")
        end = datetime.fromisoformat(found[0]["end_time"])
        # Stop at the last fix, so a replay never uses an image from after the storm's stored data.
        return self.process_storm(found[0], end - self.max_age, end + PROCESSING_DELAY)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--once", action="store_true", help="Run one cycle and stop.")
    parser.add_argument("--replay", metavar="EXTERNAL_ID", help="Analyse one stored storm and stop.")
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(message)s")

    token = os.getenv("VORTICAST_INTERNAL_IMPORT_TOKEN", "")
    if not token:
        raise SystemExit("Set VORTICAST_INTERNAL_IMPORT_TOKEN to run the live feed.")
    interval = max(10, int(os.getenv("LIVE_FEED_INTERVAL_MINUTES", "30")))
    feed = LiveFeed(
        os.getenv("VORTICAST_API_URL", "http://localhost:8000/api/v1"), token,
        timedelta(days=int(os.getenv("LIVE_FEED_MAX_AGE_DAYS", "5"))),
    )
    if args.replay:
        feed.replay(args.replay)
        return
    while True:
        try:
            feed.cycle()
        except Exception:  # noqa: BLE001 - one bad cycle must not stop the feed
            logger.exception("Cycle failed")
            if args.once:
                raise SystemExit(1) from None
        if args.once:
            return
        time.sleep(interval * 60)


if __name__ == "__main__":
    main()
