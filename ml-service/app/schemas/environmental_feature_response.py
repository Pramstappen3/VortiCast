"""Pydantic response schemas for environmental feature extraction."""

from typing import Any
from pydantic import BaseModel


class ExtractedObservationFeature(BaseModel):
    storm_observation_id: int
    feature_version: str
    historical_as_of_mode: bool
    is_synthetic: bool

    sst_c: float | None = None
    sst_available: bool
    sst_quality: str
    sst_spatial_method: str
    sst_temporal_method: str
    sst_distance_km: float | None = None
    sst_time_offset_hours: float | None = None
    sst_env_valid_time_utc: str | None = None
    sst_link_id: int | None = None
    sst_dataset_id: int | None = None
    sst_source_name: str | None = None
    sst_source_version: str | None = None

    tchp_kj_cm2: float | None = None
    tchp_available: bool
    tchp_quality: str
    tchp_spatial_method: str
    tchp_temporal_method: str
    tchp_distance_km: float | None = None
    tchp_time_offset_hours: float | None = None
    tchp_env_valid_time_utc: str | None = None
    tchp_link_id: int | None = None
    tchp_dataset_id: int | None = None
    tchp_source_name: str | None = None
    tchp_source_version: str | None = None

    feature_completeness: str
    provenance: dict[str, Any]


class EnvironmentalFeatureResponse(BaseModel):
    feature_version: str
    historical_as_of_mode: bool
    allow_synthetic: bool
    observations_evaluated: int
    complete_count: int
    partial_count: int
    unavailable_count: int
    future_observations_rejected: int
    invalid_observations_rejected: int
    features: list[ExtractedObservationFeature]
