package com.vorticast.service;

import com.vorticast.dto.ml.MlEnvFeatureResponse;
import com.vorticast.dto.ml.MlEnvFeatureResponse.ExtractedFeature;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
import com.vorticast.entity.StormEnvironmentalFeature;
import com.vorticast.entity.StormEnvironmentalFeatureRun;
import com.vorticast.repository.StormEnvironmentalFeatureRepository;
import com.vorticast.repository.StormEnvironmentalFeatureRunRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EnvironmentalFeaturePersistenceService {

    static final int BATCH_SIZE = 200;
    private static final Set<String> VALID_QUALITIES = Set.of("EXACT", "INTERPOLATED", "APPROXIMATE", "UNAVAILABLE");
    private static final Set<String> VALID_COMPLETENESS = Set.of("COMPLETE", "PARTIAL", "UNAVAILABLE");

    private final StormEnvironmentalFeatureRepository featureRepository;
    private final StormEnvironmentalFeatureRunRepository runRepository;

    public EnvironmentalFeaturePersistenceService(
        StormEnvironmentalFeatureRepository featureRepository,
        StormEnvironmentalFeatureRunRepository runRepository
    ) {
        this.featureRepository = featureRepository;
        this.runRepository = runRepository;
    }

    public record PersistenceSummary(int inserted, int updated, int rejected) {}

    @Transactional
    public PersistenceSummary persistFeatures(
        Storm storm,
        Integer runId,
        List<Observation> stormObs,
        MlEnvFeatureResponse mlResponse,
        String featureVersion,
        boolean historicalAsOfMode,
        boolean allowSynthetic
    ) {
        if (mlResponse == null || mlResponse.features() == null) {
            throw new IllegalArgumentException("ML environmental feature response must not be null.");
        }

        Map<Integer, Observation> obsById = new HashMap<>(stormObs.size());
        for (Observation o : stormObs) {
            obsById.put(o.getId(), o);
        }

        StormEnvironmentalFeatureRun runRef = runRepository.getReferenceById(Objects.requireNonNull(runId));

        Map<Integer, StormEnvironmentalFeature> existingByObsId = new HashMap<>();
        List<StormEnvironmentalFeature> existingList = featureRepository
            .findByStormIdAndFeatureVersionAndHistoricalAsOfModeAndIsSynthetic(
                storm.getId(), featureVersion, historicalAsOfMode, allowSynthetic
            );
        for (StormEnvironmentalFeature f : existingList) {
            existingByObsId.put(f.getStormObservation().getId(), f);
        }

        Set<Integer> seenObsIds = new HashSet<>();
        List<StormEnvironmentalFeature> toSave = new ArrayList<>();
        int inserted = 0;
        int updated = 0;
        int rejected = 0;
        Instant now = Instant.now();

        for (ExtractedFeature ef : mlResponse.features()) {
            if (ef == null || ef.stormObservationId() == null) {
                throw new IllegalArgumentException("Extracted feature missing storm_observation_id.");
            }
            if (!seenObsIds.add(ef.stormObservationId())) {
                throw new IllegalArgumentException(
                    "Duplicate extracted feature for storm_observation_id=" + ef.stormObservationId()
                );
            }

            Observation obs = obsById.get(ef.stormObservationId());
            if (obs == null) {
                throw new IllegalArgumentException(
                    "Extracted feature references unknown storm_observation_id=" + ef.stormObservationId()
                );
            }

            validateExtractedFeature(ef, obs, historicalAsOfMode, allowSynthetic);

            boolean effectiveSynthetic = allowSynthetic && ef.isSynthetic();
            StormEnvironmentalFeature existing = existingByObsId.get(obs.getId());
            StormEnvironmentalFeature target = (existing != null) ? existing : new StormEnvironmentalFeature();

            target.setStorm(storm);
            target.setStormObservation(obs);
            target.setFeatureRun(runRef);
            target.setFeatureVersion(featureVersion);
            target.setHistoricalAsOfMode(historicalAsOfMode);
            target.setIsSynthetic(effectiveSynthetic);

            target.setSstC(ef.sstAvailable() ? ef.sstC() : null);
            target.setSstAvailable(ef.sstAvailable());
            target.setSstQuality(ef.sstQuality().trim().toUpperCase(Locale.ROOT));
            target.setSstSpatialMethod(defaultStr(ef.sstSpatialMethod(), "NONE"));
            target.setSstTemporalMethod(defaultStr(ef.sstTemporalMethod(), "NONE"));
            target.setSstDistanceKm(ef.sstAvailable() ? ef.sstDistanceKm() : null);
            target.setSstTimeOffsetHours(ef.sstAvailable() ? ef.sstTimeOffsetHours() : null);
            target.setSstEnvValidTimeUtc(parseInstant(ef.sstEnvValidTimeUtc()));
            target.setSstLinkId(ef.sstAvailable() ? ef.sstLinkId() : null);
            target.setSstDatasetId(ef.sstAvailable() ? ef.sstDatasetId() : null);
            target.setSstSourceName(ef.sstAvailable() ? ef.sstSourceName() : null);
            target.setSstSourceVersion(ef.sstAvailable() ? ef.sstSourceVersion() : null);

            target.setTchpKjCm2(ef.tchpAvailable() ? ef.tchpKjCm2() : null);
            target.setTchpAvailable(ef.tchpAvailable());
            target.setTchpQuality(ef.tchpQuality().trim().toUpperCase(Locale.ROOT));
            target.setTchpSpatialMethod(defaultStr(ef.tchpSpatialMethod(), "NONE"));
            target.setTchpTemporalMethod(defaultStr(ef.tchpTemporalMethod(), "NONE"));
            target.setTchpDistanceKm(ef.tchpAvailable() ? ef.tchpDistanceKm() : null);
            target.setTchpTimeOffsetHours(ef.tchpAvailable() ? ef.tchpTimeOffsetHours() : null);
            target.setTchpEnvValidTimeUtc(parseInstant(ef.tchpEnvValidTimeUtc()));
            target.setTchpLinkId(ef.tchpAvailable() ? ef.tchpLinkId() : null);
            target.setTchpDatasetId(ef.tchpAvailable() ? ef.tchpDatasetId() : null);
            target.setTchpSourceName(ef.tchpAvailable() ? ef.tchpSourceName() : null);
            target.setTchpSourceVersion(ef.tchpAvailable() ? ef.tchpSourceVersion() : null);

            target.setFeatureCompleteness(ef.featureCompleteness().trim().toUpperCase(Locale.ROOT));
            target.setProvenance(ef.provenance() != null ? ef.provenance() : Map.of());
            target.setGeneratedAtUtc(now);

            toSave.add(target);
            if (existing != null) {
                updated++;
            } else {
                inserted++;
            }

            if (toSave.size() >= BATCH_SIZE) {
                featureRepository.saveAll(toSave);
                toSave.clear();
            }
        }

        if (!toSave.isEmpty()) {
            featureRepository.saveAll(toSave);
        }

        return new PersistenceSummary(inserted, updated, rejected);
    }

    private static void validateExtractedFeature(
        ExtractedFeature ef,
        Observation obs,
        boolean historicalAsOfMode,
        boolean allowSynthetic
    ) {
        if (!allowSynthetic && ef.isSynthetic()) {
            throw new IllegalArgumentException("Synthetic environmental feature rejected when allow_synthetic is false.");
        }
        String sstQual = ef.sstQuality() != null ? ef.sstQuality().trim().toUpperCase(Locale.ROOT) : "";
        String tchpQual = ef.tchpQuality() != null ? ef.tchpQuality().trim().toUpperCase(Locale.ROOT) : "";
        String comp = ef.featureCompleteness() != null ? ef.featureCompleteness().trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_QUALITIES.contains(sstQual) || !VALID_QUALITIES.contains(tchpQual)) {
            throw new IllegalArgumentException("Invalid quality code in extracted environmental feature.");
        }
        if (!VALID_COMPLETENESS.contains(comp)) {
            throw new IllegalArgumentException("Invalid feature_completeness code: " + ef.featureCompleteness());
        }
        if (ef.sstAvailable()) {
            if (ef.sstC() == null || !Double.isFinite(ef.sstC()) || ef.sstC() < -2.0 || ef.sstC() > 42.0) {
                throw new IllegalArgumentException("Invalid or out-of-bounds SST value: " + ef.sstC());
            }
            Instant sstTime = parseInstant(ef.sstEnvValidTimeUtc());
            if (historicalAsOfMode && sstTime != null && sstTime.isAfter(obs.getTimestampUtc())) {
                throw new IllegalArgumentException("Historical-as-of violation: future SST timestamp rejected.");
            }
        }
        if (ef.tchpAvailable()) {
            if (ef.tchpKjCm2() == null || !Double.isFinite(ef.tchpKjCm2()) || ef.tchpKjCm2() < 0.0 || ef.tchpKjCm2() > 350.0) {
                throw new IllegalArgumentException("Invalid or out-of-bounds TCHP value: " + ef.tchpKjCm2());
            }
            Instant tchpTime = parseInstant(ef.tchpEnvValidTimeUtc());
            if (historicalAsOfMode && tchpTime != null && tchpTime.isAfter(obs.getTimestampUtc())) {
                throw new IllegalArgumentException("Historical-as-of violation: future TCHP timestamp rejected.");
            }
        }
    }

    private static Instant parseInstant(String iso) {
        return (iso != null && !iso.isBlank()) ? Instant.parse(iso.trim()) : null;
    }

    private static String defaultStr(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value.trim().toUpperCase(Locale.ROOT) : fallback;
    }
}
