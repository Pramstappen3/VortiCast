package com.vorticast.dto.response;

import java.time.Instant;

public record TrackPointDto(
    Instant timestampUtc,
    Double latitude,
    Double longitude,
    Double windSpeedKts,
    Double centralPressureMb
) {}

