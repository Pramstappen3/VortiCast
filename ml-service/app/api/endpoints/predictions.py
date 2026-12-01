"""Prediction inference endpoint for the standalone ML service."""

from fastapi import APIRouter, HTTPException, status

from app.schemas.prediction_request import PredictionRequest
from app.schemas.prediction_response import PredictionResponse
from app.services.inference_service import InferenceService
from app.services.model_loader import ModelLoader, ModelNotAvailableError

router = APIRouter()
_default_loader = ModelLoader()


def get_inference_service() -> InferenceService:
    return InferenceService(model_loader=_default_loader)


@router.post(
    "/predict",
    response_model=PredictionResponse,
    status_code=status.HTTP_200_OK,
    summary="Run Cyclone Track & Intensity Inference",
    tags=["Predictions"],
)
def predict(request: PredictionRequest) -> PredictionResponse:
    service = get_inference_service()
    try:
        return service.predict(request)
    except ModelNotAvailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail={
                "error": "MODEL_NOT_AVAILABLE",
                "message": str(exc),
                "model_name": exc.model_name,
            },
        ) from exc
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail={
                "error": "INVALID_OBSERVATION_SEQUENCE",
                "message": str(exc),
            },
        ) from exc

