package com.vorticast.service;

import com.vorticast.dto.response.StormAnalyticsResponse;
import com.vorticast.dto.response.TrackPointDto;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.StormRepository;
import com.vorticast.util.GeospatialUtils;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class StormAnalysisService {

    private final StormRepository stormRepository;
    private final ObservationRepository observationRepository;

    public StormAnalysisService(StormRepository stormRepository, ObservationRepository observationRepository) {
        this.stormRepository = stormRepository;
        this.observationRepository = observationRepository;
    }

    public StormAnalyticsResponse getStormAnalytics(Integer stormId) {
        Storm storm = stormRepository.findById(Objects.requireNonNull(stormId))
            .orElseThrow(() -> new ResourceNotFoundException("Storm", stormId));

        List<Observation> observations = observationRepository.findByStormIdOrderByTimestampUtcAsc(stormId);
        if (observations.isEmpty()) {
            return new StormAnalyticsResponse(
                storm.getId(), storm.getExternalId(), storm.getName(), storm.getBasin(),
                0, storm.getStartTime(), storm.getEndTime(), 0.0, null, null, 0.0, null, List.of()
            );
        }

        List<TrackPointDto> trackPoints = new ArrayList<>(observations.size());
        double cumulativeDistance = 0.0;
        Double maxWind = null;
        Double minPres = null;

        for (int i = 0; i < observations.size(); i++) {
            Observation obs = observations.get(i);
            trackPoints.add(new TrackPointDto(
                obs.getTimestampUtc(), obs.getLatitude(), obs.getLongitude(),
                obs.getWindSpeedKts(), obs.getCentralPressureMb()
            ));

            if (obs.getWindSpeedKts() != null) {
                maxWind = (maxWind == null) ? obs.getWindSpeedKts() : Math.max(maxWind, obs.getWindSpeedKts());
            }
            if (obs.getCentralPressureMb() != null) {
                minPres = (minPres == null) ? obs.getCentralPressureMb() : Math.min(minPres, obs.getCentralPressureMb());
            }
            if (i > 0) {
                Observation prev = observations.get(i - 1);
                cumulativeDistance += GeospatialUtils.haversineDistanceKm(
                    prev.getLatitude(), prev.getLongitude(), obs.getLatitude(), obs.getLongitude()
                );
            }
        }

        Instant startTime = observations.getFirst().getTimestampUtc();
        Instant endTime = observations.getLast().getTimestampUtc();
        double durationHours = Math.max(0.0, Duration.between(startTime, endTime).toMinutes() / 60.0);
        Double avgSpeed = GeospatialUtils.calculateSpeedKmh(cumulativeDistance, durationHours);

        return new StormAnalyticsResponse(
            storm.getId(),
            storm.getExternalId(),
            storm.getName(),
            storm.getBasin(),
            observations.size(),
            startTime,
            endTime,
            Math.round(durationHours * 10.0) / 10.0,
            maxWind,
            minPres,
            Math.round(cumulativeDistance * 100.0) / 100.0,
            avgSpeed,
            trackPoints
        );
    }
}

