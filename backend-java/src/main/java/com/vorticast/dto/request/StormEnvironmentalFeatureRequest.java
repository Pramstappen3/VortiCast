package com.vorticast.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;

public record StormEnvironmentalFeatureRequest(
    @JsonAlias("featureVersion") String featureVersion,
    @JsonAlias("historicalAsOfMode") Boolean historicalAsOfMode,
    @JsonAlias("allowSynthetic") Boolean allowSynthetic
) {}
