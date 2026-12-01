package com.vorticast.service;

import com.vorticast.dto.request.StormEnvironmentalMappingRequest;
import com.vorticast.dto.response.StormEnvironmentalLinkResponse;
import com.vorticast.dto.response.StormEnvironmentalMappingResultResponse;
import com.vorticast.dto.response.StormEnvironmentalStatsResponse;
import com.vorticast.dto.response.StormEnvironmentalStatsResponse.TypeCoverageStats;
import com.vorticast.entity.EnvironmentalDataset;
import com.vorticast.entity.EnvironmentalObservation;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
import com.vorticast.entity.StormEnvironmentalLink;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.EnvironmentalDatasetRepository;
import com.vorticast.repository.EnvironmentalObservationRepository;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.StormEnvironmentalLinkRepository;
import com.vorticast.repository.StormRepository;
import com.vorticast.util.GeospatialUtils;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StormEnvironmentalMappingService {

    static final int BATCH_SIZE = 200;
    static final String ALGORITHM_VERSION = "1.0.0";
    static final double DEFAULT_MAX_DISTANCE_KM = 50.0;
    static final double DEFAULT_EXACT_DISTANCE_KM = 1.5;
    static final double DEFAULT_MAX_TIME_OFFSET_HOURS = 12.0;
    static final double BILINEAR_MAX_CELL_SPAN_DEG = 0.5;
    private static final Set<String> INVALID_QUALITY_FLAGS = Set.of("MISSING", "INVALID", "FILL", "BAD");

    private final StormRepository stormRepository;
    private final ObservationRepository observationRepository;
    private final EnvironmentalDatasetRepository datasetRepository;
    private final EnvironmentalObservationRepository envObservationRepository;
    private final StormEnvironmentalLinkRepository linkRepository;

    public StormEnvironmentalMappingService(
        StormRepository stormRepository,
        ObservationRepository observationRepository,
        EnvironmentalDatasetRepository datasetRepository,
        EnvironmentalObservationRepository envObservationRepository,
        StormEnvironmentalLinkRepository linkRepository
    ) {
        this.stormRepository = stormRepository;
        this.observationRepository = observationRepository;
        this.datasetRepository = datasetRepository;
        this.envObservationRepository = envObservationRepository;
        this.linkRepository = linkRepository;
    }

    @Transactional
    public StormEnvironmentalMappingResultResponse generateLinks(
        Integer stormId,
        StormEnvironmentalMappingRequest request
    ) {
        return executeMapping(stormId, request, false);
    }

    @Transactional
    public StormEnvironmentalMappingResultResponse recalculateLinks(
        Integer stormId,
        StormEnvironmentalMappingRequest request
    ) {
        return executeMapping(stormId, request, true);
    }

    @Transactional(readOnly = true)
    public Page<StormEnvironmentalLinkResponse> getStormLinks(
        Integer stormId,
        String datasetType,
        String matchQuality,
        boolean includeUnavailable,
        int page,
        int size
    ) {
        Integer safeStormId = Objects.requireNonNull(stormId);
        if (!stormRepository.existsById(safeStormId)) {
            throw new ResourceNotFoundException("Storm", safeStormId);
        }

        int safePage = Math.max(0, page);
        int safeSize = Math.min(500, Math.max(1, size));
        PageRequest pageable = PageRequest.of(
            safePage,
            safeSize,
            Sort.by(Sort.Order.asc("stormObservation.timestampUtc"), Sort.Order.asc("id"))
        );

        Specification<StormEnvironmentalLink> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("storm").get("id"), safeStormId));
            // Public retrieval never exposes synthetic data
            predicates.add(cb.isFalse(root.get("isSynthetic")));
            if (datasetType != null && !datasetType.isBlank()) {
                predicates.add(cb.equal(root.get("datasetType"), datasetType.trim().toUpperCase(Locale.ROOT)));
            }
            if (matchQuality != null && !matchQuality.isBlank()) {
                predicates.add(cb.equal(root.get("matchQuality"), matchQuality.trim().toUpperCase(Locale.ROOT)));
            }
            if (!includeUnavailable) {
                predicates.add(cb.notEqual(root.get("matchQuality"), "UNAVAILABLE"));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return linkRepository.findAll(spec, pageable).map(StormEnvironmentalLinkResponse::from);
    }

    @Transactional(readOnly = true)
    public StormEnvironmentalStatsResponse getStormStats(Integer stormId, String datasetType) {
        Integer safeStormId = Objects.requireNonNull(stormId);
        if (!stormRepository.existsById(safeStormId)) {
            throw new ResourceNotFoundException("Storm", safeStormId);
        }

        long totalStormObs = observationRepository.countByStormId(safeStormId);
        String typeFilter = (datasetType != null && !datasetType.isBlank())
            ? datasetType.trim().toUpperCase(Locale.ROOT)
            : null;

        // Public stats strictly exclude synthetic links
        List<StormEnvironmentalLink> links = linkRepository.findByStormIdAndIsSyntheticFalse(safeStormId)
            .stream()
            .filter(l -> typeFilter == null || typeFilter.equals(l.getDatasetType()))
            .toList();

        Map<String, List<StormEnvironmentalLink>> byType = new LinkedHashMap<>();
        for (StormEnvironmentalLink l : links) {
            byType.computeIfAbsent(l.getDatasetType(), k -> new ArrayList<>()).add(l);
        }

        Map<String, TypeCoverageStats> coverageByType = new LinkedHashMap<>();
        for (Map.Entry<String, List<StormEnvironmentalLink>> entry : byType.entrySet()) {
            List<StormEnvironmentalLink> typeLinks = entry.getValue();
            long exact = 0;
            long interpolated = 0;
            long approximate = 0;
            long unavailable = 0;
            double distSum = 0.0;
            long distCount = 0;
            double offsetSum = 0.0;
            long offsetCount = 0;

            for (StormEnvironmentalLink l : typeLinks) {
                switch (l.getMatchQuality()) {
                    case "EXACT" -> exact++;
                    case "INTERPOLATED" -> interpolated++;
                    case "APPROXIMATE" -> approximate++;
                    default -> unavailable++;
                }
                if (l.getSpatialDistanceKm() != null) {
                    distSum += l.getSpatialDistanceKm();
                    distCount++;
                }
                if (l.getTemporalOffsetHours() != null) {
                    offsetSum += Math.abs(l.getTemporalOffsetHours());
                    offsetCount++;
                }
            }

            long total = typeLinks.size();
            long available = total - unavailable;
            Double coverageRatio = total > 0 ? round4((double) available / total) : 0.0;
            Double meanDist = distCount > 0 ? round2(distSum / distCount) : null;
            Double meanOffset = offsetCount > 0 ? round4(offsetSum / offsetCount) : null;

            coverageByType.put(
                entry.getKey(),
                new TypeCoverageStats(
                    total,
                    exact,
                    interpolated,
                    approximate,
                    unavailable,
                    coverageRatio,
                    meanDist,
                    meanOffset
                )
            );
        }

        return new StormEnvironmentalStatsResponse(safeStormId, totalStormObs, links.size(), coverageByType);
    }

    private StormEnvironmentalMappingResultResponse executeMapping(
        Integer stormId,
        StormEnvironmentalMappingRequest rawRequest,
        boolean recalculate
    ) {
        Integer safeStormId = Objects.requireNonNull(stormId);
        Storm storm = stormRepository.findById(safeStormId)
            .orElseThrow(() -> new ResourceNotFoundException("Storm", safeStormId));

        MappingOptions opts = validateAndNormalizeOptions(rawRequest);
        List<EnvironmentalDataset> datasets = resolveDatasets(opts);
        List<Observation> stormObs = observationRepository.findByStormIdOrderByTimestampUtcAsc(safeStormId);

        Instant now = Instant.now();
        Map<String, Long> qualityBreakdown = new LinkedHashMap<>();
        qualityBreakdown.put("EXACT", 0L);
        qualityBreakdown.put("INTERPOLATED", 0L);
        qualityBreakdown.put("APPROXIMATE", 0L);
        qualityBreakdown.put("UNAVAILABLE", 0L);

        if (datasets.isEmpty() || stormObs.isEmpty()) {
            return new StormEnvironmentalMappingResultResponse(
                storm.getId(),
                storm.getExternalId(),
                recalculate ? "RECALCULATE" : "GENERATE",
                opts.historicalAsOf(),
                opts.allowSynthetic(),
                datasets.size(),
                stormObs.size(),
                0,
                0,
                0,
                qualityBreakdown,
                now
            );
        }

        List<Integer> datasetIds = datasets.stream().map(d -> d.getId()).toList();
        Map<LinkKey, StormEnvironmentalLink> existingLinks = new HashMap<>();
        for (StormEnvironmentalLink existing : linkRepository.findByStormIdAndDatasetIdIn(safeStormId, datasetIds)) {
            existingLinks.put(
                new LinkKey(existing.getStormObservation().getId(), existing.getDataset().getId()),
                existing
            );
        }

        int created = 0;
        int updated = 0;
        int unavailable = 0;

        for (EnvironmentalDataset dataset : datasets) {
            TreeMap<Instant, List<EnvironmentalObservation>> candidatesByTime =
                loadWindowedCandidatesByTime(dataset, stormObs, opts);

            List<StormEnvironmentalLink> toSave = new ArrayList<>();
            for (Observation obs : stormObs) {
                LinkKey key = new LinkKey(obs.getId(), dataset.getId());
                StormEnvironmentalLink existing = existingLinks.get(key);
                if (!recalculate && existing != null) {
                    continue;
                }

                MatchOutcome outcome = matchObservation(obs, candidatesByTime, dataset, opts, now);
                StormEnvironmentalLink target = (existing != null) ? existing : new StormEnvironmentalLink();
                applyOutcome(target, storm, obs, dataset, outcome, opts, now);
                toSave.add(target);

                if (existing != null) {
                    updated++;
                } else {
                    created++;
                }
                if ("UNAVAILABLE".equals(outcome.matchQuality())) {
                    unavailable++;
                }
                qualityBreakdown.merge(
                    outcome.matchQuality(),
                    1L,
                    (a, b) -> Long.sum(a != null ? a : 0L, b != null ? b : 0L)
                );

                if (toSave.size() >= BATCH_SIZE) {
                    linkRepository.saveAll(toSave);
                    toSave.clear();
                }
            }

            if (!toSave.isEmpty()) {
                linkRepository.saveAll(toSave);
            }
        }

        return new StormEnvironmentalMappingResultResponse(
            storm.getId(),
            storm.getExternalId(),
            recalculate ? "RECALCULATE" : "GENERATE",
            opts.historicalAsOf(),
            opts.allowSynthetic(),
            datasets.size(),
            stormObs.size(),
            created,
            updated,
            unavailable,
            qualityBreakdown,
            now
        );
    }

    private TreeMap<Instant, List<EnvironmentalObservation>> loadWindowedCandidatesByTime(
        EnvironmentalDataset dataset,
        List<Observation> stormObs,
        MappingOptions opts
    ) {
        Instant minTime = stormObs.getFirst().getTimestampUtc();
        Instant maxTime = stormObs.getLast().getTimestampUtc();
        long maxOffsetSec = Math.round(opts.maxTimeOffsetHours() * 3600.0);

        Instant queryStart = minTime.minusSeconds(maxOffsetSec);
        Instant queryEnd = opts.historicalAsOf() ? maxTime : maxTime.plusSeconds(maxOffsetSec);

        double minLat = 90.0;
        double maxLat = -90.0;
        double minLon = 180.0;
        double maxLon = -180.0;
        double minPosLon = 180.0;
        double maxNegLon = -180.0;
        boolean hasPos = false;
        boolean hasNeg = false;

        for (Observation o : stormObs) {
            double lat = o.getLatitude();
            double lon = normalizeLon(o.getLongitude());
            if (lat < minLat) minLat = lat;
            if (lat > maxLat) maxLat = lat;
            if (lon < minLon) minLon = lon;
            if (lon > maxLon) maxLon = lon;
            if (lon >= 0.0) {
                hasPos = true;
                if (lon < minPosLon) minPosLon = lon;
            } else {
                hasNeg = true;
                if (lon > maxNegLon) maxNegLon = lon;
            }
        }

        double latPad = Math.min(10.0, (opts.maxDistanceKm() / 111.0) + 0.75);
        double qMinLat = Math.max(-90.0, minLat - latPad);
        double qMaxLat = Math.min(90.0, maxLat + latPad);
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(Math.max(Math.abs(qMinLat), Math.abs(qMaxLat)))));
        double lonPad = Math.min(180.0, (opts.maxDistanceKm() / (111.0 * cosLat)) + 0.75);

        List<EnvironmentalObservation> raw;
        if (lonPad >= 179.0 || (maxLon - minLon + 2.0 * lonPad) >= 359.0 && !(hasPos && hasNeg && (minPosLon - maxNegLon) > 180.0)) {
            raw = envObservationRepository.findWindowedCandidates(
                dataset.getId(), queryStart, queryEnd, qMinLat, qMaxLat, -180.0, 180.0
            );
        } else if (hasPos && hasNeg && (minPosLon - maxNegLon) > 180.0) {
            double crossMinLon = normalizeLon(minPosLon - lonPad);
            double crossMaxLon = normalizeLon(maxNegLon + lonPad);
            if (crossMinLon > crossMaxLon) {
                raw = envObservationRepository.findWindowedCandidatesCrossingAntimeridian(
                    dataset.getId(), queryStart, queryEnd, qMinLat, qMaxLat, crossMinLon, crossMaxLon
                );
            } else {
                raw = envObservationRepository.findWindowedCandidates(
                    dataset.getId(), queryStart, queryEnd, qMinLat, qMaxLat, -180.0, 180.0
                );
            }
        } else {
            double qMinLon = minLon - lonPad;
            double qMaxLon = maxLon + lonPad;
            if (qMinLon < -180.0) {
                raw = envObservationRepository.findWindowedCandidatesCrossingAntimeridian(
                    dataset.getId(), queryStart, queryEnd, qMinLat, qMaxLat, normalizeLon(qMinLon), qMaxLon
                );
            } else if (qMaxLon > 180.0) {
                raw = envObservationRepository.findWindowedCandidatesCrossingAntimeridian(
                    dataset.getId(), queryStart, queryEnd, qMinLat, qMaxLat, qMinLon, normalizeLon(qMaxLon)
                );
            } else {
                raw = envObservationRepository.findWindowedCandidates(
                    dataset.getId(), queryStart, queryEnd, qMinLat, qMaxLat, qMinLon, qMaxLon
                );
            }
        }

        TreeMap<Instant, List<EnvironmentalObservation>> byTime = new TreeMap<>();
        for (EnvironmentalObservation eo : raw) {
            if (isValidEnvObservation(eo)) {
                byTime.computeIfAbsent(eo.getValidTimeUtc(), k -> new ArrayList<>()).add(eo);
            }
        }
        return byTime;
    }

    private MatchOutcome matchObservation(
        Observation obs,
        TreeMap<Instant, List<EnvironmentalObservation>> candidatesByTime,
        EnvironmentalDataset dataset,
        MappingOptions opts,
        Instant now
    ) {
        if (candidatesByTime.isEmpty()) {
            return MatchOutcome.unavailable(dataset, opts, now, "No candidate environmental observations in storm window.");
        }

        Instant obsTime = obs.getTimestampUtc();
        long maxOffsetSec = Math.round(opts.maxTimeOffsetHours() * 3600.0);
        Instant minTime = obsTime.minusSeconds(maxOffsetSec);
        Instant maxTime = opts.historicalAsOf() ? obsTime : obsTime.plusSeconds(maxOffsetSec);

        // Select the closest timestamp within [minTime, maxTime].
        // Tie-breaker: prefer earlier timestamp (floorEntry before ceilingEntry on equal |delta|).
        Map.Entry<Instant, List<EnvironmentalObservation>> bestTimeEntry = null;
        long bestAbsOffsetSec = Long.MAX_VALUE;

        for (Map.Entry<Instant, List<EnvironmentalObservation>> entry :
            candidatesByTime.subMap(minTime, true, maxTime, true).entrySet()) {
            Instant candidateTime = entry.getKey();
            if (opts.historicalAsOf() && candidateTime.isAfter(obsTime)) {
                continue;
            }
            long absOffset = Math.abs(candidateTime.getEpochSecond() - obsTime.getEpochSecond());
            if (bestTimeEntry == null
                || absOffset < bestAbsOffsetSec
                || (absOffset == bestAbsOffsetSec && candidateTime.isBefore(bestTimeEntry.getKey()))) {
                bestTimeEntry = entry;
                bestAbsOffsetSec = absOffset;
            }
        }

        if (bestTimeEntry == null) {
            String reason = opts.historicalAsOf()
                ? "No historical environmental observation at or before storm timestamp within tolerance."
                : "No environmental observation within temporal tolerance.";
            return MatchOutcome.unavailable(dataset, opts, now, reason);
        }

        Instant matchedTime = bestTimeEntry.getKey();
        long signedOffsetSec = matchedTime.getEpochSecond() - obsTime.getEpochSecond();
        double signedOffsetHours = round4(signedOffsetSec / 3600.0);
        String temporalMethod = (signedOffsetSec == 0L) ? "EXACT_TIMESTAMP" : "NEAREST_TIMESTAMP";

        List<EnvironmentalObservation> atTime = bestTimeEntry.getValue();
        double obsLat = obs.getLatitude();
        double obsLon = normalizeLon(obs.getLongitude());

        // Find nearest valid observation at matchedTime
        EnvironmentalObservation nearest = null;
        double nearestDistKm = Double.MAX_VALUE;
        for (EnvironmentalObservation eo : atTime) {
            double d = GeospatialUtils.haversineDistanceKm(obsLat, obsLon, eo.getLatitude(), eo.getLongitude());
            if (d < nearestDistKm) {
                nearestDistKm = d;
                nearest = eo;
            }
        }

        if (nearest == null || nearestDistKm > opts.maxDistanceKm()) {
            return MatchOutcome.unavailable(
                dataset, opts, now,
                "Nearest grid observation exceeds max_distance_km (" + opts.maxDistanceKm() + " km)."
            );
        }

        // 1. Exact gridpoint match
        if (nearestDistKm <= opts.exactDistanceKm()) {
            String quality = "EXACT_TIMESTAMP".equals(temporalMethod) ? "EXACT" : "APPROXIMATE";
            Map<String, Object> prov = baseProvenance(dataset, opts, now);
            prov.put("matched_env_obs_id", nearest.getId());
            return new MatchOutcome(
                nearest,
                nearest.getValue(),
                nearest.getUnits(),
                "EXACT_GRID",
                temporalMethod,
                quality,
                round2(nearestDistKm),
                signedOffsetHours,
                signedOffsetSec,
                matchedTime,
                nearest.getLatitude(),
                nearest.getLongitude(),
                prov
            );
        }

        // 2. Bilinear interpolation (4 valid surrounding corners)
        if (opts.preferInterpolation()) {
            BilinearResult bilinear = tryBilinearInterpolation(obsLat, obsLon, atTime);
            if (bilinear != null) {
                Map<String, Object> prov = baseProvenance(dataset, opts, now);
                prov.put("corners", bilinear.cornerMetadata());
                prov.put("nearest_corner_env_obs_id", nearest.getId());
                return new MatchOutcome(
                    nearest,
                    bilinear.interpolatedValue(),
                    nearest.getUnits(),
                    "BILINEAR_INTERPOLATION",
                    temporalMethod,
                    "INTERPOLATED",
                    round2(nearestDistKm),
                    signedOffsetHours,
                    signedOffsetSec,
                    matchedTime,
                    obsLat,
                    obsLon,
                    prov
                );
            }
        }

        // 3. Nearest-neighbour fallback
        Map<String, Object> prov = baseProvenance(dataset, opts, now);
        prov.put("matched_env_obs_id", nearest.getId());
        if (opts.preferInterpolation()) {
            prov.put("interpolation_fallback_reason", "Incomplete or out-of-span 4-corner grid cell.");
        }
        return new MatchOutcome(
            nearest,
            nearest.getValue(),
            nearest.getUnits(),
            "NEAREST_NEIGHBOR",
            temporalMethod,
            "APPROXIMATE",
            round2(nearestDistKm),
            signedOffsetHours,
            signedOffsetSec,
            matchedTime,
            nearest.getLatitude(),
            nearest.getLongitude(),
            prov
        );
    }

    private BilinearResult tryBilinearInterpolation(
        double obsLat,
        double obsLon,
        List<EnvironmentalObservation> atTime
    ) {
        // Shift longitudes into local frame centered on obsLon to handle +-180 antimeridian cleanly.
        List<LocalPoint> localPoints = new ArrayList<>(atTime.size());
        for (EnvironmentalObservation eo : atTime) {
            double shiftedLon = obsLon + signedLonDelta(eo.getLongitude(), obsLon);
            localPoints.add(new LocalPoint(eo, eo.getLatitude(), shiftedLon));
        }

        Double lat0 = null;
        Double lat1 = null;
        Double lon0 = null;
        Double lon1 = null;

        for (LocalPoint p : localPoints) {
            if (p.lat() <= obsLat && (lat0 == null || p.lat() > lat0)) {
                lat0 = p.lat();
            }
            if (p.lat() >= obsLat && (lat1 == null || p.lat() < lat1)) {
                lat1 = p.lat();
            }
            if (p.localLon() <= obsLon && (lon0 == null || p.localLon() > lon0)) {
                lon0 = p.localLon();
            }
            if (p.localLon() >= obsLon && (lon1 == null || p.localLon() < lon1)) {
                lon1 = p.localLon();
            }
        }

        if (lat0 == null || lat1 == null || lon0 == null || lon1 == null) {
            return null;
        }
        double dLat = lat1 - lat0;
        double dLon = lon1 - lon0;
        if (dLat <= 1e-9 || dLon <= 1e-9
            || dLat > BILINEAR_MAX_CELL_SPAN_DEG || dLon > BILINEAR_MAX_CELL_SPAN_DEG) {
            return null;
        }

        EnvironmentalObservation c00 = findCorner(localPoints, lat0, lon0);
        EnvironmentalObservation c01 = findCorner(localPoints, lat0, lon1);
        EnvironmentalObservation c10 = findCorner(localPoints, lat1, lon0);
        EnvironmentalObservation c11 = findCorner(localPoints, lat1, lon1);

        if (c00 == null || c01 == null || c10 == null || c11 == null) {
            return null;
        }

        double wLat = (obsLat - lat0) / dLat;
        double wLon = (obsLon - lon0) / dLon;
        double w00 = (1.0 - wLat) * (1.0 - wLon);
        double w01 = (1.0 - wLat) * wLon;
        double w10 = wLat * (1.0 - wLon);
        double w11 = wLat * wLon;

        double val = w00 * c00.getValue()
            + w01 * c01.getValue()
            + w10 * c10.getValue()
            + w11 * c11.getValue();

        List<Map<String, Object>> corners = List.of(
            cornerMap(c00, w00),
            cornerMap(c01, w01),
            cornerMap(c10, w10),
            cornerMap(c11, w11)
        );

        return new BilinearResult(round4(val), corners);
    }

    private static EnvironmentalObservation findCorner(
        List<LocalPoint> points,
        double targetLat,
        double targetLocalLon
    ) {
        for (LocalPoint p : points) {
            if (Math.abs(p.lat() - targetLat) <= 1e-6 && Math.abs(p.localLon() - targetLocalLon) <= 1e-6) {
                return p.obs();
            }
        }
        return null;
    }

    private List<EnvironmentalDataset> resolveDatasets(MappingOptions opts) {
        if (!opts.datasetKeys().isEmpty()) {
            List<EnvironmentalDataset> resolved = new ArrayList<>();
            for (String key : opts.datasetKeys()) {
                EnvironmentalDataset ds = datasetRepository.findByDatasetKey(key)
                    .orElseThrow(() -> new ResourceNotFoundException("EnvironmentalDataset", key));
                if (!opts.allowSynthetic() && Boolean.TRUE.equals(ds.getIsSynthetic())) {
                    throw new IllegalArgumentException(
                        "Synthetic dataset '" + key + "' cannot be mapped when allow_synthetic is false."
                    );
                }
                resolved.add(ds);
            }
            return resolved;
        }

        Specification<EnvironmentalDataset> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!opts.allowSynthetic()) {
                predicates.add(cb.isFalse(root.get("isSynthetic")));
            }
            if (!opts.datasetTypes().isEmpty()) {
                predicates.add(root.get("datasetType").in(opts.datasetTypes()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return datasetRepository.findAll(spec, Sort.by(Sort.Order.asc("id")));
    }

    private static MappingOptions validateAndNormalizeOptions(StormEnvironmentalMappingRequest req) {
        List<String> keys = (req != null && req.datasetKeys() != null)
            ? req.datasetKeys().stream().filter(s -> s != null && !s.isBlank()).map(s -> s.trim()).distinct().toList()
            : List.of();
        List<String> types = (req != null && req.datasetTypes() != null)
            ? req.datasetTypes().stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> s.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList()
            : List.of();

        double maxDistanceKm = (req != null && req.maxDistanceKm() != null)
            ? req.maxDistanceKm()
            : DEFAULT_MAX_DISTANCE_KM;
        if (!Double.isFinite(maxDistanceKm) || maxDistanceKm <= 0.0 || maxDistanceKm > 500.0) {
            throw new IllegalArgumentException("max_distance_km must be > 0 and <= 500.");
        }

        double exactDistanceKm = (req != null && req.exactDistanceKm() != null)
            ? req.exactDistanceKm()
            : DEFAULT_EXACT_DISTANCE_KM;
        if (!Double.isFinite(exactDistanceKm) || exactDistanceKm < 0.0 || exactDistanceKm > 25.0) {
            throw new IllegalArgumentException("exact_distance_km must be >= 0 and <= 25.");
        }

        double maxTimeOffsetHours = (req != null && req.maxTimeOffsetHours() != null)
            ? req.maxTimeOffsetHours()
            : DEFAULT_MAX_TIME_OFFSET_HOURS;
        if (!Double.isFinite(maxTimeOffsetHours) || maxTimeOffsetHours < 0.0 || maxTimeOffsetHours > 72.0) {
            throw new IllegalArgumentException("max_time_offset_hours must be >= 0 and <= 72.");
        }

        boolean preferInterpolation = req == null || req.preferInterpolation() == null || req.preferInterpolation();
        boolean historicalAsOf = req != null && Boolean.TRUE.equals(req.historicalAsOf());
        boolean allowSynthetic = req != null && Boolean.TRUE.equals(req.allowSynthetic());

        return new MappingOptions(
            keys,
            types,
            maxDistanceKm,
            exactDistanceKm,
            maxTimeOffsetHours,
            preferInterpolation,
            historicalAsOf,
            allowSynthetic
        );
    }

    private static void applyOutcome(
        StormEnvironmentalLink target,
        Storm storm,
        Observation obs,
        EnvironmentalDataset dataset,
        MatchOutcome outcome,
        MappingOptions opts,
        Instant now
    ) {
        target.setStorm(storm);
        target.setStormObservation(obs);
        target.setDataset(dataset);
        target.setEnvironmentalObservation(outcome.envObs());
        target.setDatasetType(dataset.getDatasetType());
        target.setVariableName(dataset.getVariableName());
        target.setMatchedValue(outcome.matchedValue());
        target.setUnits(outcome.units());
        target.setSpatialMethod(outcome.spatialMethod());
        target.setTemporalMethod(outcome.temporalMethod());
        target.setMatchQuality(outcome.matchQuality());
        target.setSpatialDistanceKm(outcome.spatialDistanceKm());
        target.setTemporalOffsetHours(outcome.temporalOffsetHours());
        target.setTemporalOffsetSeconds(outcome.temporalOffsetSeconds());
        target.setEnvValidTimeUtc(outcome.envValidTimeUtc());
        target.setEnvLatitude(outcome.envLatitude());
        target.setEnvLongitude(outcome.envLongitude());
        target.setIsSynthetic(Boolean.TRUE.equals(dataset.getIsSynthetic()));
        target.setHistoricalAsOfMode(opts.historicalAsOf());
        target.setMappingAlgorithmVersion(ALGORITHM_VERSION);
        target.setProvenance(outcome.provenance());
        target.setCalculatedAtUtc(now);
    }

    private static Map<String, Object> baseProvenance(
        EnvironmentalDataset dataset,
        MappingOptions opts,
        Instant now
    ) {
        Map<String, Object> prov = new LinkedHashMap<>();
        prov.put("dataset_key", dataset.getDatasetKey());
        prov.put("source_name", dataset.getSourceName());
        if (dataset.getSourceVersion() != null) {
            prov.put("source_version", dataset.getSourceVersion());
        }
        prov.put("historical_as_of_mode", opts.historicalAsOf());
        prov.put("tolerances", Map.of(
            "max_distance_km", opts.maxDistanceKm(),
            "exact_distance_km", opts.exactDistanceKm(),
            "max_time_offset_hours", opts.maxTimeOffsetHours()
        ));
        prov.put("calculated_at_utc", now.toString());
        return prov;
    }

    private static Map<String, Object> cornerMap(EnvironmentalObservation eo, double weight) {
        return Map.of(
            "env_obs_id", eo.getId(),
            "lat", eo.getLatitude(),
            "lon", eo.getLongitude(),
            "value", eo.getValue(),
            "weight", round4(weight)
        );
    }

    private static boolean isValidEnvObservation(EnvironmentalObservation eo) {
        if (eo.getValue() == null || !Double.isFinite(eo.getValue())) {
            return false;
        }
        if (eo.getLatitude() == null || eo.getLongitude() == null) {
            return false;
        }
        if (eo.getQualityFlag() != null
            && INVALID_QUALITY_FLAGS.contains(eo.getQualityFlag().trim().toUpperCase(Locale.ROOT))) {
            return false;
        }
        return true;
    }

    static double normalizeLon(double lon) {
        double wrapped = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
        return (wrapped == -180.0 && lon > 0.0) ? 180.0 : wrapped;
    }

    static double signedLonDelta(double lonA, double lonB) {
        return ((lonA - lonB + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private record LinkKey(Integer stormObservationId, Integer datasetId) {}

    private record LocalPoint(EnvironmentalObservation obs, double lat, double localLon) {}

    private record MappingOptions(
        List<String> datasetKeys,
        List<String> datasetTypes,
        double maxDistanceKm,
        double exactDistanceKm,
        double maxTimeOffsetHours,
        boolean preferInterpolation,
        boolean historicalAsOf,
        boolean allowSynthetic
    ) {}

    private record BilinearResult(double interpolatedValue, List<Map<String, Object>> cornerMetadata) {}

    private record MatchOutcome(
        EnvironmentalObservation envObs,
        Double matchedValue,
        String units,
        String spatialMethod,
        String temporalMethod,
        String matchQuality,
        Double spatialDistanceKm,
        Double temporalOffsetHours,
        Long temporalOffsetSeconds,
        Instant envValidTimeUtc,
        Double envLatitude,
        Double envLongitude,
        Map<String, Object> provenance
    ) {
        static MatchOutcome unavailable(
            EnvironmentalDataset dataset,
            MappingOptions opts,
            Instant now,
            String reason
        ) {
            Map<String, Object> prov = baseProvenance(dataset, opts, now);
            prov.put("unavailable_reason", reason);
            return new MatchOutcome(
                null,
                null,
                null,
                "NONE",
                "NONE",
                "UNAVAILABLE",
                null,
                null,
                null,
                null,
                null,
                null,
                prov
            );
        }
    }
}
