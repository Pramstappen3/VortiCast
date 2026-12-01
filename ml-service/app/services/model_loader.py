"""Model artifact loader with version selection, validation, and in-memory caching."""

import hashlib
import logging
import re
from pathlib import Path
from typing import Any

import joblib

from app.core.config import (
    MODEL_CHECKSUMS_BY_VERSION,
    MODEL_FILENAMES_BY_VERSION,
    SUPPORTED_MODEL_VERSIONS,
    settings,
)

_SHA256_HEX_RE = re.compile(r"^[0-9a-fA-F]{64}$")

logger = logging.getLogger("vorticast.ml.loader")


class ModelNotAvailableError(RuntimeError):
    """Raised when a required ML model artifact is missing, corrupt, or version-mismatched."""

    def __init__(self, model_name: str, path: Path, reason: str | None = None):
        self.model_name = model_name
        self.path = path
        detail = f"Model '{model_name}' not available"
        if reason:
            detail += f" ({reason})"
        super().__init__(detail)


class ModelLoader:
    """Manages loading, version validation, and caching of serialized ML model artifacts."""

    def __init__(
        self,
        artifacts_dir: str | Path | None = None,
        model_version: str | None = None,
        expected_checksums: dict[str, str] | None = None,
    ):
        selected_version = (model_version or settings.VORTICAST_MODEL_VERSION).strip()
        if selected_version not in SUPPORTED_MODEL_VERSIONS:
            raise ValueError(
                f"Unsupported VORTICAST_MODEL_VERSION '{selected_version}'. "
                f"Supported versions: {sorted(SUPPORTED_MODEL_VERSIONS)}"
            )
        self.model_version = selected_version
        self.artifacts_dir = Path(artifacts_dir or settings.MODEL_ARTIFACTS_DIR)
        self._track_filename, self._intensity_filename = MODEL_FILENAMES_BY_VERSION[self.model_version]
        if expected_checksums is None:
            checksum_pair = MODEL_CHECKSUMS_BY_VERSION.get(self.model_version)
            if checksum_pair is None:
                raise ValueError(
                    f"Missing expected SHA-256 checksums for model version '{self.model_version}'"
                )
            self._expected_checksums = {
                "track": checksum_pair[0],
                "intensity": checksum_pair[1],
            }
        else:
            self._expected_checksums = dict(expected_checksums)
        self._track_model: Any | None = None
        self._intensity_model: Any | None = None

    @staticmethod
    def compute_file_sha256(path: Path) -> str:
        h = hashlib.sha256()
        with path.open("rb") as f:
            for chunk in iter(lambda: f.read(65536), b""):
                h.update(chunk)
        return h.hexdigest()

    def _verify_checksum(self, key: str, label: str, path: Path) -> None:
        expected = self._expected_checksums.get(key)
        if not expected or not _SHA256_HEX_RE.match(expected.strip()):
            raise ModelNotAvailableError(
                label,
                path,
                f"missing or invalid expected SHA-256 checksum for '{key}' model",
            )
        actual = self.compute_file_sha256(path)
        if actual.lower() != expected.strip().lower():
            raise ModelNotAvailableError(
                label,
                path,
                f"SHA-256 checksum mismatch (expected {expected}, got {actual})",
            )

    def track_model_path(self) -> Path:
        return self.artifacts_dir / self._track_filename

    def intensity_model_path(self) -> Path:
        return self.artifacts_dir / self._intensity_filename

    def is_track_model_available(self) -> bool:
        return self.track_model_path().is_file()

    def is_intensity_model_available(self) -> bool:
        return self.intensity_model_path().is_file()

    def _validate_loaded_model(self, model: Any, label: str, path: Path) -> Any:
        if not callable(getattr(model, "predict", None)):
            raise ModelNotAvailableError(label, path, "loaded object lacks callable predict() interface")
        loaded_ver = getattr(model, "version", None)
        if loaded_ver != self.model_version:
            raise ModelNotAvailableError(
                label,
                path,
                f"expected model version '{self.model_version}' but artifact reports '{loaded_ver}'",
            )
        return model

    def load_track_model(self) -> Any:
        if self._track_model is not None:
            return self._track_model
        path = self.track_model_path()
        if not path.is_file():
            raise ModelNotAvailableError("BaselineTrackModel", path, "artifact file not found")
        try:
            self._verify_checksum("track", "BaselineTrackModel", path)
            loaded = joblib.load(path)
            self._track_model = self._validate_loaded_model(loaded, "BaselineTrackModel", path)
            return self._track_model
        except ModelNotAvailableError:
            raise
        except Exception as exc:
            logger.error("Failed loading track model v%s: %s", self.model_version, exc)
            raise ModelNotAvailableError("BaselineTrackModel", path, str(exc)) from exc

    def load_intensity_model(self) -> Any:
        if self._intensity_model is not None:
            return self._intensity_model
        path = self.intensity_model_path()
        if not path.is_file():
            raise ModelNotAvailableError("BaselineIntensityModel", path, "artifact file not found")
        try:
            self._verify_checksum("intensity", "BaselineIntensityModel", path)
            loaded = joblib.load(path)
            self._intensity_model = self._validate_loaded_model(loaded, "BaselineIntensityModel", path)
            return self._intensity_model
        except ModelNotAvailableError:
            raise
        except Exception as exc:
            logger.error("Failed loading intensity model v%s: %s", self.model_version, exc)
            raise ModelNotAvailableError("BaselineIntensityModel", path, str(exc)) from exc

    def get_loaded_versions(self) -> tuple[str | None, str | None]:
        track_ver = None
        intensity_ver = None
        if self.is_track_model_available():
            try:
                track_ver = getattr(self.load_track_model(), "version", None)
            except ModelNotAvailableError:
                track_ver = None
        if self.is_intensity_model_available():
            try:
                intensity_ver = getattr(self.load_intensity_model(), "version", None)
            except ModelNotAvailableError:
                intensity_ver = None
        return track_ver, intensity_ver
