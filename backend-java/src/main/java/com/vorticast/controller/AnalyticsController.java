package com.vorticast.controller;

import com.vorticast.dto.response.AnalyticsOverviewResponse;
import com.vorticast.dto.response.CycloneComparisonResponse;
import com.vorticast.dto.response.CycloneFrequencyResponse;
import com.vorticast.dto.response.CycloneIntensitySummaryResponse;
import com.vorticast.dto.response.StormAnalyticsResponse;
import com.vorticast.service.HistoricalAnalyticsService;
import com.vorticast.service.StormAnalysisService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/analytics")
public class AnalyticsController {

    private final HistoricalAnalyticsService historicalAnalyticsService;
    private final StormAnalysisService stormAnalysisService;

    public AnalyticsController(
        HistoricalAnalyticsService historicalAnalyticsService,
        StormAnalysisService stormAnalysisService
    ) {
        this.historicalAnalyticsService = historicalAnalyticsService;
        this.stormAnalysisService = stormAnalysisService;
    }

    @GetMapping("/overview")
    public AnalyticsOverviewResponse getOverview() {
        return historicalAnalyticsService.getOverview();
    }

    @GetMapping("/cyclones/frequency")
    public CycloneFrequencyResponse getFrequency() {
        return historicalAnalyticsService.getFrequency();
    }

    @GetMapping("/cyclones/intensity")
    public CycloneIntensitySummaryResponse getIntensitySummary(@RequestParam(defaultValue = "50") int limit) {
        return historicalAnalyticsService.getIntensitySummary(limit);
    }

    @GetMapping("/cyclones/{stormId}")
    public StormAnalyticsResponse getCycloneAnalytics(@PathVariable Integer stormId) {
        return stormAnalysisService.getStormAnalytics(stormId);
    }

    @GetMapping("/cyclones/compare")
    public CycloneComparisonResponse compareCyclones(@RequestParam List<Integer> ids) {
        return historicalAnalyticsService.compareCyclones(ids);
    }
}

