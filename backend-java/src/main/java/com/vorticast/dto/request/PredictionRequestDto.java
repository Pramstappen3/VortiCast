package com.vorticast.dto.request;

import jakarta.validation.constraints.NotNull;

public record PredictionRequestDto(
    @NotNull Integer stormId,
    Integer forecastHorizonHours
) {
    public PredictionRequestDto {
        if (forecastHorizonHours == null) {
            forecastHorizonHours = 24;
        }
    }
}

