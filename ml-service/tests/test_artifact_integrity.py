"""Artifact SHA-256 integrity and version-consistency tests for ml-service ModelLoader."""

import shutil
from pathlib import Path

import pytest

from app.core.config import settings
from app.services.model_loader import ModelLoader, ModelNotAvailableError

REAL_ARTIFACTS_DIR = Path(__file__).resolve().parents[2] / "ml" / "saved_models"


def test_production_default_remains_v1() -> None:
    assert settings.VORTICAST_MODEL_VERSION == "1.0.0"


def test_checksum_verification_passes_and_rejects_mismatch(tmp_path: Path) -> None:
    shutil.copy(REAL_ARTIFACTS_DIR / "baseline_track_model.joblib", tmp_path / "baseline_track_model.joblib")
    shutil.copy(REAL_ARTIFACTS_DIR / "baseline_intensity_model.joblib", tmp_path / "baseline_intensity_model.joblib")

    track_sha = ModelLoader.compute_file_sha256(tmp_path / "baseline_track_model.joblib")
    int_sha = ModelLoader.compute_file_sha256(tmp_path / "baseline_intensity_model.joblib")

    ok_loader = ModelLoader(
        artifacts_dir=tmp_path,
        model_version="1.0.0",
        expected_checksums={"track": track_sha, "intensity": int_sha},
    )
    assert ok_loader.load_track_model().version == "1.0.0"
    assert ok_loader.load_intensity_model().version == "1.0.0"

    bad_loader = ModelLoader(
        artifacts_dir=tmp_path,
        model_version="1.0.0",
        expected_checksums={"track": "0" * 64, "intensity": int_sha},
    )
    with pytest.raises(ModelNotAvailableError, match="checksum mismatch"):
        bad_loader.load_track_model()


def test_default_loader_verifies_real_v1_and_v2_and_rejects_tampering(tmp_path: Path) -> None:
    v1_loader = ModelLoader(artifacts_dir=REAL_ARTIFACTS_DIR, model_version="1.0.0")
    assert v1_loader.load_track_model().version == "1.0.0"
    assert v1_loader.load_intensity_model().version == "1.0.0"

    v2_loader = ModelLoader(artifacts_dir=REAL_ARTIFACTS_DIR, model_version="2.0.0")
    assert v2_loader.load_track_model().version == "2.0.0"
    assert v2_loader.load_intensity_model().version == "2.0.0"

    # Tampered v1 artifact in tmp_path must fail default checksum check before joblib.load
    (tmp_path / "baseline_track_model.joblib").write_bytes(b"tampered-bytes")
    (tmp_path / "baseline_intensity_model.joblib").write_bytes(b"tampered-bytes")
    tampered_loader = ModelLoader(artifacts_dir=tmp_path, model_version="1.0.0")
    with pytest.raises(ModelNotAvailableError, match="checksum mismatch"):
        tampered_loader.load_track_model()


def test_missing_expected_checksums_fail_closed(tmp_path: Path) -> None:
    shutil.copy(REAL_ARTIFACTS_DIR / "baseline_track_model.joblib", tmp_path / "baseline_track_model.joblib")
    shutil.copy(REAL_ARTIFACTS_DIR / "baseline_intensity_model.joblib", tmp_path / "baseline_intensity_model.joblib")

    empty_loader = ModelLoader(artifacts_dir=tmp_path, model_version="1.0.0", expected_checksums={})
    with pytest.raises(ModelNotAvailableError, match="missing or invalid expected SHA-256 checksum"):
        empty_loader.load_track_model()
    with pytest.raises(ModelNotAvailableError, match="missing or invalid expected SHA-256 checksum"):
        empty_loader.load_intensity_model()
