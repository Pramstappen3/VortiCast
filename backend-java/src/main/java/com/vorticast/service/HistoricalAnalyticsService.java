package com.vorticast.service;

import com.vorticast.dto.response.AnalyticsOverviewResponse;
import com.vorticast.dto.response.CycloneComparisonResponse;
import com.vorticast.dto.response.CycloneComparisonResponse.ComparedCycloneItem;
import com.vorticast.dto.response.CycloneFrequencyResponse;
import com.vorticast.dto.response.CycloneFrequencyResponse.MonthlyCount;
import com.vorticast.dto.response.CycloneFrequencyResponse.YearlyCount;
import com.vorticast.dto.response.CycloneIntensitySummaryResponse;
import com.vorticast.dto.response.CycloneIntensitySummaryResponse.StormPeakIntensity;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.StormRepository;
import com.vorticast.util.GeospatialUtils;
import java.time.Duration;
import java.time.Instant;
import java.time.Month;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.DoubleSummaryStatistics;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.stream.DoubleStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class HistoricalAnalyticsService {

    private static final List<String> ANALYTICS_LIMITATIONS = List.of(
            "IBTrACS WMO_WIND values may reflect different agency averaging periods (1-min vs 10-min sustained wind).",
            "Missing wind or pressure measurements are preserved as null and excluded from averages rather than treated as zero.",
            "Statistics reflect only the stored historical records in PostgreSQL and do not represent long-term climatological trends.");

    private final StormRepository stormRepository;
    private final ObservationRepository observationRepository;

    public HistoricalAnalyticsService(StormRepository stormRepository, ObservationRepository observationRepository) {
        this.stormRepository = stormRepository;
        this.observationRepository = observationRepository;
    }

    public AnalyticsOverviewResponse getOverview() {
        long totalStorms = stormRepository.count();
        long totalObservations = observationRepository.count();
        long sufficient = observationRepository.countStormsWithMinObservations(2L);

        Object[] summary = observationRepository.findGlobalObservationSummary();
        // Hibernate wraps multi-column aggregate projections in Object[] (or nested
        // Object[] if single row)
        Object[] row = (summary != null && summary.length > 0 && summary[0] instanceof Object[] nested)
                ? nested
                : summary;

        Instant firstObs = (row != null && row.length > 0 && row[0] instanceof Instant inst0) ? inst0 : null;
        Instant lastObs = (row != null && row.length > 1 && row[1] instanceof Instant inst1) ? inst1 : null;
        Double maxWind = (row != null && row.length > 2 && row[2] instanceof Number n2) ? round1(n2.doubleValue())
                : null;
        Double minWind = (row != null && row.length > 3 && row[3] instanceof Number n3) ? round1(n3.doubleValue())
                : null;
        Double avgWind = (row != null && row.length > 4 && row[4] instanceof Number n4) ? round1(n4.doubleValue())
                : null;

        String maxWindStorm = observationRepository.findFirstByWindSpeedKtsIsNotNullOrderByWindSpeedKtsDescIdAsc()
                .map(Observation::getStorm)
                .map(s -> s.getName() != null ? s.getName() : s.getExternalId())
                .orElse(null);

        return new AnalyticsOverviewResponse(
                totalStorms,
                totalObservations,
                sufficient,
                firstObs,
                lastObs,
                maxWind,
                maxWindStorm,
                minWind,
                avgWind,
                "knots",
                ANALYTICS_LIMITATIONS);
    }

    public CycloneFrequencyResponse getFrequency() {
        List<Storm> storms = stormRepository.findAll();
        Map<Integer, Long> yearMap = new TreeMap<>();
        Map<Integer, Long> monthMap = new TreeMap<>();

        for (Storm s : storms) {
            Instant ref = s.getStartTime();
            if (ref == null) {
                List<Observation> obs = observationRepository.findByStormIdOrderByTimestampUtcAsc(s.getId());
                if (!obs.isEmpty())
                    ref = obs.getFirst().getTimestampUtc();
            }
            if (ref != null) {
                ZonedDateTime zdt = ref.atZone(ZoneOffset.UTC);
                yearMap.merge(zdt.getYear(), 1L, (a, b) -> Long.sum(a != null ? a : 0L, b != null ? b : 0L));
                monthMap.merge(zdt.getMonthValue(), 1L, (a, b) -> Long.sum(a != null ? a : 0L, b != null ? b : 0L));
            }
        }

        List<YearlyCount> byYear = yearMap.entrySet().stream()
                .map(e -> new YearlyCount(e.getKey(), e.getValue()))
                .toList();
        List<MonthlyCount> byMonth = monthMap.entrySet().stream()
                .map(e -> new MonthlyCount(
                        e.getKey(),
                        Month.of(e.getKey()).getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                        e.getValue()))
                .toList();

        return new CycloneFrequencyResponse(
                byYear,
                byMonth,
                "Counts reflect stored storms in PostgreSQL grouped by UTC start timestamp; not a complete climatological archive.");
    }

    public CycloneIntensitySummaryResponse getIntensitySummary(int limit) {
        List<Storm> storms = stormRepository.findAll().stream().limit(Math.max(1, Math.min(200, limit))).toList();
        List<Observation> allObs = observationRepository.findAll();

        DoubleSummaryStatistics globalWind = windStats(allObs);

        List<StormPeakIntensity> stormItems = new ArrayList<>();
        for (Storm s : storms) {
            List<Observation> obs = observationRepository.findByStormIdOrderByTimestampUtcAsc(s.getId());
            DoubleSummaryStatistics ws = windStats(obs);
            Double minPres = minPressure(obs);

            stormItems.add(new StormPeakIntensity(
                    s.getId(),
                    s.getExternalId(),
                    s.getName(),
                    s.getBasin(),
                    ws.getCount() > 0 ? round1(ws.getMax()) : null,
                    ws.getCount() > 0 ? round1(ws.getAverage()) : null,
                    minPres,
                    obs.size()));
        }

        return new CycloneIntensitySummaryResponse(
                "knots",
                globalWind.getCount(),
                globalWind.getCount() > 0 ? round1(globalWind.getMax()) : null,
                globalWind.getCount() > 0 ? round1(globalWind.getMin()) : null,
                globalWind.getCount() > 0 ? round1(globalWind.getAverage()) : null,
                stormItems,
                ANALYTICS_LIMITATIONS);
    }

    public CycloneComparisonResponse compareCyclones(List<Integer> stormIds) {
        List<ComparedCycloneItem> items = new ArrayList<>();
        for (Integer id : stormIds) {
            Storm s = stormRepository.findById(Objects.requireNonNull(id))
                    .orElseThrow(() -> new ResourceNotFoundException("Storm", id));
            List<Observation> obs = observationRepository.findByStormIdOrderByTimestampUtcAsc(id);

            double distKm = 0.0;
            Double prevLat = null;
            Double prevLon = null;
            for (Observation o : obs) {
                Double lat = o.getLatitude();
                Double lon = o.getLongitude();
                if (lat != null && lon != null && isValidCoord(lat, lon)) {
                    if (prevLat != null && prevLon != null) {
                        distKm += GeospatialUtils.haversineDistanceKm(prevLat, prevLon, lat, lon);
                    }
                    prevLat = lat;
                    prevLon = lon;
                }
            }

            Double durationHours = obs.size() >= 2
                    ? round1(Math.max(0.0,
                            Duration.between(obs.getFirst().getTimestampUtc(), obs.getLast().getTimestampUtc())
                                    .toMinutes() / 60.0))
                    : 0.0;

            DoubleSummaryStatistics ws = windStats(obs);
            Double minPres = minPressure(obs);

            String windUnit = obs.isEmpty() ? "knots" : obs.getFirst().getWindSpeedUnit();
            String presUnit = obs.isEmpty() ? "mb" : obs.getFirst().getPressureUnit();

            items.add(new ComparedCycloneItem(
                    s.getId(),
                    s.getExternalId(),
                    s.getName(),
                    s.getBasin(),
                    obs.size(),
                    durationHours,
                    Math.round(distKm * 100.0) / 100.0,
                    ws.getCount() > 0 ? round1(ws.getMax()) : null,
                    ws.getCount() > 0 ? round1(ws.getAverage()) : null,
                    minPres,
                    windUnit,
                    presUnit));
        }

        return new CycloneComparisonResponse(items, ANALYTICS_LIMITATIONS);
    }

    private static DoubleSummaryStatistics windStats(List<Observation> obs) {
        return obs.stream()
                .map(o -> o.getWindSpeedKts())
                .flatMapToDouble(w -> (w != null && !w.isNaN()) ? DoubleStream.of(w) : DoubleStream.empty())
                .summaryStatistics();
    }

    private static Double minPressure(List<Observation> obs) {
        OptionalDouble min = obs.stream()
                .map(o -> o.getCentralPressureMb())
                .flatMapToDouble(p -> (p != null && !p.isNaN()) ? DoubleStream.of(p) : DoubleStream.empty())
                .min();
        return min.isPresent() ? min.getAsDouble() : null;
    }

    private boolean isValidCoord(double lat, double lon) {
        return !Double.isNaN(lat) && !Double.isNaN(lon)
                && lat >= -90.0 && lat <= 90.0 && lon >= -180.0 && lon <= 180.0;
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
