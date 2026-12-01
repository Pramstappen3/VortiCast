"""Pydantic response schemas for ML inference and health."""

from pydantic import BaseModel, Field


class HealthResponse(BaseModel):
    """ML service health and model availability status."""

    status: str = Field(..., description="Overall service status (ok | degraded)")
    service: str
    version: str
    configured_model_version: str
    track_model_available: bool
    intensity_model_available: bool
    track_model_version: str | None = None
    intensity_model_version: str | None = None


class PredictionResponse(BaseModel):
    """Response payload returned by ML inference."""

    predicted_latitude: float = Field(..., description="Predicted latitude in decimal degrees")
    predicted_longitude: float = Field(..., description="Predicted longitude in decimal degrees")
    predicted_wind_speed_kts: float = Field(..., description="Predicted wind speed in knots")
    wind_speed_unit: str = Field(default="knots")
    forecast_horizon_hours: int
    track_model_name: str
    track_model_version: str
    intensity_model_name: str
    intensity_model_version: str
    features_snapshot: dict[str, float] = Field(..., description="Extracted feature dictionary used for inference")

