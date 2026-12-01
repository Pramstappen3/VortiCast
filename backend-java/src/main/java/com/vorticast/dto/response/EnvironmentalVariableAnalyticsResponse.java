package com.vorticast.dto.response;

import java.util.List;

public record EnvironmentalVariableAnalyticsResponse(
    boolean includesSynthetic,
    VariableSummary sst,
    VariableSummary tchp,
    List<TimePeriodBucket> timeDistribution,
    List<DatasetVariableComparison> datasetComparisons,
    List<String> limitations
) {
    public record VariableSummary(
        String variable,
        String units,
        long validCount,
        long unavailableCount,
        Double min,
        Double max,
        Double average
    ) {}

    public record TimePeriodBucket(
        String period,
        long sstValidCount,
        Double sstAvgC,
        long tchpValidCount,
        Double tchpAvgKjCm2
    ) {}

    public record DatasetVariableComparison(
        String datasetKey,
        String datasetType,
        String sourceName,
        String units,
        boolean isSynthetic,
        long validCount,
        Double min,
        Double max,
        Double average
    ) {}
}
