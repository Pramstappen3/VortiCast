package com.vorticast.exception;

import java.util.Map;

public class IncompatibleForecastComparisonException extends VortiCastException {
    public IncompatibleForecastComparisonException(String reason) {
        super(
            "Cannot compare forecast predictions: " + reason,
            "INCOMPATIBLE_FORECAST_COMPARISON",
            Map.of("reason", reason)
        );
    }
}

