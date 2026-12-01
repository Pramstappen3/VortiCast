package com.vorticast.controller;

import com.vorticast.dto.response.CycloneEnvironmentalAnalyticsResponse;
import com.vorticast.dto.response.EnvironmentalAnalyticsOverviewResponse;
import com.vorticast.dto.response.EnvironmentalDatasetCoverageResponse;
import com.vorticast.dto.response.EnvironmentalFeatureQualityResponse;
import com.vorticast.dto.response.EnvironmentalGenerationHistoryResponse;
import com.vorticast.dto.response.EnvironmentalVariableAnalyticsResponse;
import com.vorticast.service.EnvironmentalAnalyticsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/analytics/environmental")
public class EnvironmentalAnalyticsController {

    private final EnvironmentalAnalyticsService analyticsService;

    public EnvironmentalAnalyticsController(EnvironmentalAnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/overview")
    public EnvironmentalAnalyticsOverviewResponse getOverview(
        @RequestParam(name = "include_synthetic", defaultValue = "false") boolean includeSynthetic
    ) {
        return analyticsService.getOverview(includeSynthetic);
    }

    @GetMapping("/datasets")
    public EnvironmentalDatasetCoverageResponse getDatasets(
        @RequestParam(name = "include_synthetic", defaultValue = "false") boolean includeSynthetic,
        @RequestParam(name = "dataset_type", required = false) String datasetType,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "50") int size
    ) {
        return analyticsService.getDatasetCoverage(includeSynthetic, datasetType, page, size);
    }

    @GetMapping("/variables")
    public EnvironmentalVariableAnalyticsResponse getVariables(
        @RequestParam(name = "include_synthetic", defaultValue = "false") boolean includeSynthetic
    ) {
        return analyticsService.getVariableAnalytics(includeSynthetic);
    }

    @GetMapping("/feature-quality")
    public EnvironmentalFeatureQualityResponse getFeatureQuality(
        @RequestParam(name = "include_synthetic", defaultValue = "false") boolean includeSynthetic
    ) {
        return analyticsService.getFeatureQuality(includeSynthetic);
    }

    @GetMapping("/cyclones/{stormId}")
    public CycloneEnvironmentalAnalyticsResponse getCycloneAnalytics(
        @PathVariable Integer stormId,
        @RequestParam(name = "include_synthetic", defaultValue = "false") boolean includeSynthetic,
        @RequestParam(name = "historical_as_of_mode", required = false) Boolean historicalAsOfMode
    ) {
        return analyticsService.getCycloneAnalytics(stormId, includeSynthetic, historicalAsOfMode);
    }

    @GetMapping("/generation-history")
    public EnvironmentalGenerationHistoryResponse getGenerationHistory(
        @RequestParam(name = "include_synthetic", defaultValue = "false") boolean includeSynthetic,
        @RequestParam(name = "storm_id", required = false) Integer stormId,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return analyticsService.getGenerationHistory(includeSynthetic, stormId, page, size);
    }
}
