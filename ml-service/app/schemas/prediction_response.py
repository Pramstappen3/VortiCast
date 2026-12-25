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


class FactorContribution(BaseModel):
    """How much one factor contributed to each predicted value."""

    wind_kts: float
    latitude_deg: float
    longitude_deg: float


class ForecastRanges(BaseModel):
    """About 7 of 10 real outcomes lie within these distances of the forecast, measured on held-out storms."""

    track_km: float
    wind_kts: float
    weather_model_used: bool


class IntensityLabel(BaseModel):
    """Whether the wind rises or falls by 10 kt or more in 24 hours. `sure` is false when the chance is too low."""

    name: str = Field(..., description="Weaken | Hold | Strengthen: the most likely one")
    sure: bool
    chances: dict[str, float]
    reasons: list[str] = Field(..., description="Why the model is not sure, in plain words")
    hurricane_models_used: int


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
    factor_contributions: dict[str, FactorContribution] = Field(
        ..., description="Exact contribution of each factor to the linear model output"
    )
    imputed_inputs: list[str] = Field(
        default_factory=list,
        description="Factors computed from default values because an observation was missing",
    )
    forecast_ranges: ForecastRanges | None = Field(default=None, description="70% error ranges (v3 models only)")
    intensity_label: IntensityLabel | None = Field(default=None, description="Version 3.2.0 and later")
