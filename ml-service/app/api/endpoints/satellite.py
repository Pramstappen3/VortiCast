"""Satellite image classification endpoint for the standalone ML service."""

import base64
from datetime import UTC, datetime

from fastapi import APIRouter, HTTPException, status
from pydantic import BaseModel, Field

from app.services.live_classifier import Storm, get_infrared_classifier, get_live_classifier
from app.services.satellite_classifier import (
    SatelliteModelUnavailableError,
    get_satellite_classifier,
)
from app.services.weather import storm_adt

router = APIRouter()


class EarlierWind(BaseModel):
    hours_ago: float = Field(..., ge=0)
    wind_kts: float = Field(..., ge=-50, le=250)


class SatelliteClassifyRequest(BaseModel):
    image_base64: str = Field(..., min_length=1)
    filename: str = Field(default="upload.png")
    live_feed_latitude: float | None = Field(
        default=None, ge=-90, le=90,
        description="Latitude of the storm, only for images made by the live feed. They get their own model.",
    )
    infrared_base64: str | None = Field(
        default=None, description="PNG with the infrared image of the same pass and area, only for live feed images.",
    )
    live_feed_longitude: float | None = Field(default=None, ge=-180, le=180)
    captured_at_utc: datetime | None = Field(default=None, description="Together with the longitude, adds CIMSS's ADT estimates.")
    earlier_winds: list[EarlierWind] = Field(
        default_factory=list, max_length=100, description="Winds estimated from earlier images of the same storm.",
    )


class SatelliteClassifyResponse(BaseModel):
    predicted_t_number: str
    confidence_score: float
    model_name: str
    model_version: str
    estimated_wind_kts: float | None = Field(default=None, description="From this image alone, without earlier ones.")
    storm_wind_kts: float | None = Field(default=None, description="Averaged with the storm's earlier images.")
    strength_group: str | None = None
    group_confidence: float | None = None


@router.post(
    "/satellite/classify",
    response_model=SatelliteClassifyResponse,
    status_code=status.HTTP_200_OK,
    summary="Classify Cyclone Satellite Image Intensity",
    tags=["Satellite"],
)
def classify_satellite_image(request: SatelliteClassifyRequest) -> SatelliteClassifyResponse:
    try:
        raw = base64.b64decode(request.image_base64, validate=True)
        is_png = raw.startswith(b"\x89PNG\r\n\x1a\n")
        is_jpeg = raw.startswith(b"\xff\xd8\xff")
        if not (is_png or is_jpeg):
            raise ValueError("Unsupported image signature")
    except Exception as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail={"error": "INVALID_IMAGE", "message": "Invalid base64 PNG/JPEG image."},
        ) from exc

    try:
        live, infrared = get_live_classifier(), get_infrared_classifier()
        if request.live_feed_latitude is not None and request.infrared_base64 and infrared.available:
            try:
                heat = base64.b64decode(request.infrared_base64, validate=True)
            except ValueError as exc:
                raise ValueError("Invalid base64 infrared image.") from exc
            earlier = [(e.hours_ago, e.wind_kts) for e in request.earlier_winds]
            time, longitude, adt = request.captured_at_utc, request.live_feed_longitude, None
            if time is not None and time.tzinfo is None:
                time = time.replace(tzinfo=UTC)
            if infrared.series.available and time is not None and longitude is not None:
                adt = storm_adt(time, request.live_feed_latitude, longitude)
            r = infrared.predict(raw, heat, Storm(request.live_feed_latitude, longitude, time, earlier, adt))
            return SatelliteClassifyResponse(
                predicted_t_number=r.t_number, confidence_score=r.confidence, model_name=r.model_name,
                model_version=r.model_version, estimated_wind_kts=r.image_wind, storm_wind_kts=r.storm_wind,
                strength_group=r.group, group_confidence=r.group_confidence,
            )
        if request.live_feed_latitude is not None and live.available:
            result = live.predict(raw, request.live_feed_latitude)
        else:
            result = get_satellite_classifier().predict(raw)
        t_number, confidence, model_name, model_version = result
        return SatelliteClassifyResponse(
            predicted_t_number=t_number,
            confidence_score=confidence,
            model_name=model_name,
            model_version=model_version,
        )
    except SatelliteModelUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail={"error": "SATELLITE_MODEL_NOT_TRAINED", "message": str(exc)},
        ) from exc
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail={"error": "INVALID_IMAGE", "message": str(exc)},
        ) from exc
