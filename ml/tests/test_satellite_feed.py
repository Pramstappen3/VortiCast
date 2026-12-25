"""Tests for the live satellite feed. Nothing here uses the network."""

from datetime import UTC, datetime, timedelta

import numpy as np
import pytest
import requests
from PIL import Image

from src.live import satellite_feed as feed
from src.live.satellite_feed import Fix, LiveFeed, SatellitePass, image_parts, passes_over, position_at


def at(day: int, hour: int = 0, minute: int = 0) -> datetime:
    return datetime(2026, 12, day, hour, minute, tzinfo=UTC)


def test_position_between_and_after_fixes():
    fixes = [Fix(at(1), 10, 179), Fix(at(1, 6), 12, -179)]
    assert position_at(fixes, at(1, 3)) == pytest.approx((11, -180))
    assert position_at(fixes, at(1, 12)) == (12, -179)
    assert position_at(fixes, at(1, 13)) is None
    assert position_at([Fix(at(1), 10, 0), Fix(at(2), 10, 0)], at(1, 5)) is None


def test_passes_use_local_time_and_wait_for_publication():
    # At 45W, 13:30 local solar time is 16:30 UTC.
    fixes = [Fix(at(10) + timedelta(hours=6 * i), 15, -45) for i in range(12)]
    found = [p for p in passes_over(fixes, at(11), at(12, 18)) if p.source == "VIIRS_NOAA20"]
    assert [p.time for p in found] == [at(11, 16, 30)]  # the pass on the 12th is not published yet
    found = [p for p in passes_over(fixes, at(11), at(12, 20)) if p.source == "VIIRS_NOAA20"]
    assert [p.time for p in found] == [at(12, 16, 30), at(11, 16, 30)]


def test_pass_day_is_the_local_day():
    # At 165W the pass is at 00:30 UTC on the next day, but NASA files it under the local day.
    fixes = [Fix(at(10) + timedelta(hours=6 * i), -10, -165) for i in range(8)]
    p = passes_over(fixes, at(11), at(12))[0]
    assert (p.time, p.day) == (at(11, 0, 30), at(10))


def test_date_line_image_is_split_with_the_right_days():
    p = SatellitePass("VIIRS_NOAA20", at(10), at(10, 1), 10, 178)
    assert image_parts(p) == [(172.5, 180.0, at(10)), (-180.0, -176.5, at(9))]
    p = SatellitePass("VIIRS_NOAA20", at(10), at(11, 1), 10, -178)
    assert image_parts(p) == [(176.5, 180.0, at(11)), (-180.0, -172.5, at(10))]


class FakeFeed(LiveFeed):
    """Records what would be sent, and answers the two reads that `process_storm` makes."""

    def __init__(self, fixes, images=()):
        super().__init__("http://backend", "token", timedelta(days=5))
        self.fixes, self.images, self.sent = fixes, list(images), []

    def _get(self, path, **params):
        if path.endswith("observations"):
            return {"items": [{"timestamp_utc": f.time.isoformat(), "latitude": f.lat, "longitude": f.lon}
                              for f in self.fixes]}
        return {"items": self.images}

    def _send(self, storm_id, p, image, infrared):
        self.sent.append((p.source, p.time))
        self.infrared = infrared
        return {"status": "COMPLETED"}


FIXES = [Fix(at(10) + timedelta(hours=6 * i), 15, -45) for i in range(4)]
STORM = {"id": 1, "name": "TEST"}


def test_only_new_or_failed_images_are_sent(monkeypatch):
    monkeypatch.setattr(feed, "download", lambda *_, **__: Image.fromarray(np.full((80, 80, 3), 120, np.uint8)).convert("RGBA"))
    images = [
        {"source": "VIIRS_NOAA20", "captured_at_utc": "2026-12-10T16:21:00Z", "latest_analysis": {"status": "COMPLETED"}},
        {"source": "VIIRS_NOAA21", "captured_at_utc": "2026-12-10T16:21:00Z", "latest_analysis": {"status": "FAILED"}},
        {"source": "UPLOAD", "captured_at_utc": None, "latest_analysis": None},
    ]
    live = FakeFeed(FIXES, images)
    live.process_storm(STORM, at(9), at(12))
    # The times differ by minutes from the estimate, and a retry keeps the stored one.
    assert sorted(live.sent) == [
        ("MODIS_AQUA", at(10, 16, 30)), ("MODIS_TERRA", at(10, 13, 30)), ("VIIRS_NOAA21", at(10, 16, 21)), ("VIIRS_SNPP", at(10, 16, 30)),
    ]
    assert live.sent[0][0] == "MODIS_TERRA"  # oldest first


def test_an_image_is_sent_without_infrared_when_that_is_missing(monkeypatch):
    def only_colour(_, p, infrared=False):
        if infrared:
            raise requests.ConnectionError
        return Image.fromarray(np.full((80, 80, 3), 120, np.uint8))

    monkeypatch.setattr(feed, "download", only_colour)
    live = FakeFeed(FIXES)
    live.process_storm(STORM, at(9), at(12))
    assert live.sent and live.infrared is None

    monkeypatch.setattr(feed, "download", lambda *_, **__: Image.new("RGBA", (206, 206)))  # empty
    assert live._infrared("TEST", feed.SatellitePass("MODIS_AQUA", at(10), at(10), 15, -45)) is None


def test_images_with_gaps_are_never_sent_and_old_ones_not_retried(monkeypatch):
    calls = []

    def black(_, p):
        calls.append(p)
        return Image.new("RGB", (80, 80))

    monkeypatch.setattr(feed, "download", black)
    live = FakeFeed(FIXES)
    live.process_storm(STORM, at(9), at(10, 20))  # today's image may still fill in
    live.process_storm(STORM, at(9), at(12))
    live.process_storm(STORM, at(9), at(12))
    assert live.sent == [] and len(calls) == 10


@pytest.mark.parametrize(
    ("winds", "issued", "expected"),
    [
        ([30, 35], [], True),
        ([30, 35], ["2026-12-10T00:00:00Z"], True),  # only an older position has a forecast
        ([30, 35], ["2026-12-10T06:00:00Z"], False),
        ([30, None], [], False),  # no measured wind yet
        ([35], [], False),
    ],
)
def test_forecast_is_requested_once_per_new_position(winds, issued, expected):
    live = LiveFeed("http://backend", "token", timedelta(days=5))
    observations = [{"timestamp_utc": f"2026-12-10T{6 * i:02}:00:00Z", "wind_speed_kts": w} for i, w in enumerate(winds)]
    live._get = lambda path, **_: {
        "items": observations if path.endswith("observations") else [{"issued_at_utc": t} for t in issued]
    }
    posted = []

    class Session:
        def post(self, url, **kwargs):
            posted.append((url, kwargs["json"]))
            return type("Response", (), {"raise_for_status": lambda self: None})()

    live.session = Session()
    assert live.update_forecast(STORM) is expected
    assert posted == ([("http://backend/predictions", {"storm_id": 1, "forecast_horizon_hours": 24})] if expected else [])


class FakeOcean:
    def __init__(self):
        self.sent, self.matched = [], []

    def send(self, kind, days):
        if days:
            self.sent.append((kind, days))
        return 0

    def match(self, storm, kinds):
        self.matched.append((storm, kinds))


def test_sea_temperature_is_added_once_and_only_when_published(monkeypatch):
    live = FakeFeed([Fix(at(10, 6), 15, -45), Fix(at(10, 13), 15, -45), Fix(at(12, 13), 15, -45)])
    live.ocean = FakeOcean()
    plain = live._get
    live._get = lambda path, **kw: (
        {"items": [{"storm_observation_time_utc": "2026-12-10T06:00:00Z", "sst_c": 28.0}]}
        if path.endswith("environmental-features") else plain(path, **kw)
    )
    published, asked = {at(10, 12)}, []

    def read(day, cells):
        asked.append(day)
        return [[*c, 28.5] for c in cells] if day in published else None

    monkeypatch.setattr(feed, "read_sst", read)
    assert live.update_sea_temperature([STORM]) == 1
    assert asked == [at(10, 12), at(12, 12)]  # the first position already has a value
    assert [list(days) for _, days in live.ocean.sent] == [[at(10, 12)]]
    assert live.update_sea_temperature([STORM]) == 0
    published.add(at(12, 12))
    assert live.update_sea_temperature([STORM]) == 1
    assert asked == [at(10, 12), at(12, 12), at(12, 12), at(12, 12)]
    assert live.ocean.matched == [(1, ["sst"])] * 2


def test_positions_over_land_are_looked_up_once(monkeypatch):
    live, asked = FakeFeed(FIXES[:1]), []
    live.ocean = FakeOcean()
    plain = live._get
    live._get = lambda path, **kw: {"items": []} if path.endswith("environmental-features") else plain(path, **kw)
    monkeypatch.setattr(feed, "read_sst", lambda day, cells: asked.append(day) or [])
    assert live.update_sea_temperature([STORM]) == live.update_sea_temperature([STORM]) == 0
    assert len(asked) == 1 and live.ocean.matched == []
    live.fixes = FIXES[:2]  # a later position on the same day is still looked up
    live.update_sea_temperature([STORM])
    assert len(asked) == 2
