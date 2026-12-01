"""Baseline models for track and intensity forecasting."""

from typing import Any

import numpy as np
from sklearn.linear_model import Ridge
from sklearn.preprocessing import StandardScaler

from app.ml.features import FEATURE_NAMES, feature_dict_to_array


class BaselineMLTrackModel:
    """Supervised baseline using Ridge regression to predict position displacement (delta lat, delta lon)."""

    def __init__(self, alpha: float = 1.0):
        self.model_lat = Ridge(alpha=alpha)
        self.model_lon = Ridge(alpha=alpha)
        self.version = "1.0.0"
        self.name = "BaselineRidgeTrackModel"
        self.is_fitted = False

    def fit(self, X: np.ndarray, y_lat_diff: np.ndarray, y_lon_diff: np.ndarray) -> "BaselineMLTrackModel":
        self.model_lat.fit(X, y_lat_diff)
        self.model_lon.fit(X, y_lon_diff)
        self.is_fitted = True
        return self

    def predict(self, feature_dict: dict[str, float]) -> tuple[float, float]:
        if not self.is_fitted:
            raise RuntimeError("Track model has not been trained yet.")
        X = feature_dict_to_array(feature_dict)
        pred_delta_lat = float(self.model_lat.predict(X)[0])
        pred_delta_lon = float(self.model_lon.predict(X)[0])

        final_lat = feature_dict["curr_lat"] + pred_delta_lat
        final_lon = feature_dict["curr_lon"] + pred_delta_lon

        final_lat = max(-90.0, min(90.0, final_lat))
        if final_lon > 180.0 or final_lon < -180.0:
            final_lon = ((final_lon + 180.0) % 360.0) - 180.0

        return round(final_lat, 4), round(final_lon, 4)

    def get_feature_importances(self) -> dict[str, Any]:
        if not self.is_fitted:
            return {}
        return {
            "latitude_coefficients": dict(zip(FEATURE_NAMES, self.model_lat.coef_.tolist(), strict=False)),
            "longitude_coefficients": dict(zip(FEATURE_NAMES, self.model_lon.coef_.tolist(), strict=False)),
        }


class BaselineMLIntensityModel:
    """Supervised baseline using Ridge regression to predict wind speed changes."""

    def __init__(self, alpha: float = 1.0):
        self.model_wind = Ridge(alpha=alpha)
        self.version = "1.0.0"
        self.name = "BaselineRidgeIntensityModel"
        self.is_fitted = False

    def fit(self, X: np.ndarray, y_wind_diff: np.ndarray) -> "BaselineMLIntensityModel":
        self.model_wind.fit(X, y_wind_diff)
        self.is_fitted = True
        return self

    def predict(self, feature_dict: dict[str, float]) -> float:
        if not self.is_fitted:
            raise RuntimeError("Intensity model has not been trained yet.")
        X = feature_dict_to_array(feature_dict)
        pred_delta_wind = float(self.model_wind.predict(X)[0])

        final_wind = max(0.0, feature_dict["curr_wind_speed_kts"] + pred_delta_wind)
        return round(final_wind, 1)

    def get_feature_importances(self) -> dict[str, Any]:
        if not self.is_fitted:
            return {}
        return {
            "wind_coefficients": dict(zip(FEATURE_NAMES, self.model_wind.coef_.tolist(), strict=False)),
        }


class VersionedTrackModel:
    """Scaled Ridge regression track displacement model (v2.0.0) preserving .predict(feature_dict)."""

    def __init__(self, alpha: float = 1.0):
        self.alpha = alpha
        self.scaler = StandardScaler()
        self.model_lat = Ridge(alpha=alpha)
        self.model_lon = Ridge(alpha=alpha)
        self.name = "BaselineRidgeTrackModel"
        self.version = "2.0.0"
        self.is_fitted = False

    def fit(self, X: np.ndarray, y_dlat: np.ndarray, y_dlon: np.ndarray) -> "VersionedTrackModel":
        X_scaled = self.scaler.fit_transform(X)
        self.model_lat.fit(X_scaled, y_dlat)
        self.model_lon.fit(X_scaled, y_dlon)
        self.is_fitted = True
        return self

    def predict(self, feature_dict: dict[str, float]) -> tuple[float, float]:
        if not self.is_fitted:
            raise RuntimeError("Track model has not been trained yet.")
        X = self.scaler.transform(feature_dict_to_array(feature_dict))
        dlat = float(self.model_lat.predict(X)[0])
        dlon = float(self.model_lon.predict(X)[0])
        lat = max(-90.0, min(90.0, feature_dict["curr_lat"] + dlat))
        lon = feature_dict["curr_lon"] + dlon
        if lon > 180.0 or lon < -180.0:
            lon = ((lon + 180.0) % 360.0) - 180.0
        return round(lat, 4), round(lon, 4)


class VersionedIntensityModel:
    """Scaled Ridge regression wind intensity delta model (v2.0.0) preserving .predict(feature_dict)."""

    def __init__(self, alpha: float = 1.0):
        self.alpha = alpha
        self.scaler = StandardScaler()
        self.model_wind = Ridge(alpha=alpha)
        self.name = "BaselineRidgeIntensityModel"
        self.version = "2.0.0"
        self.is_fitted = False

    def fit(self, X: np.ndarray, y_dwind: np.ndarray) -> "VersionedIntensityModel":
        X_scaled = self.scaler.fit_transform(X)
        self.model_wind.fit(X_scaled, y_dwind)
        self.is_fitted = True
        return self

    def predict(self, feature_dict: dict[str, float]) -> float:
        if not self.is_fitted:
            raise RuntimeError("Intensity model has not been trained yet.")
        X = self.scaler.transform(feature_dict_to_array(feature_dict))
        dwind = float(self.model_wind.predict(X)[0])
        return round(max(0.0, feature_dict["curr_wind_speed_kts"] + dwind), 1)

