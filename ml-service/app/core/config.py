"""Configuration settings for the standalone VortiCast ML Service."""

from pathlib import Path

from pydantic import field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

SUPPORTED_MODEL_VERSIONS = frozenset({"1.0.0", "2.0.0", "3.1.0", "3.2.0"})

MODEL_FILENAMES_BY_VERSION: dict[str, tuple[str, str]] = {
    "1.0.0": ("baseline_track_model.joblib", "baseline_intensity_model.joblib"),
    "2.0.0": ("baseline_track_model_v2.joblib", "baseline_intensity_model_v2.joblib"),
    "3.1.0": ("forecast_v3_1.joblib", "forecast_v3_1.joblib"),  # one file holds the track and the wind models
    "3.2.0": ("forecast_v3_2.joblib", "forecast_v3_2.joblib"),  # 3.1.0 plus a model for the strengthen/hold/weaken label
}

MODEL_CHECKSUMS_BY_VERSION: dict[str, tuple[str, str]] = {
    "1.0.0": (
        "b6a6103820cb386c8d709b7d61e406e77c58e745a7f71d6f9599b03379059543",
        "bc131e7754c186d9de9fa29a0e061e224d23d75c414d0e523301b0388a2de711",
    ),
    "2.0.0": (
        "850376f06c6c314a9810d8fcdd8021beece29ce4ff3dfa0abe8b2e92938bd1db",
        "77eaa4a523ccdf9850fc46c54f68ddf1e63808be68a04e855439c8a7122e9cea",
    ),
    "3.2.0": (
        "6a0a894285cab1ea35c58905a24cd1aca8b459d9485d43b6290736fab06c65f4",
        "6a0a894285cab1ea35c58905a24cd1aca8b459d9485d43b6290736fab06c65f4",
    ),
    "3.1.0": (
        "3711d4c0c9f5457e5bb306c579a1f4be233f1318718303264837d61fd45e4247",
        "3711d4c0c9f5457e5bb306c579a1f4be233f1318718303264837d61fd45e4247",
    ),
}


class Settings(BaseSettings):
    """ML Service settings loaded from environment variables or .env."""

    SERVICE_NAME: str = "VortiCast ML Service"
    VERSION: str = "1.0.0"
    ENVIRONMENT: str = "development"
    HOST: str = "0.0.0.0"
    PORT: int = 8001
    API_PREFIX: str = "/ml/v1"

    VORTICAST_MODEL_VERSION: str = "3.2.0"

    # Default to ../ml/saved_models relative to ml-service/, overridable via env
    MODEL_ARTIFACTS_DIR: str = str(Path(__file__).resolve().parents[2].parent / "ml" / "saved_models")

    LOG_LEVEL: str = "INFO"

    @field_validator("VORTICAST_MODEL_VERSION")
    @classmethod
    def validate_model_version(cls, value: str) -> str:
        cleaned = value.strip()
        if cleaned not in SUPPORTED_MODEL_VERSIONS:
            raise ValueError(
                f"Unsupported VORTICAST_MODEL_VERSION '{value}'. "
                f"Supported versions: {sorted(SUPPORTED_MODEL_VERSIONS)}"
            )
        return cleaned

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )


settings = Settings()
