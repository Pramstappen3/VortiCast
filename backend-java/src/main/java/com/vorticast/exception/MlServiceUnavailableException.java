package com.vorticast.exception;

import java.util.Map;

public class MlServiceUnavailableException extends VortiCastException {
    public MlServiceUnavailableException(String message) {
        super(
            message,
            "ML_SERVICE_UNAVAILABLE",
            Map.of("reason", message)
        );
    }
}

