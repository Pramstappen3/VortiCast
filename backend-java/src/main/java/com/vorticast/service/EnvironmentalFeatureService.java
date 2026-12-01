package com.vorticast.service;

import com.vorticast.client.MlServiceClient;
import com.vorticast.dto.ml.MlEnvFeatureRequest;
import com.vorticast.dto.ml.MlEnvFeatureRequest.LinkInput;
import com.vorticast.dto.ml.MlEnvFeatureRequest.ObservationInput;
import com.vorticast.dto.ml.MlEnvFeatureResponse;
import com.vorticast.dto.request.StormEnvironmentalFeatureRequest;
import com.vorticast.dto.response.StormEnvironmentalFeatureGenerationResultResponse;
import com.vorticast.dto.response.StormEnvironmentalFeatureResponse;
import com.vorticast.dto.response.StormEnvironmentalFeatureRunResponse;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
import com.vorticast.entity.StormEnvironmentalFeature;
import com.vorticast.entity.StormEnvironmentalLink;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.StormEnvironmentalFeatureRepository;
import com.vorticast.repository.StormEnvironmentalFeatureRunRepository;
import com.vorticast.repository.StormEnvironmentalLinkRepository;
import com.vorticast.repository.StormRepository;
import com.vorticast.service.EnvironmentalFeaturePersistenceService.PersistenceSummary;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EnvironmentalFeatureService {

    static final String DEFAULT_FEATURE_VERSION = "1.0.0";

    private final StormRepository stormRepository;
    private final ObservationRepository observationRepository;
    private final StormEnvironmentalLinkRepository linkRepository;
    private final StormEnvironmentalFeatureRepository featureRepository;
    private final StormEnvironmentalFeatureRunRepository runRepository;
    private final MlServiceClient mlServiceClient;
    private final EnvironmentalFeatureAuditService auditService;
    private final EnvironmentalFeaturePersistenceService persistenceService;

    public EnvironmentalFeatureService(
        StormRepository stormRepository,
        ObservationRepository observationRepository,
        StormEnvironmentalLinkRepository linkRepository,
        StormEnvironmentalFeatureRepository featureRepository,
        StormEnvironmentalFeatureRunRepository runRepository,
        MlServiceClient mlServiceClient,
        EnvironmentalFeatureAuditService auditService,
        EnvironmentalFeaturePersistenceService persistenceService
    ) {
        this.stormRepository = stormRepository;
        this.observationRepository = observationRepository;
        this.linkRepository = linkRepository;
        this.featureRepository = featureRepository;
        this.runRepository = runRepository;
        this.mlServiceClient = mlServiceClient;
        this.auditService = auditService;
        this.persistenceService = persistenceService;
    }

    public StormEnvironmentalFeatureGenerationResultResponse generateFeatures(
        Integer stormId,
        StormEnvironmentalFeatureRequest rawRequest
    ) {
        Integer safeStormId = Objects.requireNonNull(stormId);
        Storm storm = stormRepository.findById(safeStormId)
            .orElseThrow(() -> new ResourceNotFoundException("Storm", safeStormId));

        String featureVersion = (rawRequest != null && rawRequest.featureVersion() != null && !rawRequest.featureVersion().isBlank())
            ? rawRequest.featureVersion().trim()
            : DEFAULT_FEATURE_VERSION;
        boolean historicalAsOf = rawRequest == null || rawRequest.historicalAsOfMode() == null || rawRequest.historicalAsOfMode();
        boolean allowSynthetic = rawRequest != null && Boolean.TRUE.equals(rawRequest.allowSynthetic());

        Map<String, Object> baseMeta = new LinkedHashMap<>();
        baseMeta.put("storm_external_id", storm.getExternalId());
        baseMeta.put("feature_version", featureVersion);
        baseMeta.put("historical_as_of_mode", historicalAsOf);
        baseMeta.put("allow_synthetic", allowSynthetic);

        Integer runId = auditService.startRun(safeStormId, featureVersion, historicalAsOf, allowSynthetic, baseMeta);

        try {
            List<Observation> stormObs = observationRepository.findByStormIdOrderByTimestampUtcAsc(safeStormId);
            List<StormEnvironmentalLink> links = allowSynthetic
                ? linkRepository.findByStormId(safeStormId)
                : linkRepository.findByStormIdAndIsSyntheticFalse(safeStormId);

            Map<Integer, List<LinkInput>> linksByObsId = new LinkedHashMap<>();
            for (StormEnvironmentalLink l : links) {
                if (!allowSynthetic && Boolean.TRUE.equals(l.getIsSynthetic())) {
                    continue;
                }
                // Enforce historical-as-of filtering in Java before sending to Python
                if (historicalAsOf && l.getEnvValidTimeUtc() != null
                    && l.getEnvValidTimeUtc().isAfter(l.getStormObservation().getTimestampUtc())) {
                    continue;
                }
                linksByObsId
                    .computeIfAbsent(l.getStormObservation().getId(), k -> new ArrayList<>())
                    .add(new LinkInput(
                        l.getId(),
                        l.getDataset().getId(),
                        l.getDataset().getDatasetKey(),
                        l.getDatasetType(),
                        l.getDataset().getSourceName(),
                        l.getDataset().getSourceVersion(),
                        l.getMatchedValue(),
                        l.getUnits(),
                        l.getSpatialMethod(),
                        l.getTemporalMethod(),
                        l.getMatchQuality(),
                        l.getSpatialDistanceKm(),
                        l.getTemporalOffsetHours(),
                        l.getEnvValidTimeUtc(),
                        Boolean.TRUE.equals(l.getIsSynthetic())
                    ));
            }

            List<ObservationInput> obsInputs = new ArrayList<>(stormObs.size());
            for (Observation obs : stormObs) {
                obsInputs.add(new ObservationInput(
                    obs.getId(),
                    obs.getTimestampUtc(),
                    linksByObsId.getOrDefault(obs.getId(), List.of())
                ));
            }

            MlEnvFeatureResponse mlResponse = mlServiceClient.extractEnvironmentalFeatures(
                new MlEnvFeatureRequest(featureVersion, historicalAsOf, allowSynthetic, obsInputs)
            );

            PersistenceSummary summary = persistenceService.persistFeatures(
                storm, runId, stormObs, mlResponse, featureVersion, historicalAsOf, allowSynthetic
            );

            baseMeta.put("complete_count", mlResponse.completeCount());
            baseMeta.put("partial_count", mlResponse.partialCount());
            baseMeta.put("unavailable_count", mlResponse.unavailableCount());
            baseMeta.put("future_observations_rejected", mlResponse.futureObservationsRejected());

            auditService.markCompleted(
                runId,
                mlResponse.observationsEvaluated(),
                summary.inserted(),
                summary.updated(),
                summary.rejected(),
                baseMeta
            );

            return new StormEnvironmentalFeatureGenerationResultResponse(
                runId,
                storm.getId(),
                storm.getExternalId(),
                featureVersion,
                historicalAsOf,
                allowSynthetic,
                "COMPLETED",
                mlResponse.observationsEvaluated(),
                summary.inserted(),
                summary.updated(),
                summary.rejected(),
                mlResponse.completeCount(),
                mlResponse.partialCount(),
                mlResponse.unavailableCount(),
                mlResponse.futureObservationsRejected(),
                Instant.now()
            );
        } catch (RuntimeException ex) {
            auditService.markFailed(runId, ex.getMessage());
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public Page<StormEnvironmentalFeatureResponse> getStormFeatures(
        Integer stormId,
        Boolean historicalAsOfMode,
        String completeness,
        int page,
        int size
    ) {
        Integer safeStormId = Objects.requireNonNull(stormId);
        if (!stormRepository.existsById(safeStormId)) {
            throw new ResourceNotFoundException("Storm", safeStormId);
        }

        PageRequest pageable = PageRequest.of(
            Math.max(0, page),
            Math.min(500, Math.max(1, size)),
            Sort.by(Sort.Order.asc("stormObservation.timestampUtc"), Sort.Order.asc("id"))
        );

        Specification<StormEnvironmentalFeature> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("storm").get("id"), safeStormId));
            // Public retrieval never exposes synthetic features
            predicates.add(cb.isFalse(root.get("isSynthetic")));
            if (historicalAsOfMode != null) {
                predicates.add(cb.equal(root.get("historicalAsOfMode"), historicalAsOfMode));
            }
            if (completeness != null && !completeness.isBlank()) {
                predicates.add(cb.equal(root.get("featureCompleteness"), completeness.trim().toUpperCase(Locale.ROOT)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return featureRepository.findAll(spec, pageable).map(StormEnvironmentalFeatureResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<StormEnvironmentalFeatureRunResponse> listFeatureRuns(Integer stormId, int page, int size) {
        Integer safeStormId = Objects.requireNonNull(stormId);
        if (!stormRepository.existsById(safeStormId)) {
            throw new ResourceNotFoundException("Storm", safeStormId);
        }
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)));
        return runRepository.findByStormIdOrderByStartedAtUtcDesc(safeStormId, pageable)
            .map(StormEnvironmentalFeatureRunResponse::from);
    }
}
