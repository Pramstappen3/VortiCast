package com.vorticast.service;

import com.vorticast.dto.response.PredictionIntelligenceDto;
import com.vorticast.dto.response.PredictionIntelligenceDto.PredictionProvenance;
import com.vorticast.dto.response.PredictionIntelligenceDto.PredictionWarning;
import com.vorticast.dto.response.PredictionResponseDto;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Prediction;
import com.vorticast.entity.StormEnvironmentalFeature;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.StormEnvironmentalFeatureRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PredictionIntelligenceService {

    static final double STALE_GAP_HOURS = 24.0;
    static final double IRREGULAR_GAP_HOURS = 12.0;
    /** The ML service fills gaps from readings up to this old, then falls back to fixed defaults. */
    static final double MAX_READING_AGE_HOURS = 24.0;

    private static final List<String> STANDARD_LIMITATIONS = List.of(
        "Reliability tier is a deterministic heuristic based on input completeness, history depth, horizon, and provenance—NOT a statistically calibrated probability.",
        "The forecast models do not use the measured sea temperature and ocean heat shown on the Env Analytics page.",
        "VortiCast is a research prototype and must not be used for operational life-safety decisions."
    );

    private final ObservationRepository observationRepository;
    private final StormEnvironmentalFeatureRepository envFeatureRepository;

    public PredictionIntelligenceService(
        ObservationRepository observationRepository,
        StormEnvironmentalFeatureRepository envFeatureRepository
    ) {
        this.observationRepository = observationRepository;
        this.envFeatureRepository = envFeatureRepository;
    }

    public PredictionIntelligenceDto assess(
        List<Observation> observations,
        Instant issuedAtUtc,
        Integer forecastHorizonHours,
        String trackModelName,
        String trackModelVersion,
        String intensityModelName,
        String intensityModelVersion,
        String inputSnapshotId,
        Integer stormId
    ) {
        int obsCount = observations != null ? observations.size() : 0;
        int missingWind = 0;
        int missingPressure = 0;
        int invalidMeasurements = 0;

        if (observations != null) {
            for (Observation o : observations) {
                if (o.getWindSpeedKts() == null) {
                    missingWind++;
                } else if (!Double.isFinite(o.getWindSpeedKts()) || o.getWindSpeedKts() < 0.0) {
                    invalidMeasurements++;
                }
                if (o.getCentralPressureMb() == null) {
                    missingPressure++;
                } else if (!Double.isFinite(o.getCentralPressureMb()) || o.getCentralPressureMb() <= 0.0) {
                    invalidMeasurements++;
                }
                if (o.getLatitude() == null || o.getLongitude() == null
                    || !Double.isFinite(o.getLatitude()) || !Double.isFinite(o.getLongitude())
                    || o.getLatitude() < -90.0 || o.getLatitude() > 90.0
                    || o.getLongitude() < -180.0 || o.getLongitude() > 180.0) {
                    invalidMeasurements++;
                }
            }
        }

        Double gapHours = null;
        boolean isStale = false;
        if (observations != null && obsCount >= 2) {
            Observation prev = observations.get(obsCount - 2);
            Observation latest = observations.get(obsCount - 1);
            gapHours = round2(Math.max(0.0, Duration.between(prev.getTimestampUtc(), latest.getTimestampUtc()).toMinutes() / 60.0));
            if (gapHours > STALE_GAP_HOURS) {
                isStale = true;
            }
            if (issuedAtUtc != null) {
                double issueLagHours = Duration.between(latest.getTimestampUtc(), issuedAtUtc).toMinutes() / 60.0;
                if (issueLagHours > STALE_GAP_HOURS) {
                    isStale = true;
                }
            }
        }

        boolean provenanceComplete = isNonBlank(trackModelName)
            && isNonBlank(trackModelVersion)
            && isNonBlank(intensityModelName)
            && isNonBlank(intensityModelVersion)
            && isNonBlank(inputSnapshotId);

        List<PredictionWarning> warnings = new ArrayList<>();
        double score = 1.0;

        if (obsCount < 2) {
            warnings.add(new PredictionWarning(
                "INSUFFICIENT_HISTORY",
                "HIGH",
                "Fewer than 2 observations available; track dynamics cannot be reliably derived."
            ));
            score -= 0.60;
        } else if (obsCount < 4) {
            warnings.add(new PredictionWarning(
                "LIMITED_OBSERVATION_HISTORY",
                "MEDIUM",
                "Only " + obsCount + " observations available; short track history may increase forecast uncertainty."
            ));
            score -= 0.25;
        }

        if (missingWind > 0 || missingPressure > 0) {
            warnings.add(new PredictionWarning(
                "MISSING_INPUT_MEASUREMENTS",
                "MEDIUM",
                "Input sequence has " + missingWind + " missing wind and " + missingPressure + " missing pressure measurement(s)."
            ));
            score -= 0.15;
        }

        if (obsCount >= 2 && !hasRecentReading(observations, Observation::getWindSpeedKts)) {
            warnings.add(new PredictionWarning(
                "NO_RECENT_WIND_READING",
                "HIGH",
                "No wind reading in the last " + (int) MAX_READING_AGE_HOURS
                    + " hours; the forecast assumes 35 kt and may be far from the real intensity."
            ));
            score -= 0.40;
        }
        if (obsCount >= 2 && !hasRecentReading(observations, Observation::getCentralPressureMb)) {
            warnings.add(new PredictionWarning(
                "NO_RECENT_PRESSURE_READING",
                "MEDIUM",
                "No pressure reading in the last " + (int) MAX_READING_AGE_HOURS + " hours; the forecast assumes 1005 mb."
            ));
            score -= 0.10;
        }

        if (invalidMeasurements > 0) {
            warnings.add(new PredictionWarning(
                "INVALID_INPUT_MEASUREMENTS",
                "HIGH",
                "Detected " + invalidMeasurements + " invalid or non-finite measurement(s) in storm history."
            ));
            score -= 0.20;
        }

        if (isStale) {
            warnings.add(new PredictionWarning(
                "STALE_INPUT_OBSERVATIONS",
                "HIGH",
                "Observation interval or issuance lag exceeds " + (int) STALE_GAP_HOURS + " hours."
            ));
            score -= 0.20;
        } else if (gapHours != null && gapHours > IRREGULAR_GAP_HOURS) {
            warnings.add(new PredictionWarning(
                "IRREGULAR_OBSERVATION_INTERVAL",
                "LOW",
                "Latest observation interval (" + gapHours + "h) exceeds standard 6h-12h synoptic cadence."
            ));
            score -= 0.05;
        }

        if (forecastHorizonHours != null && forecastHorizonHours > 48) {
            warnings.add(new PredictionWarning(
                "EXTENDED_FORECAST_HORIZON",
                "MEDIUM",
                "Forecast horizon (" + forecastHorizonHours + "h) exceeds 48h; track error grows substantially with lead time."
            ));
            score -= 0.25;
        } else if (forecastHorizonHours != null && forecastHorizonHours > 24) {
            score -= 0.10;
        }

        if (!provenanceComplete) {
            warnings.add(new PredictionWarning(
                "INCOMPLETE_PROVENANCE",
                "LOW",
                "One or more model or snapshot provenance fields were not recorded."
            ));
            score -= 0.10;
        }

        double boundedScore = round2(Math.max(0.0, Math.min(1.0, score)));
        String reliabilityTier = (boundedScore >= 0.75)
            ? "HIGH"
            : (boundedScore >= 0.45 ? "MODERATE" : "LOW");

        String inputQualityStatus = (obsCount < 2 || invalidMeasurements > 0)
            ? "INSUFFICIENT"
            : ((missingWind > 0 || missingPressure > 0 || isStale || obsCount < 4) ? "DEGRADED" : "GOOD");

        long envReady = 0L;
        if (stormId != null) {
            List<StormEnvironmentalFeature> envFeatures = envFeatureRepository.findByStormId(stormId);
            for (StormEnvironmentalFeature f : envFeatures) {
                if (!Boolean.TRUE.equals(f.getIsSynthetic())
                    && (Boolean.TRUE.equals(f.getSstAvailable()) || Boolean.TRUE.equals(f.getTchpAvailable()))) {
                    envReady++;
                }
            }
        }

        PredictionProvenance provenance = new PredictionProvenance(
            trackModelName,
            trackModelVersion,
            intensityModelName,
            intensityModelVersion,
            provenanceComplete,
            forecastHorizonHours,
            obsCount,
            inputSnapshotId,
            false,
            envReady
        );

        return new PredictionIntelligenceDto(
            reliabilityTier,
            "HEURISTIC_NON_CALIBRATED",
            boundedScore,
            inputQualityStatus,
            obsCount,
            missingWind,
            missingPressure,
            invalidMeasurements,
            gapHours,
            isStale,
            warnings,
            provenance,
            STANDARD_LIMITATIONS
        );
    }

    @Transactional(readOnly = true)
    public PredictionResponseDto toDtoWithIntelligence(Prediction pred) {
        Integer stormId = pred.getStorm().getId();
        List<Observation> obs = observationRepository.findByStormIdOrderByTimestampUtcAsc(stormId);
        // If evaluationMetadata recorded observations_count, preserve historical context
        List<Observation> effectiveObs = obs;
        Map<String, Object> meta = pred.getEvaluationMetadata();
        if (meta != null && meta.get("observations_count") instanceof Number n) {
            int recordedCount = n.intValue();
            if (recordedCount > 0 && recordedCount < obs.size()) {
                effectiveObs = obs.subList(0, recordedCount);
            }
        }
        PredictionIntelligenceDto intel = assess(
            effectiveObs,
            pred.getIssuedAtUtc(),
            pred.getForecastHorizonHours(),
            pred.getModelName(),
            pred.getModelVersion(),
            pred.getIntensityModelName(),
            pred.getIntensityModelVersion(),
            pred.getInputSnapshotId(),
            stormId
        );
        return PredictionResponseDto.from(pred, intel);
    }

    private static boolean hasRecentReading(List<Observation> observations, Function<Observation, Double> reading) {
        Instant cutoff = observations.getLast().getTimestampUtc().minus(Duration.ofHours((long) MAX_READING_AGE_HOURS));
        return observations.stream()
            .anyMatch(o -> reading.apply(o) != null && !o.getTimestampUtc().isBefore(cutoff));
    }

    private static boolean isNonBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
