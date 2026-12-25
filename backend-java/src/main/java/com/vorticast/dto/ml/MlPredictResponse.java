package com.vorticast.dto.ml;

import java.util.List;
import java.util.Map;

public record MlPredictResponse(
    Double predictedLatitude,
    Double predictedLongitude,
    Double predictedWindSpeedKts,
    String windSpeedUnit,
    Integer forecastHorizonHours,
    String trackModelName,
    String trackModelVersion,
    String intensityModelName,
    String intensityModelVersion,
    Map<String, Object> featuresSnapshot,
    Map<String, Map<String, Double>> factorContributions,
    List<String> imputedInputs,
    Map<String, Object> forecastRanges,
    Map<String, Object> intensityLabel
) {
    /** For models without error ranges of their own (v1 and v2). */
    public MlPredictResponse(
        Double predictedLatitude, Double predictedLongitude, Double predictedWindSpeedKts, String windSpeedUnit,
        Integer forecastHorizonHours, String trackModelName, String trackModelVersion, String intensityModelName,
        String intensityModelVersion, Map<String, Object> featuresSnapshot,
        Map<String, Map<String, Double>> factorContributions, List<String> imputedInputs
    ) {
        this(predictedLatitude, predictedLongitude, predictedWindSpeedKts, windSpeedUnit, forecastHorizonHours,
            trackModelName, trackModelVersion, intensityModelName, intensityModelVersion, featuresSnapshot,
            factorContributions, imputedInputs, null, null);
    }
}

