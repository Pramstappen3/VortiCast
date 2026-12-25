package com.vorticast.controller;

import com.vorticast.dto.response.ObservationListResponse;
import com.vorticast.dto.response.ObservationResponse;
import com.vorticast.dto.response.PredictionHistoryResponse;
import com.vorticast.dto.response.PredictionResponseDto;
import com.vorticast.dto.response.StormAnalyticsResponse;
import com.vorticast.dto.response.StormListResponse;
import com.vorticast.dto.response.StormResponse;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Prediction;
import com.vorticast.entity.Storm;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.repository.StormPeak;
import com.vorticast.repository.StormRepository;
import com.vorticast.service.PredictionIntelligenceService;
import com.vorticast.service.StormAnalysisService;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/storms")
public class StormController {

    private final StormRepository stormRepository;
    private final ObservationRepository observationRepository;
    private final PredictionRepository predictionRepository;
    private final StormAnalysisService stormAnalysisService;
    private final PredictionIntelligenceService intelligenceService;

    public StormController(
        StormRepository stormRepository,
        ObservationRepository observationRepository,
        PredictionRepository predictionRepository,
        StormAnalysisService stormAnalysisService,
        PredictionIntelligenceService intelligenceService
    ) {
        this.stormRepository = stormRepository;
        this.observationRepository = observationRepository;
        this.predictionRepository = predictionRepository;
        this.stormAnalysisService = stormAnalysisService;
        this.intelligenceService = intelligenceService;
    }

    @GetMapping
    public StormListResponse listStorms(
        @RequestParam(required = false) String basin,
        @RequestParam(required = false) String search,
        @RequestParam(required = false) Integer year,
        @RequestParam(defaultValue = "false") boolean latest,
        @RequestParam(defaultValue = "0") int skip,
        @RequestParam(defaultValue = "50") int limit
    ) {
        int page = Math.max(0, skip / Math.max(1, limit));
        PageRequest pageable = PageRequest.of(page, Math.min(200, Math.max(1, limit)));
        String cleanBasin = (basin != null && !basin.isBlank()) ? basin.trim() : null;
        String cleanSearch = (search != null && !search.isBlank()) ? search.trim() : null;
        Instant yearStart = null;
        Instant yearEnd = null;
        if (year != null && year >= 1800 && year <= 2200) {
            yearStart = ZonedDateTime.of(year, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant();
            yearEnd = ZonedDateTime.of(year + 1, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant();
        }
        boolean hasFilters = latest || cleanBasin != null || cleanSearch != null || (yearStart != null && yearEnd != null);
        Page<Storm> stormPage;
        PageRequest sortedPageable = PageRequest.of(
            pageable.getPageNumber(),
            pageable.getPageSize(),
            // By default the storm added last comes first; with `latest`, the one that was observed last
            latest ? Sort.by(Sort.Order.desc("endTime"), Sort.Order.desc("id")) : Sort.by(Sort.Order.desc("id"))
        );
        if (!hasFilters) {
            stormPage = stormRepository.findAll(sortedPageable);
        } else {
            Specification<Storm> spec = buildStormSpecification(cleanBasin, cleanSearch, yearStart, yearEnd, latest);
            stormPage = stormRepository.findAll(spec, sortedPageable);
        }

        return new StormListResponse(
            stormPage.getTotalElements(),
            withPeaks(stormPage.getContent())
        );
    }

    private List<StormResponse> withPeaks(List<Storm> storms) {
        if (storms.isEmpty()) {
            return List.of();
        }
        Map<Integer, StormPeak> peaks = observationRepository.findPeaks(storms.stream().map(Storm::getId).toList())
            .stream()
            .collect(Collectors.toMap(StormPeak::stormId, Function.identity()));
        return storms.stream().map(s -> StormResponse.from(s, peaks.get(s.getId()))).toList();
    }

    private static Specification<Storm> buildStormSpecification(
        String basin,
        String search,
        Instant yearStart,
        Instant yearEnd,
        boolean onlyWithPositions
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (basin != null) {
                predicates.add(cb.equal(root.get("basin"), basin));
            }
            if (search != null) {
                String pattern = "%" + search.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                    cb.like(cb.lower(cb.coalesce(root.get("name"), "")), pattern),
                    cb.like(cb.lower(root.get("externalId")), pattern)
                ));
            }
            if (yearStart != null && yearEnd != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("startTime"), yearStart));
                predicates.add(cb.lessThan(root.get("startTime"), yearEnd));
            }
            if (onlyWithPositions) {
                predicates.add(cb.isNotNull(root.get("endTime")));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    @GetMapping("/{stormId}")
    public StormResponse getStorm(@PathVariable Integer stormId) {
        Storm storm = stormRepository.findById(Objects.requireNonNull(stormId))
            .orElseThrow(() -> new ResourceNotFoundException("Storm", stormId));
        return withPeaks(List.of(storm)).getFirst();
    }

    @GetMapping("/{stormId}/observations")
    public ObservationListResponse getStormObservations(
        @PathVariable Integer stormId,
        @RequestParam(defaultValue = "0") int skip,
        @RequestParam(defaultValue = "500") int limit
    ) {
        if (!stormRepository.existsById(Objects.requireNonNull(stormId))) {
            throw new ResourceNotFoundException("Storm", stormId);
        }
        List<Observation> allObs = observationRepository.findByStormIdOrderByTimestampUtcAsc(stormId);
        List<ObservationResponse> sliced = allObs.stream()
            .skip(Math.max(0, skip))
            .limit(Math.min(2000, Math.max(1, limit)))
            .map(ObservationResponse::from)
            .toList();
        return new ObservationListResponse(allObs.size(), stormId, sliced);
    }

    @GetMapping("/{stormId}/predictions/latest")
    public PredictionResponseDto getLatestPrediction(
        @PathVariable Integer stormId,
        @RequestParam(name = "forecast_horizon_hours", required = false) Integer forecastHorizonHours
    ) {
        if (!stormRepository.existsById(Objects.requireNonNull(stormId))) {
            throw new ResourceNotFoundException("Storm", stormId);
        }
        Prediction pred = (forecastHorizonHours != null
            ? predictionRepository.findFirstByStormIdAndForecastHorizonHoursOrderByCreatedAtDesc(stormId, forecastHorizonHours)
            : predictionRepository.findFirstByStormIdOrderByCreatedAtDesc(stormId))
            .orElseThrow(() -> new ResourceNotFoundException("Prediction for storm " + stormId, "latest"));
        return intelligenceService.toDtoWithIntelligence(pred);
    }

    @GetMapping("/{stormId}/predictions/history")
    public PredictionHistoryResponse getPredictionHistory(
        @PathVariable Integer stormId,
        @RequestParam(name = "forecast_horizon_hours", required = false) Integer forecastHorizonHours,
        @RequestParam(defaultValue = "50") int limit
    ) {
        if (!stormRepository.existsById(Objects.requireNonNull(stormId))) {
            throw new ResourceNotFoundException("Storm", stormId);
        }
        List<Prediction> preds = predictionRepository.findByStormIdOrderByCreatedAtAsc(stormId).stream()
            .filter(p -> forecastHorizonHours == null || p.getForecastHorizonHours().equals(forecastHorizonHours))
            .limit(Math.min(100, Math.max(1, limit)))
            .toList();
        return new PredictionHistoryResponse(
            stormId,
            preds.size(),
            preds.stream().map(p -> intelligenceService.toDtoWithIntelligence(p)).toList()
        );
    }

    @GetMapping("/{stormId}/analytics")
    public StormAnalyticsResponse getStormAnalytics(@PathVariable Integer stormId) {
        return stormAnalysisService.getStormAnalytics(stormId);
    }
}

