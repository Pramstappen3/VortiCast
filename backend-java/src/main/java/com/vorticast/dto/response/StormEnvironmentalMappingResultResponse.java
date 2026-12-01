package com.vorticast.dto.response;

import java.time.Instant;
import java.util.Map;

public record StormEnvironmentalMappingResultResponse(
    Integer stormId,
    String stormExternalId,
    String mode,
    boolean historicalAsOfMode,
    boolean allowSynthetic,
    int datasetsProcessed,
    int stormObservationsEvaluated,
    int linksCreated,
    int linksUpdated,
    int unavailableCount,
    Map<String, Long> qualityBreakdown,
    Instant calculatedAtUtc
) {}
