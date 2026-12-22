"""Pydantic request schemas for ML inference."""

from datetime import datetime
from typing import Literal

from pydantic import BaseModel, Field


class ObservationInput(BaseModel):
    """Single chronological storm observation."""

    timestamp_utc: datetime = Field(..., description="Observation timestamp in UTC (ISO-8601)")
    latitude: float = Field(..., ge=-90.0, le=90.0, description="Latitude in decimal degrees")
    longitude: float = Field(..., ge=-180.0, le=180.0, description="Longitude in decimal degrees")
    wind_speed_kts: float | None = Field(default=None, ge=0.0, description="Maximum sustained wind speed in knots")
    central_pressure_mb: float | None = Field(default=None, gt=0.0, description="Minimum central pressure in mb/hPa")


class PredictionRequest(BaseModel):
    """Request payload for cyclone track and intensity inference."""

    observations: list[ObservationInput] = Field(
        ...,
        min_length=2,
        description="Chronological storm observations (minimum 2 required for motion dynamics)",
    )
    # The deployed models were trained only on 24-hour targets and ignore any other horizon.
    forecast_horizon_hours: Literal[24] = Field(
        default=24,
        description="Forecast lead time in hours (only 24 is supported)",
    )

