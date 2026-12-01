package com.vorticast.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record PredictionRequestDto(
    @NotNull Integer stormId,
    @Min(1) @Max(120) Integer forecastHorizonHours
) {
    public PredictionRequestDto {
        if (forecastHorizonHours == null) {
            forecastHorizonHours = 24;
        }
    }
}

