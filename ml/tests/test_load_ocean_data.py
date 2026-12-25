from datetime import datetime, timezone

from src.preprocessing.load_ocean_data import OceanStore, cells_by_day, corners, last_noon


def seconds(text: str) -> int:
    return int(datetime.fromisoformat(text).replace(tzinfo=timezone.utc).timestamp())


def test_a_value_never_comes_from_after_the_position():
    assert last_noon(seconds("2026-12-20T12:00")).isoformat() == "2026-12-20T12:00:00+00:00"
    assert last_noon(seconds("2026-12-20T11:59")).isoformat() == "2026-12-19T12:00:00+00:00"
    assert last_noon(seconds("2026-12-20T18:00")).isoformat() == "2026-12-20T12:00:00+00:00"


def test_corners_surround_the_position():
    assert corners(-10.8, -162.1, 0.125) == {
        (-10.875, -162.125), (-10.875, -161.875), (-10.625, -162.125), (-10.625, -161.875)
    }
    assert corners(10.1, 80.1, 0.0) == {(10.0, 80.0), (10.0, 80.25), (10.25, 80.0), (10.25, 80.25)}


def test_corners_cross_the_date_line():
    assert {lon for _, lon in corners(-15.0, 179.95, 0.125)} == {179.875, -179.875}


def test_positions_are_grouped_by_day(tmp_path):
    points = tmp_path / "points.csv"
    points.write_text(
        f"1,A,{seconds('2026-12-20T13:00')},10.0,80.0\n2,B,{seconds('2026-12-20T18:00')},10.0,90.0\n"
        f"2,B,{seconds('2026-12-21T06:00')},10.0,91.0\n"
    )
    days = cells_by_day(points, 0.125)
    assert [d.day for d in days] == [20]
    assert len(next(iter(days.values()))) == 12


def test_new_days_do_not_shorten_the_stored_period():
    store = OceanStore("http://backend", "token")
    store._stored_period = lambda key: ["2023-01-05T12:00:00Z", "2026-12-20T12:00:00Z"]
    posted = []
    store._post = lambda path, body: posted.append(body) or {"records_rejected": 0}
    store.send("sst", {datetime(2026, 12, 21): [[10.0, 80.0, 28.0]], datetime(2026, 12, 18): [[10.0, 80.0, 28.0]]})
    assert (posted[0]["coverage_start_utc"], posted[0]["coverage_end_utc"]) == ("2023-01-05T12:00:00Z", "2026-12-21T12:00:00Z")
    assert store.send("sst", {}) == 0 and len(posted) == 1
