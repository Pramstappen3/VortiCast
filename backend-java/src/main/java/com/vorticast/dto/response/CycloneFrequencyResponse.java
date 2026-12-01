package com.vorticast.dto.response;

import java.util.List;

public record CycloneFrequencyResponse(
    List<YearlyCount> byYear,
    List<MonthlyCount> byMonth,
    String datasetPeriodNote
) {
    public record YearlyCount(int year, long cycloneCount) {}
    public record MonthlyCount(int month, String monthLabel, long cycloneCount) {}
}

