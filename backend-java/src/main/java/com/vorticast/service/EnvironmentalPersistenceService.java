package com.vorticast.service;

import com.vorticast.dto.request.EnvironmentalIngestionRequest;
import com.vorticast.dto.request.EnvironmentalIngestionRequest.EnvironmentalObservationPayload;
import com.vorticast.entity.EnvironmentalDataset;
import com.vorticast.entity.EnvironmentalObservation;
import com.vorticast.entity.Storm;
import com.vorticast.exception.DatasetMetadataConflictException;
import com.vorticast.repository.EnvironmentalDatasetRepository;
import com.vorticast.repository.EnvironmentalObservationRepository;
import com.vorticast.repository.StormRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EnvironmentalPersistenceService {

    static final int BATCH_SIZE = 200;
    private static final Set<String> VALID_CATEGORIES = Set.of("OBSERVATIONAL", "FORECAST", "REANALYSIS");
    private static final Set<String> SST_CELSIUS_UNITS = Set.of("degc", "c", "celsius");
    private static final Set<String> SST_KELVIN_UNITS = Set.of("k", "kelvin");
    private static final Set<String> TCHP_UNITS = Set.of("kj/cm2", "kj/cm^2", "kj cm-2");

    private final EnvironmentalDatasetRepository datasetRepository;
    private final EnvironmentalObservationRepository observationRepository;
    private final StormRepository stormRepository;

    public EnvironmentalPersistenceService(
        EnvironmentalDatasetRepository datasetRepository,
        EnvironmentalObservationRepository observationRepository,
        StormRepository stormRepository
    ) {
        this.datasetRepository = datasetRepository;
        this.observationRepository = observationRepository;
        this.stormRepository = stormRepository;
    }

    public record PersistenceResult(
        Integer datasetId,
        String datasetKey,
        int inserted,
        int updated,
        int rejected,
        Set<String> unknownStormIds
    ) {}

    public void validateRequestMetadata(EnvironmentalIngestionRequest request) {
        String normalizedCategory = request.dataCategory().trim().toUpperCase(Locale.ROOT);
        if (!VALID_CATEGORIES.contains(normalizedCategory)) {
            throw new IllegalArgumentException(
                "Invalid data_category '" + request.dataCategory() + "'. Must be OBSERVATIONAL, FORECAST, or REANALYSIS."
            );
        }
        if (request.coverageStartUtc() != null && request.coverageEndUtc() != null
            && request.coverageStartUtc().isAfter(request.coverageEndUtc())) {
            throw new IllegalArgumentException("coverage_start_utc cannot be after coverage_end_utc.");
        }
        String normalizedType = request.datasetType().trim().toUpperCase(Locale.ROOT);
        validateUnitsForType(normalizedType, request.units());
    }

    @Transactional
    public PersistenceResult persistBatch(EnvironmentalIngestionRequest request) {
        validateRequestMetadata(request);

        String key = request.datasetKey().trim();
        String normalizedType = request.datasetType().trim().toUpperCase(Locale.ROOT);
        String normalizedCategory = request.dataCategory().trim().toUpperCase(Locale.ROOT);
        String sourceName = request.sourceName().trim();
        String variableName = request.variableName().trim();
        String units = request.units().trim();
        boolean isSynthetic = Boolean.TRUE.equals(request.isSynthetic());

        EnvironmentalDataset dataset = datasetRepository.findByDatasetKey(key).orElse(null);
        if (dataset != null) {
            verifyImmutableMetadata(dataset, normalizedType, normalizedCategory, sourceName, variableName, units, isSynthetic);
        } else {
            dataset = new EnvironmentalDataset();
            dataset.setDatasetKey(key);
            dataset.setDatasetType(normalizedType);
            dataset.setDataCategory(normalizedCategory);
            dataset.setSourceName(sourceName);
            dataset.setVariableName(variableName);
            dataset.setUnits(units);
            dataset.setIsSynthetic(isSynthetic);
        }

        // Only explicitly documented mutable operational metadata may update
        if (request.sourceVersion() != null) dataset.setSourceVersion(request.sourceVersion());
        if (request.spatialResolution() != null) dataset.setSpatialResolution(request.spatialResolution());
        if (request.temporalResolution() != null) dataset.setTemporalResolution(request.temporalResolution());
        if (request.coverageStartUtc() != null) dataset.setCoverageStartUtc(request.coverageStartUtc());
        if (request.coverageEndUtc() != null) dataset.setCoverageEndUtc(request.coverageEndUtc());
        if (request.geographicCoverage() != null) dataset.setGeographicCoverage(request.geographicCoverage());
        if (request.storageReference() != null) dataset.setStorageReference(request.storageReference());
        if (request.checksumSha256() != null) dataset.setChecksumSha256(request.checksumSha256());
        if (request.provenance() != null) dataset.setProvenance(request.provenance());
        dataset = datasetRepository.save(dataset);

        List<EnvironmentalObservationPayload> allObs = request.observations() != null
            ? request.observations()
            : List.of();

        int inserted = 0;
        int updated = 0;
        int rejected = 0;
        Set<String> unknownStormIds = new LinkedHashSet<>();

        for (int start = 0; start < allObs.size(); start += BATCH_SIZE) {
            List<EnvironmentalObservationPayload> chunk = allObs.subList(start, Math.min(start + BATCH_SIZE, allObs.size()));

            Set<Instant> chunkTimes = new LinkedHashSet<>();
            Set<String> chunkStormExtIds = new LinkedHashSet<>();
            for (EnvironmentalObservationPayload p : chunk) {
                if (p.validTimeUtc() != null) {
                    chunkTimes.add(p.validTimeUtc());
                }
                if (p.stormExternalId() != null && !p.stormExternalId().isBlank()) {
                    chunkStormExtIds.add(p.stormExternalId().trim());
                }
            }

            Map<ObsKey, EnvironmentalObservation> existingByKey = new HashMap<>();
            if (!chunkTimes.isEmpty()) {
                for (EnvironmentalObservation existing :
                    observationRepository.findByDatasetIdAndValidTimeUtcIn(dataset.getId(), chunkTimes)) {
                    existingByKey.put(
                        new ObsKey(existing.getValidTimeUtc(), existing.getLatitude(), existing.getLongitude()),
                        existing
                    );
                }
            }

            Map<String, Storm> stormsByExtId = new HashMap<>();
            if (!chunkStormExtIds.isEmpty()) {
                for (Storm s : stormRepository.findByExternalIdIn(chunkStormExtIds)) {
                    stormsByExtId.put(s.getExternalId(), s);
                }
            }

            List<EnvironmentalObservation> toSave = new ArrayList<>(chunk.size());
            for (EnvironmentalObservationPayload p : chunk) {
                String effUnits = (p.units() != null && !p.units().isBlank()) ? p.units().trim() : units;
                if (!isValidPoint(p, normalizedType, effUnits)) {
                    rejected++;
                    continue;
                }

                ObsKey obsKey = new ObsKey(p.validTimeUtc(), p.latitude(), p.longitude());
                EnvironmentalObservation target = existingByKey.get(obsKey);
                boolean isNew = (target == null);
                if (target == null) {
                    target = new EnvironmentalObservation();
                    target.setDataset(dataset);
                    target.setValidTimeUtc(p.validTimeUtc());
                    target.setLatitude(p.latitude());
                    target.setLongitude(p.longitude());
                    existingByKey.put(obsKey, target);
                }

                String qualityFlag = p.qualityFlag();
                if (p.stormExternalId() != null && !p.stormExternalId().isBlank()) {
                    String extId = p.stormExternalId().trim();
                    Storm storm = stormsByExtId.get(extId);
                    if (storm != null) {
                        target.setStorm(storm);
                    } else {
                        unknownStormIds.add(extId);
                        if (qualityFlag == null || qualityFlag.isBlank()) {
                            qualityFlag = "STORM_UNLINKED";
                        }
                    }
                }

                target.setValue(p.value());
                target.setUnits(effUnits);
                target.setQualityFlag(qualityFlag);
                toSave.add(target);

                if (isNew) {
                    inserted++;
                } else {
                    updated++;
                }
            }

            if (!toSave.isEmpty()) {
                observationRepository.saveAll(toSave);
            }
        }

        return new PersistenceResult(dataset.getId(), dataset.getDatasetKey(), inserted, updated, rejected, unknownStormIds);
    }

    private static void verifyImmutableMetadata(
        EnvironmentalDataset existing,
        String datasetType,
        String dataCategory,
        String sourceName,
        String variableName,
        String units,
        boolean isSynthetic
    ) {
        List<String> conflicts = new ArrayList<>();
        if (!existing.getDatasetType().equalsIgnoreCase(datasetType)) {
            conflicts.add("dataset_type (" + existing.getDatasetType() + " vs " + datasetType + ")");
        }
        if (!existing.getDataCategory().equalsIgnoreCase(dataCategory)) {
            conflicts.add("data_category (" + existing.getDataCategory() + " vs " + dataCategory + ")");
        }
        if (!existing.getSourceName().equalsIgnoreCase(sourceName)) {
            conflicts.add("source_name (" + existing.getSourceName() + " vs " + sourceName + ")");
        }
        if (!existing.getVariableName().equalsIgnoreCase(variableName)) {
            conflicts.add("variable_name (" + existing.getVariableName() + " vs " + variableName + ")");
        }
        if (!existing.getUnits().equalsIgnoreCase(units)) {
            conflicts.add("units (" + existing.getUnits() + " vs " + units + ")");
        }
        if (!Objects.equals(Boolean.TRUE.equals(existing.getIsSynthetic()), isSynthetic)) {
            conflicts.add("is_synthetic (" + existing.getIsSynthetic() + " vs " + isSynthetic + ")");
        }
        if (!conflicts.isEmpty()) {
            throw new DatasetMetadataConflictException(
                "Dataset '" + existing.getDatasetKey() + "' metadata conflict on immutable fields: "
                    + String.join(", ", conflicts)
            );
        }
    }

    private static void validateUnitsForType(String datasetType, String units) {
        if (units == null || units.isBlank()) {
            throw new IllegalArgumentException("units must not be blank.");
        }
        String u = units.trim().toLowerCase(Locale.ROOT);
        if ("SST".equals(datasetType) && !SST_CELSIUS_UNITS.contains(u) && !SST_KELVIN_UNITS.contains(u)) {
            throw new IllegalArgumentException("Unsupported SST units '" + units + "'. Supported: degC, C, celsius, K, kelvin.");
        }
        if ("TCHP".equals(datasetType) && !TCHP_UNITS.contains(u)) {
            throw new IllegalArgumentException("Unsupported TCHP units '" + units + "'. Supported: kJ/cm2, kJ/cm^2, kJ cm-2.");
        }
    }

    private static boolean isValidPoint(EnvironmentalObservationPayload p, String datasetType, String units) {
        if (p.validTimeUtc() == null || p.latitude() == null || p.longitude() == null || p.value() == null) {
            return false;
        }
        if (!Double.isFinite(p.latitude()) || !Double.isFinite(p.longitude()) || !Double.isFinite(p.value())) {
            return false;
        }
        if (p.latitude() < -90.0 || p.latitude() > 90.0 || p.longitude() < -180.0 || p.longitude() > 180.0) {
            return false;
        }
        String u = units.trim().toLowerCase(Locale.ROOT);
        double v = p.value();
        if ("SST".equals(datasetType)) {
            if (SST_CELSIUS_UNITS.contains(u)) {
                return v >= -2.0 && v <= 42.0;
            }
            if (SST_KELVIN_UNITS.contains(u)) {
                return v >= 271.15 && v <= 315.15;
            }
            return false;
        }
        if ("TCHP".equals(datasetType)) {
            if (TCHP_UNITS.contains(u)) {
                return v >= 0.0 && v <= 350.0;
            }
            return false;
        }
        return true;
    }

    private record ObsKey(Instant validTimeUtc, Double latitude, Double longitude) {}
}
