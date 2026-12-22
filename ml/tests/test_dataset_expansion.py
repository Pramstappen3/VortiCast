from pathlib import Path

from PIL import Image

from src.preprocessing.dataset_expansion import (
    ExpandedImageMetadata,
    compute_sha256,
    filter_training_eligible,
    validate_expanded_record,
)


def _make_png(path: Path) -> str:
    img = Image.new("RGB", (64, 64), color=(10, 20, 30))
    img.save(path, format="PNG")
    return compute_sha256(path)


def _base_record(path: Path, sha: str, **overrides) -> ExpandedImageMetadata:
    kwargs = dict(
        image_id="EXP_001",
        file_path=str(path),
        source_institution="NOAA",
        satellite_sensor="GOES-16",
        source_url="https://example.org/goes16/001",
        acquisition_timestamp_utc="2023-06-01T00:00:00Z",
        storm_id="TEST_2023",
        region="NA",
        original_format="PNG",
        original_resolution="64x64",
        t_number="T8",
        agency="JTWC",
        agency_intensity="140 kt",
        verification_source="JTWC Best Track",
        verification_status="VERIFIED",
        license="Public Domain",
        sha256=sha,
    )
    kwargs.update(overrides)
    return ExpandedImageMetadata(**kwargs)


def test_only_verified_records_are_training_eligible(tmp_path: Path) -> None:
    p1 = tmp_path / "ok.png"
    sha1 = _make_png(p1)
    verified = _base_record(p1, sha1, verification_status="VERIFIED")
    pending = _base_record(p1, sha1, image_id="EXP_002", verification_status="PENDING_REVIEW")
    rejected = _base_record(p1, sha1, image_id="EXP_003", verification_status="REJECTED")
    conflicting = _base_record(p1, sha1, image_id="EXP_004", verification_status="CONFLICTING_SOURCES")

    eligible = filter_training_eligible([verified, pending, rejected, conflicting])
    assert [r.image_id for r in eligible] == ["EXP_001"]


def test_validation_rejects_bad_class_hash_and_duplicate(tmp_path: Path) -> None:
    p = tmp_path / "img.png"
    sha = _make_png(p)
    bad_class = _base_record(p, sha, t_number="T9")
    assert "INVALID_CLASS: T9" in validate_expanded_record(bad_class)

    bad_hash = _base_record(p, "0" * 64)
    assert "SHA256_MISMATCH" in validate_expanded_record(bad_hash)

    dup = _base_record(p, sha)
    assert "DUPLICATE_EXISTING_IMAGE" in validate_expanded_record(dup, existing_hashes={sha})
