package com.vorticast.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import java.util.List;

public record StormEnvironmentalMappingRequest(
    @JsonAlias("datasetKeys") List<String> datasetKeys,
    @JsonAlias("datasetTypes") List<String> datasetTypes,
    @JsonAlias("maxDistanceKm") Double maxDistanceKm,
    @JsonAlias("exactDistanceKm") Double exactDistanceKm,
    @JsonAlias("maxTimeOffsetHours") Double maxTimeOffsetHours,
    @JsonAlias("preferInterpolation") Boolean preferInterpolation,
    @JsonAlias("historicalAsOf") Boolean historicalAsOf,
    @JsonAlias("allowSynthetic") Boolean allowSynthetic
) {}
