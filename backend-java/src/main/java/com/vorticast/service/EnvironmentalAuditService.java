package com.vorticast.service;

import com.vorticast.entity.EnvironmentalDataset;
import com.vorticast.entity.EnvironmentalIngestionRun;
import com.vorticast.repository.EnvironmentalDatasetRepository;
import com.vorticast.repository.EnvironmentalIngestionRunRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EnvironmentalAuditService {

    private static final int MAX_ERROR_LEN = 500;

    private final EnvironmentalIngestionRunRepository runRepository;
    private final EnvironmentalDatasetRepository datasetRepository;

    public EnvironmentalAuditService(
        EnvironmentalIngestionRunRepository runRepository,
        EnvironmentalDatasetRepository datasetRepository
    ) {
        this.runRepository = runRepository;
        this.datasetRepository = datasetRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Integer startRun(String datasetKey, String sourceName, Map<String, Object> metadata) {
        EnvironmentalIngestionRun run = new EnvironmentalIngestionRun();
        run.setDatasetKey(datasetKey);
        run.setSourceName(sourceName);
        run.setStatus("RUNNING");
        run.setMetadata(metadata != null ? metadata : Map.of());
        return runRepository.save(run).getId();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markCompleted(
        Integer runId,
        Integer datasetId,
        int inserted,
        int updated,
        int rejected,
        Map<String, Object> metadataUpdates
    ) {
        EnvironmentalIngestionRun run = runRepository.findById(Objects.requireNonNull(runId)).orElse(null);
        if (run == null) return;
        if (datasetId != null) {
            EnvironmentalDataset dataset = datasetRepository.findById(datasetId).orElse(null);
            run.setDataset(dataset);
        }
        run.setStatus("COMPLETED");
        run.setCompletedAtUtc(Instant.now());
        run.setRecordsInserted(inserted);
        run.setRecordsUpdated(updated);
        run.setRecordsRejected(rejected);
        if (metadataUpdates != null && !metadataUpdates.isEmpty()) {
            run.setMetadata(metadataUpdates);
        }
        runRepository.save(run);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(Integer runId, String rawError) {
        EnvironmentalIngestionRun run = runRepository.findById(Objects.requireNonNull(runId)).orElse(null);
        if (run == null) return;
        run.setStatus("FAILED");
        run.setCompletedAtUtc(Instant.now());
        run.setErrorSummary(sanitizeError(rawError));
        runRepository.save(run);
    }

    private static String sanitizeError(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Environmental ingestion failed.";
        }
        String singleLine = raw.replaceAll("[\\r\\n\\t]+", " ").trim();
        return singleLine.length() > MAX_ERROR_LEN
            ? singleLine.substring(0, MAX_ERROR_LEN) + "..."
            : singleLine;
    }
}
