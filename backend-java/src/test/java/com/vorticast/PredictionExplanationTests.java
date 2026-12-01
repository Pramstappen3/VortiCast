package com.vorticast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vorticast.dto.response.PredictionComparisonResponse;
import com.vorticast.entity.Prediction;
import com.vorticast.entity.Storm;
import com.vorticast.exception.IncompatibleForecastComparisonException;
import com.vorticast.repository.PredictionExplanationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.service.PredictionComparisonService;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class PredictionExplanationTests {

    private final PredictionComparisonService service = new PredictionComparisonService(
        Mockito.mock(PredictionRepository.class),
        Mockito.mock(PredictionExplanationRepository.class)
    );

    private Prediction makePred(
        int id, int stormId, int horizon,
        Double lat, Double lon, Double wind,
        String trackVer, String intensityVer, String snapshotId
    ) {
        Storm s = new Storm();
        s.setId(stormId);
        Prediction p = new Prediction();
        p.setStorm(s);
        p.setForecastHorizonHours(horizon);
        p.setIssuedAtUtc(Instant.parse("2026-11-29T00:00:00Z"));
        p.setValidAtUtc(Instant.parse("2026-11-30T00:00:00Z"));
        p.setPredictedLatitude(lat);
        p.setPredictedLongitude(lon);
        p.setPredictedWindSpeedKts(wind);
        p.setModelName("BaselineRidgeTrackModel");
        p.setModelVersion(trackVer);
        p.setIntensityModelName("BaselineRidgeIntensityModel");
        p.setIntensityModelVersion(intensityVer);
        p.setInputSnapshotId(snapshotId);
        p.setEvaluationMetadata(Map.of("features_snapshot", Map.of("curr_lat", 15.0)));
        return p;
    }

    @Test
    void detectsTrackWindSnapshotAndVersionChanges() {
        Prediction prev = makePred(1, 1, 24, 15.0, -98.0, 70.0, "1.0.0", "1.0.0", "snap_1");
        Prediction curr = makePred(2, 1, 24, 15.5, -97.2, 82.0, "2.0.0", "2.0.0", "snap_2");

        PredictionComparisonResponse res = service.comparePredictions(curr, prev);
        assertThat(res.predictionChanged()).isTrue();
        assertThat(res.trackShiftKm()).isGreaterThan(50.0);
        assertThat(res.windSpeedChangeKts()).isEqualTo(12.0);
        assertThat(res.modelVersionChanged()).isTrue();
        assertThat(res.evidenceCompleteness()).isEqualTo("COMPLETE");
        assertThat(res.reasonCodes()).containsExactlyInAnyOrder(
            "TRACK_SHIFT", "INTENSITY_CHANGE", "INPUT_SNAPSHOT_CHANGED",
            "TRACK_MODEL_VERSION_CHANGED", "INTENSITY_MODEL_VERSION_CHANGED"
        );
        assertThat(res.summary()).contains("Track prediction shifted by");
    }

    @Test
    void identicalPredictionsEmitNoSignificantChange() {
        Prediction prev = makePred(1, 1, 24, 15.0, -98.0, 70.0, "1.0.0", "1.0.0", "snap_1");
        Prediction curr = makePred(2, 1, 24, 15.0, -98.0, 70.0, "1.0.0", "1.0.0", "snap_1");

        PredictionComparisonResponse res = service.comparePredictions(curr, prev);
        assertThat(res.predictionChanged()).isFalse();
        assertThat(res.reasonCodes()).containsExactly("NO_SIGNIFICANT_CHANGE");
        assertThat(res.summary()).contains("No significant track or intensity change");
    }

    @Test
    void missingHistoricalIntensityProvenanceNotTreatedAsModelChange() {
        Prediction prev = makePred(1, 1, 24, 15.0, -98.0, 70.0, "1.0.0", null, "snap_1");
        Prediction curr = makePred(2, 1, 24, 15.0, -98.0, 70.0, "1.0.0", "1.0.0", "snap_1");

        PredictionComparisonResponse res = service.comparePredictions(curr, prev);
        assertThat(res.modelVersionChanged()).isFalse();
        assertThat(res.evidenceCompleteness()).isEqualTo("PARTIAL");
        assertThat(res.limitations()).anyMatch(l -> l.contains("Historical model provenance was incomplete"));
    }

    @Test
    void missingCoordsAndWindHandledSafely() {
        Prediction prev = makePred(1, 1, 24, null, null, null, "1.0.0", "1.0.0", "snap_1");
        Prediction curr = makePred(2, 1, 24, null, null, null, "1.0.0", "1.0.0", "snap_1");

        PredictionComparisonResponse res = service.comparePredictions(curr, prev);
        assertThat(res.evidenceCompleteness()).isEqualTo("LIMITED");
        assertThat(res.reasonCodes()).containsExactly("INSUFFICIENT_COMPARISON_DATA");
    }

    @Test
    void horizonMismatchThrowsIncompatibleException() {
        Prediction prev = makePred(1, 1, 24, 15.0, -98.0, 70.0, "1.0.0", "1.0.0", "snap_1");
        Prediction curr = makePred(2, 1, 48, 15.5, -97.2, 82.0, "1.0.0", "1.0.0", "snap_1");

        assertThatThrownBy(() -> service.comparePredictions(curr, prev))
            .isInstanceOf(IncompatibleForecastComparisonException.class);
    }
}

