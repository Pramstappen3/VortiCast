"""Pydantic request schemas for environmental feature extraction."""

from datetime import datetime
from pydantic import BaseModel, Field


class MappedLinkInput(BaseModel):
    link_id: int | None = None
    dataset_id: int | None = None
    dataset_key: str | None = None
    dataset_type: str
    source_name: str | None = None
    source_version: str | None = None
    matched_value: float | None = None
    units: str | None = None
    spatial_method: str = "NONE"
    temporal_method: str = "NONE"
    match_quality: str = "UNAVAILABLE"
    spatial_distance_km: float | None = None
    temporal_offset_hours: float | None = None
    env_valid_time_utc: datetime | None = None
    is_synthetic: bool = False


class ObservationEnvironmentalInput(BaseModel):
    storm_observation_id: int
    storm_observation_time_utc: datetime
    links: list[MappedLinkInput] = Field(default_factory=list)


class EnvironmentalFeatureRequest(BaseModel):
    feature_version: str = "1.0.0"
    historical_as_of_mode: bool = True
    allow_synthetic: bool = False
    observations: list[ObservationEnvironmentalInput] = Field(default_factory=list)
