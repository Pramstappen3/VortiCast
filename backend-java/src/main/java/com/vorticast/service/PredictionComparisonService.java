package com.vorticast.service;

import com.vorticast.dto.response.PredictionComparisonResponse;
import com.vorticast.dto.response.PredictionComparisonResponse.ChangeAttribution;
import com.vorticast.dto.response.PredictionComparisonResponse.ChangedInputItem;
import com.vorticast.dto.response.PredictionComparisonResponse.DetectedChangeItem;
import com.vorticast.dto.response.PredictionComparisonResponse.EvidenceItem;
import com.vorticast.entity.Prediction;
import com.vorticast.entity.PredictionExplanation;
import com.vorticast.exception.IncompatibleForecastComparisonException;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.PredictionExplanationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.util.GeospatialUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PredictionComparisonService {

    public static final double TRACK_SHIFT_THRESHOLD_KM = 0.1;
    public static final double UNUSUAL_TRACK_SHIFT_KM = 150.0;
    public static final double WIND_CHANGE_THRESHOLD_KTS = 0.1;
    public static final double UNUSUAL_WIND_CHANGE_KTS = 20.0;

    private static final List<String> STANDARD_LIMITATIONS = List.of(
        "Quantified track and intensity shifts represent measured differences between forecast runs, NOT proven physical causation.",
        "Atmospheric environmental drivers (sea surface temperature, vertical wind shear) are not causally attributed unless explicitly modeled.",
        "If model versions or input observation intervals changed, shifts reflect combined effects of new inputs and algorithmic updates."
    );

    private final PredictionRepository predictionRepository;
    private final PredictionExplanationRepository explanationRepository;

    public PredictionComparisonService(
        PredictionRepository predictionRepository,
        PredictionExplanationRepository explanationRepository
    ) {
        this.predictionRepository = predictionRepository;
        this.explanationRepository = explanationRepository;
    }

    @Transactional
    public PredictionComparisonResponse explainPredictionChanges(Integer predictionId) {
        Prediction current = predictionRepository.findById(Objects.requireNonNull(predictionId))
            .orElseThrow(() -> new ResourceNotFoundException("Prediction", predictionId));

        List<Prediction> history = predictionRepository.findByStormIdOrderByCreatedAtAsc(current.getStorm().getId())
            .stream()
            .filter(p -> p.getForecastHorizonHours().equals(current.getForecastHorizonHours()))
            .filter(p -> p.getId() < current.getId())
            .toList();

        if (history.isEmpty()) {
            throw new ResourceNotFoundException("Previous prediction for storm " + current.getStorm().getId(), "prior_to_" + predictionId);
        }

        return compareAndPersist(current, history.getLast());
    }

    public PredictionComparisonResponse comparePredictions(Prediction current, Prediction previous) {
        return compareAndPersist(current, previous);
    }

    private PredictionComparisonResponse compareAndPersist(Prediction current, Prediction previous) {
        if (!current.getStorm().getId().equals(previous.getStorm().getId())) {
            throw new IncompatibleForecastComparisonException("Cannot compare predictions from different storms.");
        }
        if (!current.getForecastHorizonHours().equals(previous.getForecastHorizonHours())) {
            throw new IncompatibleForecastComparisonException(
                "Forecast horizons differ (" + previous.getForecastHorizonHours() + "h vs " + current.getForecastHorizonHours() + "h)."
            );
        }

        List<String> variablesChanged = new ArrayList<>();
        List<String> reasonCodes = new ArrayList<>();
        List<DetectedChangeItem> detectedChanges = new ArrayList<>();
        List<EvidenceItem> evidence = new ArrayList<>();
        List<String> limitations = new ArrayList<>(STANDARD_LIMITATIONS);

        Double trackShiftKm = null;
        boolean hasCoords = current.getPredictedLatitude() != null && current.getPredictedLongitude() != null
            && previous.getPredictedLatitude() != null && previous.getPredictedLongitude() != null;
        if (hasCoords) {
            trackShiftKm = GeospatialUtils.haversineDistanceKm(
                previous.getPredictedLatitude(), previous.getPredictedLongitude(),
                current.getPredictedLatitude(), current.getPredictedLongitude()
            );
            if (trackShiftKm > TRACK_SHIFT_THRESHOLD_KM) {
                variablesChanged.add("track_position");
                reasonCodes.add("TRACK_SHIFT");
                if (trackShiftKm > UNUSUAL_TRACK_SHIFT_KM) {
                    reasonCodes.add("UNUSUAL_TRACK_SHIFT");
                }
                String desc = "Predicted cyclone track shifted by " + trackShiftKm + " km over the "
                    + current.getForecastHorizonHours() + "h forecast horizon.";
                detectedChanges.add(new DetectedChangeItem(
                    "TRACK_CHANGE", trackShiftKm > UNUSUAL_TRACK_SHIFT_KM ? "UNUSUAL_TRACK_SHIFT" : "TRACK_SHIFT",
                    List.of(previous.getPredictedLatitude(), previous.getPredictedLongitude()),
                    List.of(current.getPredictedLatitude(), current.getPredictedLongitude()),
                    trackShiftKm, desc
                ));
            }
            evidence.add(new EvidenceItem(
                "track_shift",
                "Predicted center shifted by " + trackShiftKm + " km over " + current.getForecastHorizonHours() + "h horizon.",
                Map.of(
                    "previous_coords", List.of(previous.getPredictedLatitude(), previous.getPredictedLongitude()),
                    "current_coords", List.of(current.getPredictedLatitude(), current.getPredictedLongitude()),
                    "shift_km", trackShiftKm
                )
            ));
        } else {
            limitations.add("Coordinate data was missing for one or both predictions; track displacement could not be computed.");
        }

        Double windDeltaKts = null;
        boolean hasWind = current.getPredictedWindSpeedKts() != null && previous.getPredictedWindSpeedKts() != null;
        if (hasWind) {
            windDeltaKts = Math.round((current.getPredictedWindSpeedKts() - previous.getPredictedWindSpeedKts()) * 10.0) / 10.0;
            if (Math.abs(windDeltaKts) > WIND_CHANGE_THRESHOLD_KTS) {
                variablesChanged.add("wind_speed");
                reasonCodes.add("INTENSITY_CHANGE");
                if (Math.abs(windDeltaKts) > UNUSUAL_WIND_CHANGE_KTS) {
                    reasonCodes.add("UNUSUAL_INTENSITY_SHIFT");
                }
                String dir = windDeltaKts > 0 ? "increased" : "decreased";
                String desc = "Predicted wind intensity " + dir + " by " + Math.abs(windDeltaKts) + " kts ("
                    + previous.getPredictedWindSpeedKts() + " -> " + current.getPredictedWindSpeedKts() + " kts).";
                detectedChanges.add(new DetectedChangeItem(
                    "INTENSITY_CHANGE",
                    Math.abs(windDeltaKts) > UNUSUAL_WIND_CHANGE_KTS ? "UNUSUAL_INTENSITY_SHIFT" : "INTENSITY_CHANGE",
                    previous.getPredictedWindSpeedKts(), current.getPredictedWindSpeedKts(), windDeltaKts, desc
                ));
            }
            evidence.add(new EvidenceItem(
                "wind_intensity",
                "Predicted wind changed by " + windDeltaKts + " knots (" + previous.getPredictedWindSpeedKts() + " -> " + current.getPredictedWindSpeedKts() + " kts).",
                Map.of(
                    "previous_wind_kts", previous.getPredictedWindSpeedKts(),
                    "current_wind_kts", current.getPredictedWindSpeedKts(),
                    "delta_kts", windDeltaKts
                )
            ));
        } else {
            limitations.add("Wind speed data was missing for one or both predictions; intensity delta could not be computed.");
        }

        boolean snapshotChanged = current.getInputSnapshotId() != null && previous.getInputSnapshotId() != null
            && !Objects.equals(current.getInputSnapshotId(), previous.getInputSnapshotId());
        if (snapshotChanged) {
            reasonCodes.add("INPUT_SNAPSHOT_CHANGED");
            detectedChanges.add(new DetectedChangeItem(
                "NEW_OBSERVATION_DATA", "INPUT_SNAPSHOT_CHANGED",
                previous.getInputSnapshotId(), current.getInputSnapshotId(), "updated",
                "Underlying observation snapshot changed between forecast runs."
            ));
        }

        boolean trackVersionKnown = current.getModelVersion() != null && previous.getModelVersion() != null;
        boolean trackVersionChanged = trackVersionKnown
            && (!Objects.equals(current.getModelVersion(), previous.getModelVersion())
                || !Objects.equals(current.getModelName(), previous.getModelName()));

        boolean intensityVersionKnown = current.getIntensityModelVersion() != null && previous.getIntensityModelVersion() != null;
        boolean intensityVersionChanged = intensityVersionKnown
            && (!Objects.equals(current.getIntensityModelVersion(), previous.getIntensityModelVersion())
                || !Objects.equals(current.getIntensityModelName(), previous.getIntensityModelName()));

        if (trackVersionChanged) {
            reasonCodes.add("TRACK_MODEL_VERSION_CHANGED");
            detectedChanges.add(new DetectedChangeItem(
                "MODEL_VERSION_CHANGE", "TRACK_MODEL_VERSION_CHANGED",
                previous.getModelVersion(), current.getModelVersion(), "upgraded",
                "Track model version changed from " + previous.getModelVersion() + " to " + current.getModelVersion() + "."
            ));
        }
        if (intensityVersionChanged) {
            reasonCodes.add("INTENSITY_MODEL_VERSION_CHANGED");
            detectedChanges.add(new DetectedChangeItem(
                "MODEL_VERSION_CHANGE", "INTENSITY_MODEL_VERSION_CHANGED",
                previous.getIntensityModelVersion(), current.getIntensityModelVersion(), "upgraded",
                "Intensity model version changed from " + previous.getIntensityModelVersion() + " to " + current.getIntensityModelVersion() + "."
            ));
        }
        if (!trackVersionKnown || !intensityVersionKnown) {
            limitations.add("Historical model provenance was incomplete for at least one model; missing versions were not treated as a model change.");
        }

        boolean modelChanged = trackVersionChanged || intensityVersionChanged;
        if (modelChanged) {
            variablesChanged.add("model_configuration");
            evidence.add(new EvidenceItem(
                "model_version",
                "Model configuration changed between forecast runs.",
                Map.of(
                    "previous_track_version", previous.getModelVersion() != null ? previous.getModelVersion() : "Not recorded",
                    "current_track_version", current.getModelVersion() != null ? current.getModelVersion() : "Not recorded",
                    "previous_intensity_version", previous.getIntensityModelVersion() != null ? previous.getIntensityModelVersion() : "Not recorded",
                    "current_intensity_version", current.getIntensityModelVersion() != null ? current.getIntensityModelVersion() : "Not recorded"
                )
            ));
        }

        if (reasonCodes.isEmpty()) {
            reasonCodes.add((!hasCoords || !hasWind) ? "INSUFFICIENT_COMPARISON_DATA" : "NO_SIGNIFICANT_CHANGE");
        }

        String completeness = (hasCoords && hasWind && trackVersionKnown && intensityVersionKnown)
            ? "COMPLETE"
            : ((hasCoords || hasWind) ? "PARTIAL" : "LIMITED");

        String summary = buildSummary(trackShiftKm, windDeltaKts, snapshotChanged, modelChanged, hasCoords, hasWind);
        List<ChangedInputItem> changedInputs = extractChangedInputs(current, previous);
        ChangeAttribution attribution = ChangeAttributionCalculator.calculate(current, previous);
        if (attribution != null) {
            limitations.add("Factor contributions show how the model used its inputs, not what physically caused the storm to change.");
            if (!attribution.imputedFactors().isEmpty()) {
                limitations.add("Default values replaced missing observations for: "
                    + attribution.imputedFactors().stream().map(ChangeAttributionCalculator::label).collect(Collectors.joining(", "))
                    + ". Their contributions may not reflect real changes.");
            }
        } else if (modelChanged) {
            limitations.add("Factor contributions are not available because different models produced the two forecasts.");
        } else {
            limitations.add("Factor contributions are not available because they were not recorded for both forecasts.");
        }

        if (current.getId() != null && previous.getId() != null) {
            PredictionExplanation explanation = new PredictionExplanation();
            explanation.setCurrentPrediction(current);
            explanation.setPreviousPrediction(previous);
            explanation.setTrackShiftKm(trackShiftKm);
            explanation.setWindSpeedChangeKts(windDeltaKts);
            explanation.setVariablesChanged(variablesChanged);
            explanation.setModelVersionChanged(modelChanged);
            explanation.setPreviousModelVersion(previous.getModelVersion());
            explanation.setCurrentModelVersion(current.getModelVersion());
            explanation.setExplanationMethod("RULE_BASED_METRIC_DIFFERENCING_AND_PROVENANCE");
            explanation.setLimitations(limitations);
            explanationRepository.save(explanation);
        }

        return new PredictionComparisonResponse(
            current.getId(),
            previous.getId(),
            !variablesChanged.isEmpty() || snapshotChanged,
            trackShiftKm,
            windDeltaKts,
            modelChanged,
            previous.getModelVersion(),
            current.getModelVersion(),
            previous.getIntensityModelVersion(),
            current.getIntensityModelVersion(),
            current.getIssuedAtUtc(),
            summary,
            completeness,
            reasonCodes,
            detectedChanges,
            variablesChanged,
            changedInputs,
            attribution,
            "RULE_BASED_METRIC_DIFFERENCING_AND_PROVENANCE",
            evidence,
            limitations
        );
    }

    private String buildSummary(
        Double trackShiftKm,
        Double windDeltaKts,
        boolean snapshotChanged,
        boolean modelChanged,
        boolean hasCoords,
        boolean hasWind
    ) {
        if (!hasCoords && !hasWind) {
            return "Comparison evidence is incomplete due to missing coordinate and wind fields.";
        }
        List<String> parts = new ArrayList<>();
        if (trackShiftKm != null && trackShiftKm > TRACK_SHIFT_THRESHOLD_KM) {
            parts.add("Track prediction shifted by " + trackShiftKm + " km");
        }
        if (windDeltaKts != null && Math.abs(windDeltaKts) > WIND_CHANGE_THRESHOLD_KTS) {
            parts.add("predicted wind " + (windDeltaKts > 0 ? "increased" : "decreased") + " by " + Math.abs(windDeltaKts) + " kts");
        }
        if (parts.isEmpty()) {
            parts.add("No significant track or intensity change was detected");
        }
        if (snapshotChanged) {
            parts.add("the observation snapshot changed");
        }
        if (modelChanged) {
            parts.add("a model-version change occurred");
        } else {
            parts.add("no model-version change was detected");
        }
        return String.join("; ", parts) + ".";
    }

    private List<ChangedInputItem> extractChangedInputs(Prediction current, Prediction previous) {
        List<ChangedInputItem> changed = new ArrayList<>();
        Map<String, Object> currMeta = current.getEvaluationMetadata() != null ? current.getEvaluationMetadata() : Map.of();
        Map<String, Object> prevMeta = previous.getEvaluationMetadata() != null ? previous.getEvaluationMetadata() : Map.of();
        Object currFeatObj = currMeta.get("features_snapshot");
        Object prevFeatObj = prevMeta.get("features_snapshot");

        if (currFeatObj instanceof Map<?, ?> currFeat && prevFeatObj instanceof Map<?, ?> prevFeat) {
            for (Map.Entry<?, ?> entry : currFeat.entrySet()) {
                String key = String.valueOf(entry.getKey());
                Object currVal = entry.getValue();
                Object prevVal = prevFeat.get(key);
                if (prevVal != null && !Objects.equals(currVal, prevVal)) {
                    Object diff = (currVal instanceof Number c && prevVal instanceof Number p)
                        ? Math.round((c.doubleValue() - p.doubleValue()) * 1000.0) / 1000.0
                        : "modified";
                    changed.add(new ChangedInputItem(
                        key, prevVal, currVal, diff,
                        "Feature '" + key + "' shifted from " + prevVal + " to " + currVal + " (delta: " + diff + ")."
                    ));
                }
            }
        } else if (!Objects.equals(current.getInputSnapshotId(), previous.getInputSnapshotId())) {
            changed.add(new ChangedInputItem(
                "input_snapshot_id",
                previous.getInputSnapshotId(),
                current.getInputSnapshotId(),
                "updated_snapshot",
                "New observations were ingested between forecast issuances."
            ));
        }
        return changed;
    }
}
