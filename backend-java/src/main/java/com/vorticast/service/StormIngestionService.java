package com.vorticast.service;

import com.vorticast.dto.request.StormIngestionBatchRequest;
import com.vorticast.dto.request.StormIngestionBatchRequest.ObservationPayload;
import com.vorticast.dto.request.StormIngestionBatchRequest.StormPayload;
import com.vorticast.dto.response.DataIngestionRunResponse;
import com.vorticast.dto.response.StormIngestionResultResponse;
import com.vorticast.entity.DataIngestionRun;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
import com.vorticast.repository.DataIngestionRunRepository;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.StormRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StormIngestionService {

    private final StormRepository stormRepository;
    private final ObservationRepository observationRepository;
    private final DataIngestionRunRepository ingestionRunRepository;

    public StormIngestionService(
        StormRepository stormRepository,
        ObservationRepository observationRepository,
        DataIngestionRunRepository ingestionRunRepository
    ) {
        this.stormRepository = stormRepository;
        this.observationRepository = observationRepository;
        this.ingestionRunRepository = ingestionRunRepository;
    }

    @Transactional
    public StormIngestionResultResponse ingestBatch(StormIngestionBatchRequest request) {
        DataIngestionRun run = new DataIngestionRun();
        run.setSourceName(request.sourceName());
        run.setDatasetVersion(request.datasetVersion());
        run.setDatasetChecksumSha256(request.datasetChecksumSha256());
        run.setMetadata(request.metadata() != null ? request.metadata() : Map.of());
        run.setStatus("RUNNING");
        run = ingestionRunRepository.save(run);

        int stormsUpserted = 0;
        int observationsInserted = 0;
        int observationsUpdated = 0;
        int rowsRejected = 0;

        for (StormPayload stormPayload : request.storms()) {
            String dataSource = (stormPayload.dataSource() != null && !stormPayload.dataSource().isBlank())
                ? stormPayload.dataSource().trim()
                : request.sourceName().trim();

            Storm storm = stormRepository.findByExternalId(stormPayload.externalId().trim())
                .orElseGet(Storm::new);
            storm.setExternalId(stormPayload.externalId().trim());
            if (stormPayload.name() != null && !stormPayload.name().isBlank()) {
                storm.setName(stormPayload.name().trim());
            }
            storm.setBasin(stormPayload.basin().trim());
            storm.setDataSource(dataSource);
            storm = stormRepository.save(storm);
            stormsUpserted++;

            List<Observation> existingObs = observationRepository.findByStormIdOrderByTimestampUtcAsc(storm.getId());
            Map<ObsKey, Observation> existingByKey = new HashMap<>(existingObs.size());
            Instant minTime = storm.getStartTime();
            Instant maxTime = storm.getEndTime();
            for (Observation obs : existingObs) {
                existingByKey.put(new ObsKey(obs.getTimestampUtc(), obs.getDataSource()), obs);
            }

            List<Observation> toSave = new ArrayList<>();
            for (ObservationPayload obsPayload : stormPayload.observations()) {
                if (isInvalidObservation(obsPayload)) {
                    rowsRejected++;
                    continue;
                }

                ObsKey key = new ObsKey(obsPayload.timestampUtc(), dataSource);
                Observation target = existingByKey.get(key);
                boolean isNew = (target == null);
                if (target == null) {
                    target = new Observation();
                    target.setStorm(storm);
                    target.setTimestampUtc(obsPayload.timestampUtc());
                    target.setDataSource(dataSource);
                    target.setWindSpeedUnit("knots");
                    target.setPressureUnit("mb");
                    existingByKey.put(key, target);
                }

                target.setLatitude(obsPayload.latitude());
                target.setLongitude(obsPayload.longitude());
                target.setWindSpeedKts(sanitizeWind(obsPayload.windSpeedKts()));
                target.setCentralPressureMb(sanitizePressure(obsPayload.centralPressureMb()));
                if (obsPayload.sourceRecordId() != null) {
                    target.setSourceRecordId(obsPayload.sourceRecordId());
                }
                if (obsPayload.qualityIndicator() != null) {
                    target.setQualityIndicator(obsPayload.qualityIndicator());
                }
                toSave.add(target);

                if (isNew) {
                    observationsInserted++;
                } else {
                    observationsUpdated++;
                }

                if (minTime == null || obsPayload.timestampUtc().isBefore(minTime)) {
                    minTime = obsPayload.timestampUtc();
                }
                if (maxTime == null || obsPayload.timestampUtc().isAfter(maxTime)) {
                    maxTime = obsPayload.timestampUtc();
                }
            }

            if (!toSave.isEmpty()) {
                observationRepository.saveAll(toSave);
            }

            if (!Objects.equals(minTime, storm.getStartTime()) || !Objects.equals(maxTime, storm.getEndTime())) {
                storm.setStartTime(minTime);
                storm.setEndTime(maxTime);
                stormRepository.save(storm);
            }
        }

        run.setStatus("COMPLETED");
        run.setCompletedAtUtc(Instant.now());
        run.setStormsUpserted(stormsUpserted);
        run.setObservationsInserted(observationsInserted);
        run.setObservationsUpdated(observationsUpdated);
        run.setRowsRejected(rowsRejected);
        run = ingestionRunRepository.save(run);

        return new StormIngestionResultResponse(
            run.getId(),
            run.getSourceName(),
            run.getDatasetVersion(),
            run.getStatus(),
            stormsUpserted,
            observationsInserted,
            observationsUpdated,
            rowsRejected,
            run.getCompletedAtUtc()
        );
    }

    @Transactional(readOnly = true)
    public List<DataIngestionRunResponse> listRuns(int page, int size) {
        return ingestionRunRepository
            .findAllByOrderByStartedAtUtcDesc(PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size))))
            .getContent()
            .stream()
            .map(DataIngestionRunResponse::from)
            .toList();
    }

    private static boolean isInvalidObservation(ObservationPayload obs) {
        return obs.latitude() == null || obs.longitude() == null
            || Double.isNaN(obs.latitude()) || Double.isNaN(obs.longitude())
            || obs.latitude() < -90.0 || obs.latitude() > 90.0
            || obs.longitude() < -180.0 || obs.longitude() > 180.0;
    }

    private static Double sanitizeWind(Double wind) {
        if (wind == null || Double.isNaN(wind) || wind < 0.0) {
            return null;
        }
        return wind;
    }

    private static Double sanitizePressure(Double pressure) {
        if (pressure == null || Double.isNaN(pressure) || pressure <= 0.0) {
            return null;
        }
        return pressure;
    }

    private record ObsKey(Instant timestampUtc, String dataSource) {}
}
