"""Health check endpoint for the standalone ML service."""

from fastapi import APIRouter

from app.core.config import settings
from app.schemas.prediction_response import HealthResponse
from app.services.model_loader import ModelLoader

router = APIRouter()
_default_loader = ModelLoader()


def get_model_loader() -> ModelLoader:
    return _default_loader


@router.get("/health", response_model=HealthResponse, summary="ML Service Health Check", tags=["System"])
def get_health() -> HealthResponse:
    loader = get_model_loader()
    track_ver, intensity_ver = loader.get_loaded_versions()
    track_avail = track_ver is not None
    intensity_avail = intensity_ver is not None

    status = "ok" if (track_avail and intensity_avail) else "degraded"
    return HealthResponse(
        status=status,
        service=settings.SERVICE_NAME,
        version=settings.VERSION,
        configured_model_version=loader.model_version,
        track_model_available=track_avail,
        intensity_model_available=intensity_avail,
        track_model_version=track_ver,
        intensity_model_version=intensity_ver,
    )

