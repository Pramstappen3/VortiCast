package com.vorticast.dto.ml;

import java.util.List;

public record MlPredictRequest(
    List<MlObservationInput> observations,
    int forecastHorizonHours
) {}

