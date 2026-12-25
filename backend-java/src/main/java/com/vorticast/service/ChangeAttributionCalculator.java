package com.vorticast.service;

import com.vorticast.dto.response.PredictionComparisonResponse.ChangeAttribution;
import com.vorticast.dto.response.PredictionComparisonResponse.FactorChange;
import com.vorticast.entity.Prediction;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Splits the change between two forecasts across model factors.
 *
 * <p>Each forecast is stored as a sum of one contribution per factor (exact terms of the linear v1 and v2 models,
 * TreeSHAP values of v3), so the difference between a factor's two contributions is its share of the change.
 * This only holds when the same model produced both forecasts.
 */
final class ChangeAttributionCalculator {

    static final String METHOD = "MODEL_CONTRIBUTION_DIFFERENCE";

    private static final double KM_PER_DEGREE = Math.toRadians(1.0) * 6371.0;

    private static final Set<String> OPTIONAL = Set.of("own_history", "weather");
    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    static {
        LABELS.put("current_wind", "Current wind speed");
        LABELS.put("wind_trend", "Wind speed trend");
        LABELS.put("current_pressure", "Central pressure");
        LABELS.put("pressure_trend", "Pressure trend");
        LABELS.put("position", "Storm position");
        LABELS.put("movement", "Storm movement");
        LABELS.put("season", "Time of year");
        // Only the v3 models have these
        LABELS.put("own_history", "Forecast from the storm's own past");
        LABELS.put("weather", "Weather forecasts (NOAA and ECMWF)");
    }

    private ChangeAttributionCalculator() {}

    /** Returns null when either forecast has no stored contributions or the models differ. */
    static ChangeAttribution calculate(Prediction current, Prediction previous) {
        Map<?, ?> currentParts = contributions(current);
        Map<?, ?> previousParts = contributions(previous);
        if (currentParts == null || previousParts == null || !sameModels(current, previous)
            || current.getPredictedWindSpeedKts() == null || previous.getPredictedWindSpeedKts() == null) {
            return null;
        }

        double cosLatitude = previous.getPredictedLatitude() != null
            ? Math.cos(Math.toRadians(previous.getPredictedLatitude()))
            : 1.0;
        List<FactorChange> factors = new ArrayList<>();
        double attributed = 0.0;
        for (Map.Entry<String, String> entry : LABELS.entrySet()) {
            String factor = entry.getKey();
            if (OPTIONAL.contains(factor) && !currentParts.containsKey(factor) && !previousParts.containsKey(factor)) {
                continue;
            }
            Double windNow = value(currentParts, factor, "wind_kts");
            Double windBefore = value(previousParts, factor, "wind_kts");
            Double latNow = value(currentParts, factor, "latitude_deg");
            Double latBefore = value(previousParts, factor, "latitude_deg");
            Double lonNow = value(currentParts, factor, "longitude_deg");
            Double lonBefore = value(previousParts, factor, "longitude_deg");
            if (windNow == null || windBefore == null || latNow == null || latBefore == null
                || lonNow == null || lonBefore == null) {
                return null;
            }
            attributed += windNow - windBefore;
            double lonChange = Math.IEEEremainder(lonNow - lonBefore, 360.0);
            factors.add(new FactorChange(
                factor, entry.getValue(),
                round(windBefore), round(windNow), round(windNow - windBefore),
                round((latNow - latBefore) * KM_PER_DEGREE),
                round(lonChange * KM_PER_DEGREE * cosLatitude)
            ));
        }
        factors.sort(Comparator.comparingDouble((FactorChange f) -> Math.abs(f.windChangeKts())).reversed());

        double actual = current.getPredictedWindSpeedKts() - previous.getPredictedWindSpeedKts();
        TreeSet<String> imputed = new TreeSet<>(imputedInputs(current));
        imputed.addAll(imputedInputs(previous));
        return new ChangeAttribution(METHOD, factors, round(actual - attributed), List.copyOf(imputed));
    }

    static boolean sameModels(Prediction a, Prediction b) {
        return a.getModelVersion() != null && a.getIntensityModelVersion() != null
            && Objects.equals(a.getModelVersion(), b.getModelVersion())
            && Objects.equals(a.getModelName(), b.getModelName())
            && Objects.equals(a.getIntensityModelVersion(), b.getIntensityModelVersion())
            && Objects.equals(a.getIntensityModelName(), b.getIntensityModelName());
    }

    static String label(String factor) {
        return LABELS.getOrDefault(factor, factor);
    }

    private static Map<?, ?> contributions(Prediction p) {
        return p.getEvaluationMetadata() != null
            && p.getEvaluationMetadata().get("factor_contributions") instanceof Map<?, ?> m ? m : null;
    }

    private static List<String> imputedInputs(Prediction p) {
        return p.getEvaluationMetadata().get("imputed_inputs") instanceof Collection<?> c
            ? c.stream().map(String::valueOf).toList()
            : List.of();
    }

    private static Double value(Map<?, ?> parts, String factor, String key) {
        return parts.get(factor) instanceof Map<?, ?> m && m.get(key) instanceof Number n ? n.doubleValue() : null;
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0 + 0.0;
    }
}
