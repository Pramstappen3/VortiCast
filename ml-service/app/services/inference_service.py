"""Inference service orchestrating feature extraction and model prediction."""

from concurrent.futures import ThreadPoolExecutor

from app.ml.contributions import compute_factor_contributions
from app.ml.features import extract_features_from_sequence, find_imputed_inputs, parse_to_utc
from app.ml.forecast_v3 import ForecastModels
from app.ml.gap_filling import fill_missing_readings
from app.schemas.prediction_request import PredictionRequest
from app.schemas.prediction_response import ForecastRanges, IntensityLabel, PredictionResponse
from app.services.model_loader import ModelLoader
from app.services.weather import storm_aids, storm_pressure, storm_weather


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

        if isinstance(track_model, ForecastModels):
            return self._predict_v3(track_model, request, obs_dicts, features)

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


    @staticmethod
    def _predict_v3(
        models: ForecastModels, request: PredictionRequest, filled: list[dict], features: dict[str, float]
    ) -> PredictionResponse:
        # The v3 inputs handle missing readings themselves, as in training
        observations = sorted((o.model_dump() for o in request.observations), key=lambda o: parse_to_utc(o["timestamp_utc"]))
        last = observations[-1]
        place = (parse_to_utc(last["timestamp_utc"]), last["latitude"], last["longitude"])
        with ThreadPoolExecutor(3) as pool:  # all downloads at the same time
            pressure = pool.submit(storm_pressure, *place) if models.final else None
            aids = pool.submit(storm_aids, *place) if models.expert else None
            patch = storm_weather(*place)
            pressure = pressure.result() if pressure is not None else None
            aids = aids.result() if aids is not None else None
        result = models.predict(observations, patch, pressure, aids)
        kind = result["kind"]
        return PredictionResponse(
            predicted_latitude=result["latitude"],
            predicted_longitude=result["longitude"],
            predicted_wind_speed_kts=result["wind_kts"],
            forecast_horizon_hours=request.forecast_horizon_hours,
            track_model_name=f"{kind}TrackModel",
            track_model_version=models.version,
            intensity_model_name=f"{kind}IntensityModel",
            intensity_model_version=models.version,
            features_snapshot=features,
            factor_contributions=result["contributions"],
            imputed_inputs=find_imputed_inputs(filled),
            forecast_ranges=ForecastRanges(**result["ranges"], weather_model_used=patch is not None),
            intensity_label=IntensityLabel(**result["label"]) if result["label"] else None,
        )
