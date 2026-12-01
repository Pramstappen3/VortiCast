package com.vorticast.exception;

import java.util.Map;

public class InsufficientObservationsException extends VortiCastException {
    public InsufficientObservationsException(String stormId, int count, int required) {
        super(
            "Storm '" + stormId + "' has " + count + " observation(s); minimum " + required + " required for prediction.",
            "INSUFFICIENT_OBSERVATIONS",
            Map.of("storm_id", stormId, "found", count, "required", required)
        );
    }
}

