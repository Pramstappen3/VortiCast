package com.vorticast.service;

import com.vorticast.dto.response.CycloneEnvironmentalAnalyticsResponse;
import com.vorticast.dto.response.CycloneEnvironmentalAnalyticsResponse.CycloneVariableSummary;
import com.vorticast.dto.response.EnvironmentalAnalyticsOverviewResponse;
import com.vorticast.dto.response.EnvironmentalDatasetCoverageResponse;
import com.vorticast.dto.response.EnvironmentalDatasetCoverageResponse.DatasetCoverageItem;
import com.vorticast.dto.response.EnvironmentalFeatureQualityResponse;
import com.vorticast.dto.response.EnvironmentalGenerationHistoryResponse;
import com.vorticast.dto.response.EnvironmentalGenerationHistoryResponse.GenerationHistoryItem;
import com.vorticast.dto.response.EnvironmentalVariableAnalyticsResponse;
import com.vorticast.dto.response.EnvironmentalVariableAnalyticsResponse.DatasetVariableComparison;
import com.vorticast.dto.response.EnvironmentalVariableAnalyticsResponse.TimePeriodBucket;
import com.vorticast.dto.response.EnvironmentalVariableAnalyticsResponse.VariableSummary;
import com.vorticast.entity.EnvironmentalDataset;
import com.vorticast.entity.EnvironmentalIngestionRun;
import com.vorticast.entity.EnvironmentalObservation;
import com.vorticast.entity.Storm;
import com.vorticast.entity.StormEnvironmentalFeature;
import com.vorticast.entity.StormEnvironmentalFeatureRun;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.EnvironmentalDatasetRepository;
import com.vorticast.repository.EnvironmentalIngestionRunRepository;
import com.vorticast.repository.EnvironmentalObservationRepository;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.StormEnvironmentalFeatureRepository;
import com.vorticast.repository.StormEnvironmentalFeatureRunRepository;
import com.vorticast.repository.StormRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.DoubleSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class EnvironmentalAnalyticsService {

    private static final DateTimeFormatter MONTH_FMT =
        DateTimeFormatter.ofPattern("yyyy-MM").withZone(ZoneOffset.UTC);

    private static final List<String> LIMITATIONS = List.of(
        "Public analytics exclude synthetic test datasets and synthetic features by default (include_synthetic=false).",
        "Missing or unavailable environmental measurements are preserved as null and never substituted with zero.",
        "Statistics reflect only the stored PostgreSQL records and do not represent long-term climatological baselines."
    );

    private final EnvironmentalDatasetRepository datasetRepository;
    private final EnvironmentalIngestionRunRepository ingestionRunRepository;
    private final EnvironmentalObservationRepository envObservationRepository;
    private final StormEnvironmentalFeatureRepository featureRepository;
    private final StormEnvironmentalFeatureRunRepository featureRunRepository;
    private final StormRepository stormRepository;
    private final ObservationRepository observationRepository;

    public EnvironmentalAnalyticsService(
        EnvironmentalDatasetRepository datasetRepository,
        EnvironmentalIngestionRunRepository ingestionRunRepository,
        EnvironmentalObservationRepository envObservationRepository,
        StormEnvironmentalFeatureRepository featureRepository,
        StormEnvironmentalFeatureRunRepository featureRunRepository,
        StormRepository stormRepository,
        ObservationRepository observationRepository
    ) {
        this.datasetRepository = datasetRepository;
        this.ingestionRunRepository = ingestionRunRepository;
        this.envObservationRepository = envObservationRepository;
        this.featureRepository = featureRepository;
        this.featureRunRepository = featureRunRepository;
        this.stormRepository = stormRepository;
        this.observationRepository = observationRepository;
    }

    public EnvironmentalAnalyticsOverviewResponse getOverview(boolean includeSynthetic) {
        List<EnvironmentalDataset> allDatasets = datasetRepository.findAll();
        long realDatasets = 0;
        long syntheticDatasets = 0;
        long realEnvObs = 0;
        long syntheticEnvObs = 0;

        for (EnvironmentalDataset ds : allDatasets) {
            long obsCount = envObservationRepository.countByDatasetId(ds.getId());
            if (Boolean.TRUE.equals(ds.getIsSynthetic())) {
                syntheticDatasets++;
                syntheticEnvObs += obsCount;
            } else {
                realDatasets++;
                realEnvObs += obsCount;
            }
        }

        List<StormEnvironmentalFeature> allFeatures = featureRepository.findAll();
        long realFeatures = 0;
        long syntheticFeatures = 0;
        for (StormEnvironmentalFeature f : allFeatures) {
            if (Boolean.TRUE.equals(f.getIsSynthetic())) {
                syntheticFeatures++;
            } else {
                realFeatures++;
            }
        }

        List<EnvironmentalIngestionRun> ingestionRuns = ingestionRunRepository.findAll();
        long successfulIngest = 0;
        long failedIngest = 0;
        Instant latestIngest = null;
        for (EnvironmentalIngestionRun run : ingestionRuns) {
            if ("COMPLETED".equalsIgnoreCase(run.getStatus())) {
                successfulIngest++;
            } else if ("FAILED".equalsIgnoreCase(run.getStatus())) {
                failedIngest++;
            }
            Instant ref = run.getCompletedAtUtc() != null ? run.getCompletedAtUtc() : run.getStartedAtUtc();
            if (ref != null && (latestIngest == null || ref.isAfter(latestIngest))) {
                latestIngest = ref;
            }
        }

        List<StormEnvironmentalFeatureRun> featureRuns = featureRunRepository.findAll();
        long totalFeatureRuns = 0;
        long completedFeatureRuns = 0;
        long failedFeatureRuns = 0;
        Instant latestFeatureGen = null;
        for (StormEnvironmentalFeatureRun run : featureRuns) {
            if (!includeSynthetic && Boolean.TRUE.equals(run.getAllowSynthetic())) {
                continue;
            }
            totalFeatureRuns++;
            if ("COMPLETED".equalsIgnoreCase(run.getStatus())) {
                completedFeatureRuns++;
            } else if ("FAILED".equalsIgnoreCase(run.getStatus())) {
                failedFeatureRuns++;
            }
            Instant ref = run.getCompletedAtUtc() != null ? run.getCompletedAtUtc() : run.getStartedAtUtc();
            if (ref != null && (latestFeatureGen == null || ref.isAfter(latestFeatureGen))) {
                latestFeatureGen = ref;
            }
        }

        long totalDatasets = includeSynthetic ? (realDatasets + syntheticDatasets) : realDatasets;
        long totalEnvObs = includeSynthetic ? (realEnvObs + syntheticEnvObs) : realEnvObs;
        long totalFeatures = includeSynthetic ? (realFeatures + syntheticFeatures) : realFeatures;

        return new EnvironmentalAnalyticsOverviewResponse(
            totalDatasets,
            realDatasets,
            syntheticDatasets,
            totalEnvObs,
            realEnvObs,
            syntheticEnvObs,
            totalFeatures,
            realFeatures,
            syntheticFeatures,
            totalFeatureRuns,
            completedFeatureRuns,
            failedFeatureRuns,
            ingestionRuns.size(),
            successfulIngest,
            failedIngest,
            latestIngest,
            latestFeatureGen,
            includeSynthetic,
            LIMITATIONS
        );
    }

    public EnvironmentalDatasetCoverageResponse getDatasetCoverage(
        boolean includeSynthetic,
        String datasetType,
        int page,
        int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(200, Math.max(1, size));
        PageRequest pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Order.asc("id")));

        Specification<EnvironmentalDataset> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!includeSynthetic) {
                predicates.add(cb.isFalse(root.get("isSynthetic")));
            }
            if (datasetType != null && !datasetType.isBlank()) {
                predicates.add(cb.equal(root.get("datasetType"), datasetType.trim().toUpperCase(Locale.ROOT)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<EnvironmentalDataset> dsPage = datasetRepository.findAll(spec, pageable);
        List<DatasetCoverageItem> items = dsPage.getContent().stream()
            .map(d -> new DatasetCoverageItem(
                d.getId(),
                d.getDatasetKey(),
                d.getDatasetType(),
                d.getDataCategory(),
                d.getSourceName(),
                d.getSourceVersion(),
                d.getVariableName(),
                d.getUnits(),
                d.getGeographicCoverage(),
                d.getCoverageStartUtc(),
                d.getCoverageEndUtc(),
                d.getSpatialResolution(),
                d.getTemporalResolution(),
                envObservationRepository.countByDatasetId(d.getId()),
                Boolean.TRUE.equals(d.getIsSynthetic()),
                d.getChecksumSha256()
            ))
            .toList();

        return new EnvironmentalDatasetCoverageResponse(
            dsPage.getTotalElements(),
            dsPage.getNumber(),
            dsPage.getSize(),
            includeSynthetic,
            items,
            LIMITATIONS
        );
    }

    public EnvironmentalVariableAnalyticsResponse getVariableAnalytics(boolean includeSynthetic) {
        List<EnvironmentalDataset> datasets = datasetRepository.findAll().stream()
            .filter(d -> includeSynthetic || !Boolean.TRUE.equals(d.getIsSynthetic()))
            .toList();

        DoubleSummaryStatistics sstStats = new DoubleSummaryStatistics();
        DoubleSummaryStatistics tchpStats = new DoubleSummaryStatistics();
        TreeMap<String, DoubleSummaryStatistics> sstByMonth = new TreeMap<>();
        TreeMap<String, DoubleSummaryStatistics> tchpByMonth = new TreeMap<>();
        List<DatasetVariableComparison> comparisons = new ArrayList<>();

        for (EnvironmentalDataset ds : datasets) {
            List<EnvironmentalObservation> obsList = envObservationRepository
                .findByDatasetIdOrderByValidTimeUtcAsc(ds.getId(), PageRequest.of(0, 10000))
                .getContent();

            DoubleSummaryStatistics dsStats = new DoubleSummaryStatistics();
            String type = ds.getDatasetType() != null ? ds.getDatasetType().trim().toUpperCase(Locale.ROOT) : "";

            for (EnvironmentalObservation eo : obsList) {
                Double rawVal = eo.getValue();
                if (rawVal == null || !Double.isFinite(rawVal)) {
                    continue;
                }
                dsStats.accept(rawVal);

                String period = MONTH_FMT.format(eo.getValidTimeUtc());
                if ("SST".equals(type)) {
                    Double sstC = toCelsius(rawVal, eo.getUnits());
                    if (sstC != null) {
                        sstStats.accept(sstC);
                        sstByMonth.computeIfAbsent(period, k -> new DoubleSummaryStatistics()).accept(sstC);
                    }
                } else if ("TCHP".equals(type)) {
                    tchpStats.accept(rawVal);
                    tchpByMonth.computeIfAbsent(period, k -> new DoubleSummaryStatistics()).accept(rawVal);
                }
            }

            comparisons.add(new DatasetVariableComparison(
                ds.getDatasetKey(),
                ds.getDatasetType(),
                ds.getSourceName(),
                ds.getUnits(),
                Boolean.TRUE.equals(ds.getIsSynthetic()),
                dsStats.getCount(),
                dsStats.getCount() > 0 ? round2(dsStats.getMin()) : null,
                dsStats.getCount() > 0 ? round2(dsStats.getMax()) : null,
                dsStats.getCount() > 0 ? round2(dsStats.getAverage()) : null
            ));
        }

        // Derive unavailable feature counts from engineered features matching synthetic filter
        List<StormEnvironmentalFeature> features = featureRepository.findAll().stream()
            .filter(f -> includeSynthetic || !Boolean.TRUE.equals(f.getIsSynthetic()))
            .toList();
        long sstUnavailable = features.stream().filter(f -> !Boolean.TRUE.equals(f.getSstAvailable())).count();
        long tchpUnavailable = features.stream().filter(f -> !Boolean.TRUE.equals(f.getTchpAvailable())).count();

        TreeMap<String, Boolean> allMonths = new TreeMap<>();
        sstByMonth.keySet().forEach(m -> allMonths.put(m, Boolean.TRUE));
        tchpByMonth.keySet().forEach(m -> allMonths.put(m, Boolean.TRUE));

        List<TimePeriodBucket> timeBuckets = new ArrayList<>();
        for (String m : allMonths.keySet()) {
            DoubleSummaryStatistics s = sstByMonth.get(m);
            DoubleSummaryStatistics t = tchpByMonth.get(m);
            timeBuckets.add(new TimePeriodBucket(
                m,
                s != null ? s.getCount() : 0L,
                (s != null && s.getCount() > 0) ? round2(s.getAverage()) : null,
                t != null ? t.getCount() : 0L,
                (t != null && t.getCount() > 0) ? round2(t.getAverage()) : null
            ));
        }

        VariableSummary sstSummary = new VariableSummary(
            "SST",
            "degC",
            sstStats.getCount(),
            sstUnavailable,
            sstStats.getCount() > 0 ? round2(sstStats.getMin()) : null,
            sstStats.getCount() > 0 ? round2(sstStats.getMax()) : null,
            sstStats.getCount() > 0 ? round2(sstStats.getAverage()) : null
        );
        VariableSummary tchpSummary = new VariableSummary(
            "TCHP",
            "kJ/cm2",
            tchpStats.getCount(),
            tchpUnavailable,
            tchpStats.getCount() > 0 ? round2(tchpStats.getMin()) : null,
            tchpStats.getCount() > 0 ? round2(tchpStats.getMax()) : null,
            tchpStats.getCount() > 0 ? round2(tchpStats.getAverage()) : null
        );

        return new EnvironmentalVariableAnalyticsResponse(
            includeSynthetic,
            sstSummary,
            tchpSummary,
            timeBuckets,
            comparisons,
            LIMITATIONS
        );
    }

    public EnvironmentalFeatureQualityResponse getFeatureQuality(boolean includeSynthetic) {
        List<StormEnvironmentalFeature> allFeatures = featureRepository.findAll();
        long realCount = 0;
        long synthCount = 0;
        for (StormEnvironmentalFeature f : allFeatures) {
            if (Boolean.TRUE.equals(f.getIsSynthetic())) {
                synthCount++;
            } else {
                realCount++;
            }
        }

        List<StormEnvironmentalFeature> filtered = allFeatures.stream()
            .filter(f -> includeSynthetic || !Boolean.TRUE.equals(f.getIsSynthetic()))
            .toList();

        Map<String, Long> completeness = initCompletenessMap();
        Map<String, Long> sstQuality = initQualityMap();
        Map<String, Long> tchpQuality = initQualityMap();
        long historicalAsOfCount = 0;
        long nonHistoricalCount = 0;

        for (StormEnvironmentalFeature f : filtered) {
            increment(completeness, f.getFeatureCompleteness());
            increment(sstQuality, f.getSstQuality());
            increment(tchpQuality, f.getTchpQuality());
            if (Boolean.TRUE.equals(f.getHistoricalAsOfMode())) {
                historicalAsOfCount++;
            } else {
                nonHistoricalCount++;
            }
        }

        List<StormEnvironmentalFeatureRun> runs = featureRunRepository.findAll().stream()
            .filter(r -> includeSynthetic || !Boolean.TRUE.equals(r.getAllowSynthetic()))
            .toList();
        long completedRuns = runs.stream().filter(r -> "COMPLETED".equalsIgnoreCase(r.getStatus())).count();
        long failedRuns = runs.stream().filter(r -> "FAILED".equalsIgnoreCase(r.getStatus())).count();
        Double successRate = !runs.isEmpty() ? round4((double) completedRuns / runs.size()) : null;

        return new EnvironmentalFeatureQualityResponse(
            includeSynthetic,
            filtered.size(),
            completeness,
            sstQuality,
            tchpQuality,
            historicalAsOfCount,
            nonHistoricalCount,
            realCount,
            synthCount,
            runs.size(),
            completedRuns,
            failedRuns,
            successRate,
            LIMITATIONS
        );
    }

    public CycloneEnvironmentalAnalyticsResponse getCycloneAnalytics(
        Integer stormId,
        boolean includeSynthetic,
        Boolean historicalAsOfMode
    ) {
        Integer safeStormId = Objects.requireNonNull(stormId);
        Storm storm = stormRepository.findById(safeStormId)
            .orElseThrow(() -> new ResourceNotFoundException("Storm", safeStormId));

        long totalStormObs = observationRepository.countByStormId(safeStormId);
        List<StormEnvironmentalFeature> features = featureRepository.findByStormId(safeStormId).stream()
            .filter(f -> includeSynthetic || !Boolean.TRUE.equals(f.getIsSynthetic()))
            .filter(f -> historicalAsOfMode == null || Objects.equals(f.getHistoricalAsOfMode(), historicalAsOfMode))
            .toList();

        Map<String, Long> completeness = initCompletenessMap();
        Map<String, Long> sstQuality = initQualityMap();
        Map<String, Long> tchpQuality = initQualityMap();
        DoubleSummaryStatistics sstStats = new DoubleSummaryStatistics();
        DoubleSummaryStatistics tchpStats = new DoubleSummaryStatistics();
        long sstAvailable = 0;
        long sstUnavailable = 0;
        long tchpAvailable = 0;
        long tchpUnavailable = 0;
        long histCount = 0;
        long nonHistCount = 0;
        long usableRecords = 0;

        for (StormEnvironmentalFeature f : features) {
            increment(completeness, f.getFeatureCompleteness());
            increment(sstQuality, f.getSstQuality());
            increment(tchpQuality, f.getTchpQuality());
            if (Boolean.TRUE.equals(f.getHistoricalAsOfMode())) {
                histCount++;
            } else {
                nonHistCount++;
            }

            boolean hasAny = false;
            if (Boolean.TRUE.equals(f.getSstAvailable()) && f.getSstC() != null && Double.isFinite(f.getSstC())) {
                sstStats.accept(f.getSstC());
                sstAvailable++;
                hasAny = true;
            } else {
                sstUnavailable++;
            }
            if (Boolean.TRUE.equals(f.getTchpAvailable()) && f.getTchpKjCm2() != null && Double.isFinite(f.getTchpKjCm2())) {
                tchpStats.accept(f.getTchpKjCm2());
                tchpAvailable++;
                hasAny = true;
            } else {
                tchpUnavailable++;
            }
            if (hasAny) {
                usableRecords++;
            }
        }

        Double coverageRatio = totalStormObs > 0 ? round4((double) usableRecords / totalStormObs) : 0.0;

        CycloneVariableSummary sstSummary = new CycloneVariableSummary(
            "degC",
            sstAvailable,
            sstUnavailable,
            sstStats.getCount() > 0 ? round2(sstStats.getMin()) : null,
            sstStats.getCount() > 0 ? round2(sstStats.getMax()) : null,
            sstStats.getCount() > 0 ? round2(sstStats.getAverage()) : null,
            sstQuality
        );
        CycloneVariableSummary tchpSummary = new CycloneVariableSummary(
            "kJ/cm2",
            tchpAvailable,
            tchpUnavailable,
            tchpStats.getCount() > 0 ? round2(tchpStats.getMin()) : null,
            tchpStats.getCount() > 0 ? round2(tchpStats.getMax()) : null,
            tchpStats.getCount() > 0 ? round2(tchpStats.getAverage()) : null,
            tchpQuality
        );

        return new CycloneEnvironmentalAnalyticsResponse(
            storm.getId(),
            storm.getExternalId(),
            storm.getName(),
            storm.getBasin(),
            totalStormObs,
            usableRecords,
            coverageRatio,
            includeSynthetic,
            !features.isEmpty(),
            sstSummary,
            tchpSummary,
            completeness,
            histCount,
            nonHistCount,
            LIMITATIONS
        );
    }

    public EnvironmentalGenerationHistoryResponse getGenerationHistory(
        boolean includeSynthetic,
        Integer stormId,
        int page,
        int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        PageRequest pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Order.desc("startedAtUtc")));

        Specification<StormEnvironmentalFeatureRun> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!includeSynthetic) {
                predicates.add(cb.isFalse(root.get("allowSynthetic")));
            }
            if (stormId != null) {
                predicates.add(cb.equal(root.get("storm").get("id"), stormId));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<StormEnvironmentalFeatureRun> runPage = featureRunRepository.findAll(spec, pageable);
        List<GenerationHistoryItem> items = runPage.getContent().stream()
            .map(r -> new GenerationHistoryItem(
                r.getId(),
                r.getStorm().getId(),
                r.getStorm().getExternalId(),
                r.getStorm().getName(),
                r.getFeatureVersion(),
                Boolean.TRUE.equals(r.getHistoricalAsOfMode()),
                Boolean.TRUE.equals(r.getAllowSynthetic()),
                r.getStatus(),
                r.getObservationsEvaluated() != null ? r.getObservationsEvaluated() : 0,
                r.getFeaturesInserted() != null ? r.getFeaturesInserted() : 0,
                r.getFeaturesUpdated() != null ? r.getFeaturesUpdated() : 0,
                r.getFeaturesRejected() != null ? r.getFeaturesRejected() : 0,
                r.getErrorSummary(),
                r.getStartedAtUtc(),
                r.getCompletedAtUtc()
            ))
            .toList();

        return new EnvironmentalGenerationHistoryResponse(
            runPage.getTotalElements(),
            runPage.getNumber(),
            runPage.getSize(),
            includeSynthetic,
            items,
            LIMITATIONS
        );
    }

    private static Double toCelsius(double value, String units) {
        if (units == null) return value;
        String u = units.trim().toLowerCase(Locale.ROOT);
        if (u.equals("k") || u.equals("kelvin")) {
            return value - 273.15;
        }
        return value;
    }

    private static Map<String, Long> initCompletenessMap() {
        Map<String, Long> map = new LinkedHashMap<>();
        map.put("COMPLETE", 0L);
        map.put("PARTIAL", 0L);
        map.put("UNAVAILABLE", 0L);
        return map;
    }

    private static Map<String, Long> initQualityMap() {
        Map<String, Long> map = new LinkedHashMap<>();
        map.put("EXACT", 0L);
        map.put("INTERPOLATED", 0L);
        map.put("APPROXIMATE", 0L);
        map.put("UNAVAILABLE", 0L);
        return map;
    }

    private static void increment(Map<String, Long> map, String key) {
        String normalized = (key != null && !key.isBlank()) ? key.trim().toUpperCase(Locale.ROOT) : "UNAVAILABLE";
        map.merge(normalized, 1L, (a, b) -> Long.sum(a != null ? a : 0L, b != null ? b : 0L));
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
