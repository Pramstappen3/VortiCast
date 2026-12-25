package com.vorticast.service;

import com.vorticast.client.MlServiceClient;
import com.vorticast.dto.ml.MlObservationInput;
import com.vorticast.dto.ml.MlPredictRequest;
import com.vorticast.dto.ml.MlPredictResponse;
import com.vorticast.dto.request.PredictionRequestDto;
import com.vorticast.dto.response.PredictionIntelligenceDto;
import com.vorticast.dto.response.PredictionResponseDto;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Prediction;
import com.vorticast.entity.Storm;
import com.vorticast.exception.InsufficientObservationsException;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.exception.UnsupportedForecastHorizonException;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.repository.StormRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PredictionService {

    /** The deployed models were trained only on 24-hour targets and ignore any other horizon. */
    static final int SUPPORTED_HORIZON_HOURS = 24;

    private static final DateTimeFormatter SNAPSHOT_FMT =
        DateTimeFormatter.ofPattern("yyyyMMddHHmm").withZone(ZoneOffset.UTC);

    private final StormRepository stormRepository;
    private final ObservationRepository observationRepository;
    private final PredictionRepository predictionRepository;
    private final MlServiceClient mlServiceClient;
    private final PredictionIntelligenceService intelligenceService;

    public PredictionService(
        StormRepository stormRepository,
        ObservationRepository observationRepository,
        PredictionRepository predictionRepository,
        MlServiceClient mlServiceClient,
        PredictionIntelligenceService intelligenceService
    ) {
        this.stormRepository = stormRepository;
        this.observationRepository = observationRepository;
        this.predictionRepository = predictionRepository;
        this.mlServiceClient = mlServiceClient;
        this.intelligenceService = intelligenceService;
    }

    @Transactional
    public PredictionResponseDto generatePrediction(PredictionRequestDto request) {
        if (request.forecastHorizonHours() != SUPPORTED_HORIZON_HOURS) {
            throw new UnsupportedForecastHorizonException(request.forecastHorizonHours(), SUPPORTED_HORIZON_HOURS);
        }
        Integer stormId = Objects.requireNonNull(request.stormId());
        Storm storm = stormRepository.findById(stormId)
            .orElseThrow(() -> new ResourceNotFoundException("Storm", stormId));

        List<Observation> observations = observationRepository.findByStormIdOrderByTimestampUtcAsc(request.stormId());
        if (observations.size() < 2) {
            throw new InsufficientObservationsException(String.valueOf(request.stormId()), observations.size(), 2);
        }

        Observation latestObs = observations.getLast();
        Instant issuanceTime = latestObs.getTimestampUtc();
        Instant validTime = issuanceTime.plus(request.forecastHorizonHours(), ChronoUnit.HOURS);

        List<MlObservationInput> mlInputs = observations.stream()
            .map(o -> new MlObservationInput(
                o.getTimestampUtc(), o.getLatitude(), o.getLongitude(),
                o.getWindSpeedKts(), o.getCentralPressureMb()
            ))
            .toList();

        MlPredictResponse mlResult = mlServiceClient.predict(
            new MlPredictRequest(mlInputs, request.forecastHorizonHours())
        );

        String snapshotId = storm.getExternalId() + "_obs" + observations.size() + "_" + SNAPSHOT_FMT.format(issuanceTime);
        PredictionIntelligenceDto intel = intelligenceService.assess(
            observations,
            issuanceTime,
            request.forecastHorizonHours(),
            mlResult.trackModelName(),
            mlResult.trackModelVersion(),
            mlResult.intensityModelName(),
            mlResult.intensityModelVersion(),
            snapshotId,
            storm.getId()
        );

        Map<String, Object> evalMetadata = new HashMap<>(Map.of(
            "features_snapshot", mlResult.featuresSnapshot() != null ? mlResult.featuresSnapshot() : Map.of(),
            "observations_count", observations.size(),
            "latest_observation_id", latestObs.getId(),
            "horizon_hours", request.forecastHorizonHours(),
            "reliability_tier", intel.reliabilityTier(),
            "reliability_basis", intel.reliabilityBasis(),
            "input_quality_status", intel.inputQualityStatus(),
            "missing_wind_count", intel.missingWindCount(),
            "missing_pressure_count", intel.missingPressureCount(),
            "warnings_count", intel.warnings().size()
        ));
        if (mlResult.factorContributions() != null) {
            evalMetadata.put("factor_contributions", mlResult.factorContributions());
            evalMetadata.put("imputed_inputs", mlResult.imputedInputs() != null ? mlResult.imputedInputs() : List.of());
        }
        if (mlResult.forecastRanges() != null) {
            evalMetadata.put("forecast_ranges", mlResult.forecastRanges());
        }
        if (mlResult.intensityLabel() != null) {
            evalMetadata.put("intensity_label", mlResult.intensityLabel());
        }

        Prediction pred = new Prediction();
        pred.setStorm(storm);
        pred.setIssuedAtUtc(issuanceTime);
        pred.setValidAtUtc(validTime);
        pred.setForecastHorizonHours(request.forecastHorizonHours());
        pred.setPredictedLatitude(mlResult.predictedLatitude());
        pred.setPredictedLongitude(mlResult.predictedLongitude());
        pred.setPredictedWindSpeedKts(mlResult.predictedWindSpeedKts());
        pred.setWindSpeedUnit("knots");
        pred.setModelName(mlResult.trackModelName());
        pred.setModelVersion(mlResult.trackModelVersion());
        pred.setIntensityModelName(mlResult.intensityModelName());
        pred.setIntensityModelVersion(mlResult.intensityModelVersion());
        pred.setInputSnapshotId(snapshotId);
        pred.setEvaluationMetadata(evalMetadata);
        pred.setStatus("completed");

        Prediction saved = predictionRepository.save(pred);
        return PredictionResponseDto.from(saved, intel);
    }
}

