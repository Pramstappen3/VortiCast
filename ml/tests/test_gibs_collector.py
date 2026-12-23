"""Tests for collecting labelled NASA images. Nothing here uses the network."""

import csv
from datetime import datetime

import numpy as np
import pytest
from PIL import Image

from src.preprocessing.gibs_collector import Pass, choose, is_usable, satellite_passes, write_manifest

FIELDS = ["SID", "ISO_TIME", "NATURE", "LAT", "LON", "TRACK_TYPE", "USA_WIND"]


def _tracks(path, rows):
    with path.open("w", newline="") as f:
        writer = csv.writer(f)
        writer.writerows([FIELDS, [""] * len(FIELDS), *rows])
    return path


def test_position_and_wind_match_the_pass_time(tmp_path):
    # At 45W, 10:30 local solar time is 13:30 UTC, a quarter of the way from 12:00 to 18:00.
    path = _tracks(tmp_path / "t.csv", [
        ["A", "2010-08-01 12:00:00", "TS", 10, -45, "main", 60],
        ["A", "2010-08-01 15:00:00", "TS", 99, -45, "main", 200],
        ["A", "2010-08-01 18:00:00", "TS", 14, -45, "main", 80],
    ])
    terra = next(p for p in satellite_passes(path) if "Terra" in p.layer)
    assert (terra.time, terra.day) == (datetime(2010, 8, 1, 13, 30), datetime(2010, 8, 1))
    assert (terra.lat, terra.wind) == pytest.approx((11, 65))
    assert terra.label == 4  # 65 kt is 120.4 km/h, just inside T5


def test_date_line_and_skipped_rows(tmp_path):
    path = _tracks(tmp_path / "t.csv", [
        ["A", "2010-08-01 18:00:00", "TS", 10, 179, "main", 60],
        ["A", "2010-08-02 00:00:00", "TS", 10, -179, "main", 60],
        ["B", "2010-08-01 18:00:00", "ET", 10, 179, "main", 60],
        ["B", "2010-08-02 00:00:00", "ET", 10, -179, "main", 60],
        ["C", "2010-08-01 12:00:00", "TS", 10, 179, "main", 60],
        ["C", "2010-08-02 00:00:00", "TS", 10, 179, "main", 60],
    ])
    passes = satellite_passes(path)
    assert {p.storm for p in passes} == {"A"}
    assert all(abs(p.lon) >= 179 for p in passes)
    # The satellite's day is the local one, a day ahead of UTC west of the date line.
    assert all(p.time.day in (1, 2) for p in passes)


def test_choose_limits_near_copies():
    passes = [Pass(f"S{s}", layer, datetime(2010, 1, d), datetime(2010, 1, d), 0, 0, 50, 3)
              for s in range(4) for d in range(1, 7) for layer in ("X_a", "X_b")]
    kept = choose(passes, per_class=10, per_storm=3, seed=1)[3]
    assert len(kept) == 12 and len({(p.storm, p.day) for p in kept}) == 12


def test_gaps_are_rejected():
    clear = np.full((80, 80, 3), 120, np.uint8)
    centre, edge = clear.copy(), clear.copy()
    centre[36:44, 36:44] = 0
    edge[:, :8] = 0
    assert is_usable(Image.fromarray(clear)) and is_usable(Image.fromarray(edge))
    assert not is_usable(Image.fromarray(centre))


def test_manifest_only_adds_training_rows(tmp_path):
    photos = tmp_path / "photos.csv"
    photos.write_text("original_path,processed_path,original_class,storm_name,storm_year,dataset_split,processing_status\n"
                      "a,a,T4,x,2000,train,PROCESSED\nb,b,T5,y,2001,test,PROCESSED\n")
    new = Pass("S", "X_a", datetime(2010, 1, 1), datetime(2010, 1, 1), 0, 0, 150, 7)
    write_manifest(photos, [new], tmp_path, tmp_path / "m.csv", photo_copies=2)
    with (tmp_path / "m.csv").open() as f:
        rows = [(r["original_class"], r["dataset_split"]) for r in csv.DictReader(f)]
    assert sorted(rows) == [("T4", "train"), ("T4", "train"), ("T5", "test"), ("T8", "train")]
