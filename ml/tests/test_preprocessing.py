"""Unit tests for IBTrACS preprocessing and cleaning."""

import csv
from pathlib import Path

from src.preprocessing.ibtracs_cleaner import clean_ibtracs_csv


def test_clean_ibtracs_handles_invalid_duplicates_missing_and_sorting(tmp_path: Path):
    raw_csv = tmp_path / "raw.csv"
    clean_csv = tmp_path / "clean.csv"

    raw_csv.write_text(
        "SID,NAME,BASIN,ISO_TIME,LAT,LON,WMO_WIND,WMO_PRES\n"
        " , , , ,degrees_north,degrees_east,kts,mb\n"
        "S1,ALPHA,NA,2023-10-01T12:00:00Z,15.5,-80.2,65,990\n"
        "S1,ALPHA,NA,2023-10-01T06:00:00Z,15.0,-80.0,,\n"
        "S1,ALPHA,NA,2023-10-01T06:00:00Z,15.0,-80.0,55,995\n"
        "S1,ALPHA,NA,INVALID_DATE,15.0,-80.0,55,995\n"
        "S2,BETA,EP,2023-09-01T00:00:00Z,120.0,-90.0,40,1000\n"
        "S2,BETA,EP,2023-09-01T06:00:00Z,12.0,-90.0,40,1000\n",
        encoding="utf-8",
    )

    summary = clean_ibtracs_csv(raw_csv, clean_csv)
    assert summary["raw_rows"] == 7
    assert summary["clean_rows"] == 3
    assert summary["invalid_rows"] == 3
    assert summary["duplicate_rows"] == 1
    assert summary["unique_storms"] == 2

    with clean_csv.open("r", encoding="utf-8") as f:
        rows = list(csv.DictReader(f))

    assert [r["SID"] for r in rows] == ["S2", "S1", "S1"]
    assert rows[1]["ISO_TIME"] == "2023-10-01T06:00:00Z"
    assert rows[1]["WMO_WIND"] == ""  # missing wind preserved as empty, never 0
    assert rows[2]["ISO_TIME"] == "2023-10-01T12:00:00Z"

