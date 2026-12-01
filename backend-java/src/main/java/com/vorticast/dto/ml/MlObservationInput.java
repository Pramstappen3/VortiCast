package com.vorticast.dto.ml;

import java.time.Instant;

public record MlObservationInput(
    Instant timestampUtc,
    Double latitude,
    Double longitude,
    Double windSpeedKts,
    Double centralPressureMb
) {}

