"""Phase 3.5 reusable satellite dataset expansion, metadata, and validation safeguards.

Stores new imagery separately under ml/datasets/expanded_v1/ and never modifies
the existing verified dataset, splits, or model checkpoints.
"""

from __future__ import annotations

import hashlib
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, List, Set

from PIL import Image

VALID_T_CLASSES = frozenset({"T1.5", "T2", "T3", "T4", "T5", "T6", "T7", "T8"})
VALID_STATUSES = frozenset({"VERIFIED", "PENDING_REVIEW", "REJECTED", "CONFLICTING_SOURCES"})
SUPPORTED_FORMATS = frozenset({"PNG", "JPEG"})


@dataclass(frozen=True)
class ExpandedImageMetadata:
    image_id: str
    file_path: str
    source_institution: str
    satellite_sensor: str
    source_url: str
    acquisition_timestamp_utc: str
    storm_id: str
    region: str
    original_format: str
    original_resolution: str
    t_number: str
    agency: str
    agency_intensity: str
    verification_source: str
    verification_status: str
    license: str
    sha256: str


def compute_sha256(path: str | Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def validate_expanded_record(
    record: ExpandedImageMetadata,
    existing_hashes: Set[str] | None = None,
) -> List[str]:
    """Validate a candidate expanded satellite record. Returns a list of error strings (empty if valid)."""
    errors: List[str] = []
    if record.t_number not in VALID_T_CLASSES:
        errors.append(f"INVALID_CLASS: {record.t_number}")
    if record.verification_status not in VALID_STATUSES:
        errors.append(f"INVALID_STATUS: {record.verification_status}")
    if not record.source_institution.strip() or not record.source_url.strip():
        errors.append("MISSING_PROVENANCE")
    if not record.acquisition_timestamp_utc.strip():
        errors.append("MISSING_TIMESTAMP")
    if not record.license.strip():
        errors.append("MISSING_LICENSE")

    p = Path(record.file_path)
    if not p.exists():
        errors.append("FILE_NOT_FOUND")
        return errors

    actual_hash = compute_sha256(p)
    if record.sha256.lower() != actual_hash.lower():
        errors.append("SHA256_MISMATCH")
    if existing_hashes and actual_hash in existing_hashes:
        errors.append("DUPLICATE_EXISTING_IMAGE")

    try:
        with Image.open(p) as im:
            if (im.format or "").upper() not in SUPPORTED_FORMATS:
                errors.append(f"UNSUPPORTED_FORMAT: {im.format}")
            _ = im.convert("RGB")
    except Exception:
        errors.append("UNREADABLE_IMAGE")

    return errors


def filter_training_eligible(
    records: Iterable[ExpandedImageMetadata],
    existing_hashes: Set[str] | None = None,
) -> List[ExpandedImageMetadata]:
    """Return only VERIFIED records that pass all validation safeguards."""
    eligible: List[ExpandedImageMetadata] = []
    seen: Set[str] = set(existing_hashes or set())
    for rec in records:
        if rec.verification_status != "VERIFIED":
            continue
        if validate_expanded_record(rec, existing_hashes=seen):
            continue
        eligible.append(rec)
        seen.add(rec.sha256)
    return eligible
