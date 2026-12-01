package com.vorticast.service;

import com.vorticast.entity.Storm;
import com.vorticast.entity.StormEnvironmentalFeatureRun;
import com.vorticast.repository.StormEnvironmentalFeatureRunRepository;
import com.vorticast.repository.StormRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EnvironmentalFeatureAuditService {

    private static final int MAX_ERROR_LEN = 500;

    private final StormEnvironmentalFeatureRunRepository runRepository;
    private final StormRepository stormRepository;

    public EnvironmentalFeatureAuditService(
        StormEnvironmentalFeatureRunRepository runRepository,
        StormRepository stormRepository
    ) {
        this.runRepository = runRepository;
        this.stormRepository = stormRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Integer startRun(
        Integer stormId,
        String featureVersion,
        boolean historicalAsOfMode,
        boolean allowSynthetic,
        Map<String, Object> metadata
    ) {
        Storm storm = stormRepository.getReferenceById(Objects.requireNonNull(stormId));
        StormEnvironmentalFeatureRun run = new StormEnvironmentalFeatureRun();
        run.setStorm(storm);
        run.setFeatureVersion(featureVersion);
        run.setHistoricalAsOfMode(historicalAsOfMode);
        run.setAllowSynthetic(allowSynthetic);
        run.setStatus("RUNNING");
        run.setMetadata(metadata != null ? metadata : Map.of());
        return runRepository.save(run).getId();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markCompleted(
        Integer runId,
        int evaluated,
        int inserted,
        int updated,
        int rejected,
        Map<String, Object> metadataUpdates
    ) {
        StormEnvironmentalFeatureRun run = runRepository.findById(Objects.requireNonNull(runId)).orElse(null);
        if (run == null) return;
        run.setStatus("COMPLETED");
        run.setCompletedAtUtc(Instant.now());
        run.setObservationsEvaluated(evaluated);
        run.setFeaturesInserted(inserted);
        run.setFeaturesUpdated(updated);
        run.setFeaturesRejected(rejected);
        if (metadataUpdates != null && !metadataUpdates.isEmpty()) {
            run.setMetadata(metadataUpdates);
        }
        runRepository.save(run);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(Integer runId, String rawError) {
        StormEnvironmentalFeatureRun run = runRepository.findById(Objects.requireNonNull(runId)).orElse(null);
        if (run == null) return;
        run.setStatus("FAILED");
        run.setCompletedAtUtc(Instant.now());
        run.setErrorSummary(sanitizeError(rawError));
        runRepository.save(run);
    }

    private static String sanitizeError(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Environmental feature generation failed.";
        }
        String singleLine = raw.replaceAll("[\\r\\n\\t]+", " ").trim();
        return singleLine.length() > MAX_ERROR_LEN
            ? singleLine.substring(0, MAX_ERROR_LEN) + "..."
            : singleLine;
    }
}
