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
    List<String> imputedInputs
) {}

