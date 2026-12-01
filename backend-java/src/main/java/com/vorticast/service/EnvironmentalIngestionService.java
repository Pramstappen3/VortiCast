package com.vorticast.service;

import com.vorticast.dto.request.EnvironmentalIngestionRequest;
import com.vorticast.dto.response.EnvironmentalDatasetResponse;
import com.vorticast.dto.response.EnvironmentalIngestionResultResponse;
import com.vorticast.dto.response.EnvironmentalIngestionRunResponse;
import com.vorticast.entity.EnvironmentalDataset;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.EnvironmentalDatasetRepository;
import com.vorticast.repository.EnvironmentalIngestionRunRepository;
import com.vorticast.repository.EnvironmentalObservationRepository;
import com.vorticast.service.EnvironmentalPersistenceService.PersistenceResult;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EnvironmentalIngestionService {

    private final EnvironmentalDatasetRepository datasetRepository;
    private final EnvironmentalIngestionRunRepository runRepository;
    private final EnvironmentalObservationRepository observationRepository;
    private final EnvironmentalAuditService auditService;
    private final EnvironmentalPersistenceService persistenceService;

    public EnvironmentalIngestionService(
        EnvironmentalDatasetRepository datasetRepository,
        EnvironmentalIngestionRunRepository runRepository,
        EnvironmentalObservationRepository observationRepository,
        EnvironmentalAuditService auditService,
        EnvironmentalPersistenceService persistenceService
    ) {
        this.datasetRepository = datasetRepository;
        this.runRepository = runRepository;
        this.observationRepository = observationRepository;
        this.auditService = auditService;
        this.persistenceService = persistenceService;
    }

    /**
     * Orchestrates ingestion: audit run lifecycle executes in REQUIRES_NEW transactions
     * while dataset and observation persistence executes in its own atomic transaction.
     */
    public EnvironmentalIngestionResultResponse ingest(EnvironmentalIngestionRequest request) {
        persistenceService.validateRequestMetadata(request);

        Map<String, Object> baseMeta = request.metadata() != null
            ? new LinkedHashMap<>(request.metadata())
            : new LinkedHashMap<>();
        Integer runId = auditService.startRun(
            request.datasetKey().trim(),
            request.sourceName().trim(),
            baseMeta
        );

        try {
            PersistenceResult result = persistenceService.persistBatch(request);
            if (!result.unknownStormIds().isEmpty()) {
                baseMeta.put("unknown_storm_external_ids", new ArrayList<>(result.unknownStormIds()));
                baseMeta.put(
                    "storm_association_warning",
                    "Accepted grid observations with storm=null for unknown storm_external_id values."
                );
            }
            auditService.markCompleted(
                runId,
                result.datasetId(),
                result.inserted(),
                result.updated(),
                result.rejected(),
                baseMeta
            );
            return new EnvironmentalIngestionResultResponse(
                runId,
                result.datasetId(),
                result.datasetKey(),
                "COMPLETED",
                result.inserted(),
                result.updated(),
                result.rejected(),
                Instant.now()
            );
        } catch (RuntimeException ex) {
            auditService.markFailed(runId, ex.getClass().getSimpleName() + ": " + ex.getMessage());
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public Page<EnvironmentalDatasetResponse> listDatasets(
        String datasetType,
        String dataCategory,
        Boolean isSynthetic,
        int page,
        int size
    ) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)));
        String cleanType = (datasetType != null && !datasetType.isBlank()) ? datasetType.trim().toUpperCase(Locale.ROOT) : null;
        String cleanCat = (dataCategory != null && !dataCategory.isBlank()) ? dataCategory.trim().toUpperCase(Locale.ROOT) : null;

        Specification<EnvironmentalDataset> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (cleanType != null) {
                predicates.add(cb.equal(root.get("datasetType"), cleanType));
            }
            if (cleanCat != null) {
                predicates.add(cb.equal(root.get("dataCategory"), cleanCat));
            }
            if (isSynthetic != null) {
                predicates.add(cb.equal(root.get("isSynthetic"), isSynthetic));
            }
            return predicates.isEmpty() ? cb.conjunction() : cb.and(predicates.toArray(Predicate[]::new));
        };

        return datasetRepository.findAll(spec, pageable).map(EnvironmentalDatasetResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<Map<String, Object>> getDatasetObservations(String datasetKey, int page, int size) {
        EnvironmentalDataset dataset = datasetRepository.findByDatasetKey(datasetKey)
            .orElseThrow(() -> new ResourceNotFoundException("EnvironmentalDataset", datasetKey));
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(500, Math.max(1, size)));
        return observationRepository.findByDatasetIdOrderByValidTimeUtcAsc(dataset.getId(), pageable)
            .map(obs -> Map.<String, Object>of(
                "id", obs.getId(),
                "valid_time_utc", obs.getValidTimeUtc(),
                "latitude", obs.getLatitude(),
                "longitude", obs.getLongitude(),
                "value", obs.getValue(),
                "units", obs.getUnits(),
                "quality_flag", obs.getQualityFlag() != null ? obs.getQualityFlag() : ""
            ));
    }

    @Transactional(readOnly = true)
    public Page<EnvironmentalIngestionRunResponse> listRuns(int page, int size) {
        return runRepository
            .findAllByOrderByStartedAtUtcDesc(PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size))))
            .map(EnvironmentalIngestionRunResponse::from);
    }
}
