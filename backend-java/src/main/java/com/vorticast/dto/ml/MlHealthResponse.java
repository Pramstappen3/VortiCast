package com.vorticast.dto.ml;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record MlHealthResponse(
    String status,
    String service,
    String version,
    String configuredModelVersion,
    boolean trackModelAvailable,
    boolean intensityModelAvailable,
    String trackModelVersion,
    String intensityModelVersion
) {}
