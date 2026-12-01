"""Environmental feature engineering endpoint for the Python ML service."""

from fastapi import APIRouter, HTTPException, status

from app.ml.environmental_features import extract_environmental_features_batch
from app.schemas.environmental_feature_request import EnvironmentalFeatureRequest
from app.schemas.environmental_feature_response import EnvironmentalFeatureResponse

router = APIRouter()


@router.post(
    "/features/environmental",
    response_model=EnvironmentalFeatureResponse,
    status_code=status.HTTP_200_OK,
    summary="Extract Structured Environmental Features from Mapped Links",
    tags=["Features"],
)
def extract_environmental_features(
    request: EnvironmentalFeatureRequest,
) -> EnvironmentalFeatureResponse:
    try:
        obs_dicts = [obs.model_dump(mode="python") for obs in request.observations]
        result = extract_environmental_features_batch(
            observations=obs_dicts,
            historical_as_of_mode=request.historical_as_of_mode,
            allow_synthetic=request.allow_synthetic,
            feature_version=request.feature_version,
        )
        return EnvironmentalFeatureResponse(**result)
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail={
                "error": "INVALID_ENVIRONMENTAL_FEATURE_INPUT",
                "message": str(exc),
            },
        ) from exc
