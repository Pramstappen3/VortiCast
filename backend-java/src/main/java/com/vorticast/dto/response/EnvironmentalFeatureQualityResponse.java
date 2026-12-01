package com.vorticast.dto.response;

import java.util.List;
import java.util.Map;

public record EnvironmentalFeatureQualityResponse(
    boolean includesSynthetic,
    long totalFeatures,
    Map<String, Long> completenessBreakdown,
    Map<String, Long> sstMappingQualityBreakdown,
    Map<String, Long> tchpMappingQualityBreakdown,
    long historicalAsOfCount,
    long nonHistoricalCount,
    long realFeatureCount,
    long syntheticFeatureCount,
    long totalFeatureRuns,
    long completedRuns,
    long failedRuns,
    Double runSuccessRate,
    List<String> limitations
) {}
