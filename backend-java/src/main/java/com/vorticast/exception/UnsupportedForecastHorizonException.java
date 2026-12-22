package com.vorticast.exception;

import java.util.Map;

public class UnsupportedForecastHorizonException extends VortiCastException {
    public UnsupportedForecastHorizonException(int requestedHours, int supportedHours) {
        super(
            "Forecast horizon of " + requestedHours + " hours is not supported; current models only forecast "
                + supportedHours + " hours ahead.",
            "UNSUPPORTED_FORECAST_HORIZON",
            Map.of("requested_hours", requestedHours, "supported_hours", supportedHours)
        );
    }
}
