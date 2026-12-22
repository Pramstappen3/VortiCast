"""Inference service orchestrating feature extraction and model prediction."""

from app.ml.contributions import compute_factor_contributions
from app.ml.features import extract_features_from_sequence, find_imputed_inputs
from app.ml.gap_filling import fill_missing_readings
from app.schemas.prediction_request import PredictionRequest
from app.schemas.prediction_response import PredictionResponse
from app.services.model_loader import ModelLoader


class InferenceService:
    """Stateless ML inference orchestrator."""

    def __init__(self, model_loader: ModelLoader | None = None):
        self.loader = model_loader or ModelLoader()

    def predict(self, request: PredictionRequest) -> PredictionResponse:
        obs_dicts = fill_missing_readings([obs.model_dump() for obs in request.observations])
        features = extract_features_from_sequence(
            obs_dicts,
            forecast_horizon_hours=request.forecast_horizon_hours,
        )

        track_model = self.loader.load_track_model()
        intensity_model = self.loader.load_intensity_model()

        pred_lat, pred_lon = track_model.predict(features)
        pred_wind = intensity_model.predict(features)

        return PredictionResponse(
            predicted_latitude=pred_lat,
            predicted_longitude=pred_lon,
            predicted_wind_speed_kts=pred_wind,
            wind_speed_unit="knots",
            forecast_horizon_hours=request.forecast_horizon_hours,
            track_model_name=getattr(track_model, "name", "BaselineRidgeTrackModel"),
            track_model_version=getattr(track_model, "version", "1.0.0"),
            intensity_model_name=getattr(intensity_model, "name", "BaselineRidgeIntensityModel"),
            intensity_model_version=getattr(intensity_model, "version", "1.0.0"),
            features_snapshot=features,
            factor_contributions=compute_factor_contributions(track_model, intensity_model, features),
            imputed_inputs=find_imputed_inputs(obs_dicts),
        )

