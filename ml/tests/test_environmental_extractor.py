"""Tests for environmental_extractor.py using synthetic NetCDF4 fixtures."""

from pathlib import Path

import numpy as np
import pytest
from netCDF4 import Dataset

from src.preprocessing.environmental_extractor import extract_from_netcdf


def _create_synthetic_sst_nc(path: Path) -> Path:
    with Dataset(str(path), "w") as ds:
        ds.createDimension("time", 2)
        ds.createDimension("lat", 2)
        ds.createDimension("lon", 2)

        t = ds.createVariable("time", "f8", ("time",))
        t.units = "hours since 2023-02-06 00:00:00"
        t[:] = [0.0, 24.0]

        lat = ds.createVariable("lat", "f8", ("lat",))
        lat[:] = [-15.0, -14.0]

        lon = ds.createVariable("lon", "f8", ("lon",))
        lon[:] = [110.0, 111.0]

        sst = ds.createVariable("sst", "f4", ("time", "lat", "lon"), fill_value=-999.0)
        sst.units = "degC"
        # Include valid SST, masked fill_value (-999), NaN, and out-of-bounds (99.0)
        sst[0, :, :] = [[28.5, -999.0], [np.nan, 99.0]]
        sst[1, :, :] = [[29.1, 27.4], [26.8, 28.0]]
    return path


def _create_synthetic_4d_tchp_nc(path: Path) -> Path:
    with Dataset(str(path), "w") as ds:
        ds.createDimension("time", 1)
        ds.createDimension("depth", 2)
        ds.createDimension("lat", 2)
        ds.createDimension("lon", 2)

        t = ds.createVariable("time", "f8", ("time",))
        t.units = "hours since 2023-02-06 00:00:00"
        t[:] = [0.0]

        d = ds.createVariable("depth", "f8", ("depth",))
        d.units = "m"
        d[:] = [0.0, 50.0]

        lat = ds.createVariable("lat", "f8", ("lat",))
        lat[:] = [10.0, 11.0]

        lon = ds.createVariable("lon", "f8", ("lon",))
        lon[:] = [85.0, 86.0]

        tchp = ds.createVariable("tchp", "f4", ("time", "depth", "lat", "lon"), fill_value=-999.0)
        tchp.units = "kJ/cm2"
        tchp[0, 0, :, :] = [[72.0, 75.0], [80.0, 82.0]]
        tchp[0, 1, :, :] = [[40.0, 42.0], [45.0, 46.0]]
    return path


def test_extract_synthetic_sst_filters_invalid_and_duplicates(tmp_path: Path) -> None:
    nc_path = _create_synthetic_sst_nc(tmp_path / "synthetic_sst.nc")
    points = [
        {"storm_external_id": "2023036S12117", "valid_time_utc": "2023-02-06T00:00:00Z", "latitude": -15.0, "longitude": 110.0},
        # Duplicate point should be deduplicated
        {"storm_external_id": "2023036S12117", "valid_time_utc": "2023-02-06T00:00:00Z", "latitude": -15.0, "longitude": 110.0},
        # Masked fill value (-999.0) -> skipped
        {"valid_time_utc": "2023-02-06T00:00:00Z", "latitude": -15.0, "longitude": 111.0},
        # NaN -> skipped
        {"valid_time_utc": "2023-02-06T00:00:00Z", "latitude": -14.0, "longitude": 110.0},
        # Out-of-bounds (99.0) -> skipped
        {"valid_time_utc": "2023-02-06T00:00:00Z", "latitude": -14.0, "longitude": 111.0},
        # Invalid coordinates -> skipped
        {"valid_time_utc": "2023-02-06T00:00:00Z", "latitude": 120.0, "longitude": 110.0},
        # Invalid timestamp -> skipped
        {"valid_time_utc": "not-a-timestamp", "latitude": -15.0, "longitude": 110.0},
    ]

    result = extract_from_netcdf(
        nc_path=nc_path,
        dataset_key="synthetic-sst-test",
        dataset_type="SST",
        data_category="OBSERVATIONAL",
        source_name="SYNTHETIC_SST",
        variable_name="sst",
        units="degC",
        points=points,
        is_synthetic=True,
    )

    assert result["is_synthetic"] is True
    assert len(result["observations"]) == 1
    assert result["observations"][0]["value"] == pytest.approx(28.5, abs=1e-4)
    assert result["observations"][0]["quality_flag"] == "SYNTHETIC_VALID"


def test_unsupported_units_and_malformed_dataset_raise(tmp_path: Path) -> None:
    nc_path = _create_synthetic_sst_nc(tmp_path / "synthetic_sst.nc")

    with pytest.raises(ValueError, match="Unsupported units"):
        extract_from_netcdf(
            nc_path=nc_path,
            dataset_key="bad-units",
            dataset_type="SST",
            data_category="OBSERVATIONAL",
            source_name="SYNTHETIC",
            variable_name="sst",
            units="degF",
            points=[],
            is_synthetic=True,
        )

    malformed = tmp_path / "malformed.nc"
    with Dataset(str(malformed), "w") as ds:
        ds.createDimension("x", 2)
        v = ds.createVariable("foo", "f4", ("x",))
        v[:] = [1.0, 2.0]

    with pytest.raises(ValueError, match="missing required variables"):
        extract_from_netcdf(
            nc_path=malformed,
            dataset_key="malformed",
            dataset_type="TCHP",
            data_category="OBSERVATIONAL",
            source_name="SYNTHETIC",
            variable_name="tchp",
            units="kJ/cm2",
            points=[],
            is_synthetic=True,
        )


def test_4d_tchp_requires_explicit_depth_and_extracts_selected_level(tmp_path: Path) -> None:
    nc_path = _create_synthetic_4d_tchp_nc(tmp_path / "synthetic_tchp_4d.nc")
    pts = [{"valid_time_utc": "2023-02-06T00:00:00Z", "latitude": 10.0, "longitude": 85.0}]

    with pytest.raises(ValueError, match="Ambiguous 4D variable"):
        extract_from_netcdf(
            nc_path=nc_path,
            dataset_key="synth-tchp-4d",
            dataset_type="TCHP",
            data_category="REANALYSIS",
            source_name="SYNTHETIC_TCHP",
            variable_name="tchp",
            units="kJ/cm2",
            points=pts,
            is_synthetic=True,
        )

    res = extract_from_netcdf(
        nc_path=nc_path,
        dataset_key="synth-tchp-4d",
        dataset_type="TCHP",
        data_category="REANALYSIS",
        source_name="SYNTHETIC_TCHP",
        variable_name="tchp",
        units="kJ/cm2",
        points=pts,
        depth_value=50.0,
        is_synthetic=True,
    )
    assert res["is_synthetic"] is True
    assert len(res["observations"]) == 1
    assert res["observations"][0]["value"] == pytest.approx(40.0, abs=1e-4)


def test_packed_int16_singleton_zlev_and_0_360_lon_with_provenance(tmp_path: Path) -> None:
    """Verify synthetic OISST-like packed int16, singleton zlev, 0..360 lon, and metadata provenance."""
    nc_path = tmp_path / "synthetic_oisst_packed.nc"
    with Dataset(str(nc_path), "w") as ds:
        ds.createDimension("time", 2)
        ds.createDimension("zlev", 1)
        ds.createDimension("lat", 2)
        ds.createDimension("lon", 2)

        t = ds.createVariable("time", "f8", ("time",))
        t.units = "days since 1978-01-01 00:00:00"
        t[:] = [16472.0, 16473.0]

        z = ds.createVariable("zlev", "f4", ("zlev",))
        z.units = "meters"
        z[:] = [0.0]

        # Descending latitudes & 0..360 longitudes
        lat = ds.createVariable("lat", "f4", ("lat",))
        lat[:] = [20.125, -14.875]

        lon = ds.createVariable("lon", "f4", ("lon",))
        lon[:] = [110.125, 359.875]

        sst = ds.createVariable("sst", "i2", ("time", "zlev", "lat", "lon"), fill_value=-32768)
        sst.units = "Celsius"
        sst.scale_factor = 0.01
        sst.add_offset = 0.0
        sst.missing_value = -9999
        # Write raw packed int16 values directly on disk (2850 -> 28.50 degC; 2610 -> 26.10 degC)
        sst.set_auto_maskandscale(False)
        sst[0, 0, :, :] = [[2850, -32768], [-9999, 2610]]
        sst[1, 0, :, :] = [[2860, 2700], [2620, 2630]]

    pts = [
        {"valid_time_utc": "2023-02-06T00:00:00Z", "latitude": 20.1, "longitude": 110.1},
        # Negative longitude matching 359.875 in 0..360 grid -> normalized to -0.125
        {"valid_time_utc": "2023-02-06T00:00:00Z", "latitude": -14.9, "longitude": -0.1},
        # Masked _FillValue (-32768) -> skipped
        {"valid_time_utc": "2023-02-06T00:00:00Z", "latitude": 20.1, "longitude": -0.1},
        # Masked missing_value (-9999) -> skipped
        {"valid_time_utc": "2023-02-06T00:00:00Z", "latitude": -14.9, "longitude": 110.1},
    ]

    res = extract_from_netcdf(
        nc_path=nc_path,
        dataset_key="synthetic-oisst-packed-v2.1",
        dataset_type="SST",
        data_category="OBSERVATIONAL",
        source_name="SYNTHETIC_OISST",
        source_version="v2.1-synthetic",
        variable_name="sst",
        units="degC",
        spatial_resolution="0.25 deg",
        temporal_resolution="daily",
        geographic_coverage="Global",
        points=pts,
        is_synthetic=True,
    )

    assert res["is_synthetic"] is True
    assert res["source_version"] == "v2.1-synthetic"
    assert res["spatial_resolution"] == "0.25 deg"
    assert res["temporal_resolution"] == "daily"
    assert res["geographic_coverage"] == "Global"
    assert res["coverage_start_utc"] is not None
    assert res["coverage_end_utc"] is not None
    assert res["metadata"]["source_file_name"] == "synthetic_oisst_packed.nc"
    assert res["metadata"]["source_product_id"] == "synthetic-oisst-packed-v2.1"

    assert len(res["observations"]) == 2
    assert res["observations"][0]["value"] == pytest.approx(28.5, abs=1e-4)
    assert res["observations"][1]["value"] == pytest.approx(26.1, abs=1e-4)
    assert res["observations"][1]["longitude"] == pytest.approx(-0.125, abs=1e-4)
