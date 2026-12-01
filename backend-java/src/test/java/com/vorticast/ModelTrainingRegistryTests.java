package com.vorticast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.client.MlServiceClient;
import com.vorticast.dto.ml.MlHealthResponse;
import com.vorticast.entity.ModelEvaluation;
import com.vorticast.entity.ModelTrainingRun;
import com.vorticast.repository.ModelEvaluationRepository;
import com.vorticast.repository.ModelLifecycleRecordRepository;
import com.vorticast.repository.ModelTrainingRunRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "vorticast.internal-import-token=test-registry-token"
})
@SuppressWarnings("null")
class ModelTrainingRegistryTests {

    private static final String TOKEN = "test-registry-token";
    private static final String SHA_A = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String SHA_B = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    @Autowired private MockMvc mockMvc;
    @Autowired private ModelLifecycleRecordRepository lifecycleRepository;
    @Autowired private ModelTrainingRunRepository trainingRunRepository;
    @Autowired private ModelEvaluationRepository evaluationRepository;
    @MockitoBean private MlServiceClient mlServiceClient;

    @BeforeEach
    void setup() {
        lifecycleRepository.deleteAll();
        trainingRunRepository.deleteAll();
        evaluationRepository.deleteAll();
        when(mlServiceClient.checkHealth()).thenReturn(Optional.of(
            new MlHealthResponse("ok", "vorticast-ml", "1.0.0", "1.0.0", true, true, "1.0.0", "1.0.0")
        ));
    }

    @Test
    void trainingRunRegistrationDuplicateRejectionAndFailedRunPersistence() throws Exception {
        String completedPayload = """
            {
              "run_id": "run_test_001",
              "model_family": "BaselineRidge",
              "model_version": "2.1.0-test",
              "status": "COMPLETED",
              "dataset_name": "IBTrACS",
              "dataset_version": "v04r01",
              "dataset_sha256": "%s",
              "dataset_row_count": 1000,
              "storm_count": 12,
              "train_storm_count": 6,
              "val_storm_count": 2,
              "test_storm_count": 4,
              "forecast_horizon_hours": 24,
              "random_seed": 42,
              "validation_metrics": {"track_mean_error_km": 42.5},
              "split_manifest": {"strategy": "storm_aware_chronological", "train_storms": 6, "val_storms": 2, "test_storms": 4},
              "artifact_manifest": {
                "track_artifact_sha256": "%s",
                "intensity_artifact_sha256": "%s"
              }
            }
            """.formatted(SHA_A, SHA_A, SHA_B);

        // Auth checks
        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .contentType(MediaType.APPLICATION_JSON)
                .content(completedPayload))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", "wrong")
                .contentType(MediaType.APPLICATION_JSON)
                .content(completedPayload))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(completedPayload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.run_id").value("run_test_001"))
            .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Duplicate run_id -> 409 CONFLICT
        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(completedPayload))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error").value("DUPLICATE_TRAINING_RUN"));

        // Failed run persistence
        String failedPayload = """
            {
              "run_id": "run_test_failed",
              "model_family": "BaselineRidge",
              "model_version": "2.1.0-fail",
              "status": "FAILED",
              "dataset_name": "IBTrACS",
              "dataset_sha256": "%s",
              "error_summary": "Insufficient validation storms"
            }
            """.formatted(SHA_A);

        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(failedPayload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("FAILED"));

        mockMvc.perform(get("/api/v1/models/training/runs").param("page", "0").param("size", "10"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.items", Matchers.hasSize(2)));
    }

    @Test
    void controlledModelLifecycleEnforcesEligibilityAndBlocksAutoPromotion() throws Exception {
        // 1. Register completed training run + held-out evaluation
        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "run_id": "run_lc_001",
                      "model_family": "BaselineRidge",
                      "model_version": "2.1.0-rc1",
                      "status": "COMPLETED",
                      "dataset_name": "IBTrACS",
                      "dataset_version": "v04r01",
                      "dataset_sha256": "%s",
                      "split_manifest": {"strategy": "storm_aware_chronological"},
                      "artifact_manifest": {
                        "track_artifact_sha256": "%s",
                        "intensity_artifact_sha256": "%s"
                      }
                    }
                    """.formatted(SHA_A, SHA_A, SHA_B)))
            .andExpect(status().isCreated());

        ModelEvaluation eval = new ModelEvaluation();
        eval.setEvaluationId("eval-lc-001");
        eval.setEvaluatedAtUtc(Instant.now());
        eval.setModelName("BaselineRidgeTrackModel");
        eval.setModelVersion("2.1.0-rc1");
        eval.setDatasetName("IBTrACS");
        eval.setDatasetVersion("v04r01");
        eval.setDatasetSplit("test");
        eval.setEvaluationMethod("storm_aware_chronological_holdout");
        eval.setForecastHorizonHours(24);
        eval.setTrackSampleCount(100);
        eval.setIntensitySampleCount(90);
        eval.setAdditionalMetadata(Map.of(
            "training_run_id", "run_lc_001",
            "dataset_sha256", SHA_A
        ));
        evaluationRepository.save(eval);

        // 2. Register lifecycle with checksum_verified=false -> starts at TRAINED, promotion_eligible=false
        mockMvc.perform(post("/api/v1/internal/models/lifecycle/register")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "model_name": "BaselineRidgeTrackModel",
                      "model_version": "2.1.0-rc1",
                      "training_run_id_str": "run_lc_001",
                      "evaluation_id": "eval-lc-001",
                      "lifecycle_state": "DEPLOYED",
                      "track_artifact_path": "ml/saved_models/v2.1.0/track.joblib",
                      "track_artifact_sha256": "%s",
                      "intensity_artifact_path": "ml/saved_models/v2.1.0/intensity.joblib",
                      "intensity_artifact_sha256": "%s",
                      "checksum_verified": true
                    }
                    """.formatted(SHA_A, SHA_B)))
            .andExpect(status().isCreated())
            // Must start at TRAINED even if caller passed DEPLOYED!
            .andExpect(jsonPath("$.lifecycle_state").value("TRAINED"))
            .andExpect(jsonPath("$.promotion_eligible").value(true));

        // 3. Invalid skip TRAINED -> APPROVED must be rejected (409)
        mockMvc.perform(post("/api/v1/internal/models/lifecycle/BaselineRidgeTrackModel/2.1.0-rc1/transition")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"target_state\":\"APPROVED\",\"approved_by\":\"lead\"}"))
            .andExpect(status().isConflict());

        // 4. Valid progression: TRAINED -> EVALUATED -> REVIEW_REQUIRED -> APPROVED
        mockMvc.perform(post("/api/v1/internal/models/lifecycle/BaselineRidgeTrackModel/2.1.0-rc1/transition")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"target_state\":\"EVALUATED\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lifecycle_state").value("EVALUATED"));

        mockMvc.perform(post("/api/v1/internal/models/lifecycle/BaselineRidgeTrackModel/2.1.0-rc1/transition")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"target_state\":\"REVIEW_REQUIRED\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lifecycle_state").value("REVIEW_REQUIRED"));

        // Approval without approved_by fails (400)
        mockMvc.perform(post("/api/v1/internal/models/lifecycle/BaselineRidgeTrackModel/2.1.0-rc1/transition")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"target_state\":\"APPROVED\"}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/internal/models/lifecycle/BaselineRidgeTrackModel/2.1.0-rc1/transition")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"target_state\":\"APPROVED\",\"approved_by\":\"qa_lead\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lifecycle_state").value("APPROVED"))
            .andExpect(jsonPath("$.approved_by").value("qa_lead"));

        assertThat(lifecycleRepository.findByModelNameAndModelVersion("BaselineRidgeTrackModel", "2.1.0-rc1"))
            .isPresent();

        // Public lifecycle DTOs must not expose internal filesystem paths
        mockMvc.perform(get("/api/v1/models/lifecycle/BaselineRidgeTrackModel/2.1.0-rc1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.track_artifact_path").doesNotExist())
            .andExpect(jsonPath("$.intensity_artifact_path").doesNotExist());

        // Transition APPROVED -> DEPLOYED fails without deployment_reference
        mockMvc.perform(post("/api/v1/internal/models/lifecycle/BaselineRidgeTrackModel/2.1.0-rc1/transition")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"target_state\":\"DEPLOYED\"}"))
            .andExpect(status().isConflict());

        // Transition APPROVED -> DEPLOYED fails when runtime reports 1.0.0 instead of 2.1.0-rc1
        mockMvc.perform(post("/api/v1/internal/models/lifecycle/BaselineRidgeTrackModel/2.1.0-rc1/transition")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"target_state\":\"DEPLOYED\",\"deployment_reference\":\"rel-2.1.0-rc1\"}"))
            .andExpect(status().isConflict());

        // Transition APPROVED -> DEPLOYED succeeds only when runtime reports matching version + deployment_reference
        when(mlServiceClient.checkHealth()).thenReturn(Optional.of(
            new MlHealthResponse("ok", "vorticast-ml", "2.1.0-rc1", "2.1.0-rc1", true, true, "2.1.0-rc1", "2.1.0-rc1")
        ));
        mockMvc.perform(post("/api/v1/internal/models/lifecycle/BaselineRidgeTrackModel/2.1.0-rc1/transition")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"target_state\":\"DEPLOYED\",\"deployment_reference\":\"rel-2.1.0-rc1\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lifecycle_state").value("DEPLOYED"));
    }

    @Test
    void authenticationIsCheckedBeforeRequestBodyValidation() throws Exception {
        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/internal/models/lifecycle/register")
                .header("X-Internal-Token", "wrong-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/internal/models/lifecycle/M/1.0/transition")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isUnauthorized());

        // Syntactically malformed JSON must also return 401/403 before Jackson 400, and 400 with valid token
        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{not-valid-json"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", "wrong-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{not-valid-json"))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{not-valid-json"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void checksumMismatchAndIncompleteTrainingRunAreRejectedOnLifecycleRegister() throws Exception {
        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "run_id": "run_running_001",
                      "model_family": "BaselineRidge",
                      "model_version": "2.2.0",
                      "status": "RUNNING",
                      "dataset_name": "IBTrACS",
                      "dataset_sha256": "%s"
                    }
                    """.formatted(SHA_A)))
            .andExpect(status().isCreated());

        // Non-COMPLETED training run must be rejected
        mockMvc.perform(post("/api/v1/internal/models/lifecycle/register")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "model_name": "BaselineRidgeTrackModel",
                      "model_version": "2.2.0",
                      "training_run_id_str": "run_running_001",
                      "track_artifact_path": "track.joblib",
                      "track_artifact_sha256": "%s",
                      "intensity_artifact_path": "int.joblib",
                      "intensity_artifact_sha256": "%s",
                      "checksum_verified": true
                    }
                    """.formatted(SHA_A, SHA_B)))
            .andExpect(status().isBadRequest());

        // Complete the run, then supply mismatched checksum even with checksum_verified=true
        mockMvc.perform(post("/api/v1/internal/models/training/runs/run_running_001/transition")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "status": "COMPLETED",
                      "split_manifest": {"strategy": "storm_aware"},
                      "artifact_manifest": {
                        "track_artifact_sha256": "%s",
                        "intensity_artifact_sha256": "%s"
                      }
                    }
                    """.formatted(SHA_A, SHA_B)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"));

        mockMvc.perform(post("/api/v1/internal/models/lifecycle/register")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "model_name": "BaselineRidgeTrackModel",
                      "model_version": "2.2.0",
                      "training_run_id_str": "run_running_001",
                      "track_artifact_path": "track.joblib",
                      "track_artifact_sha256": "%s",
                      "intensity_artifact_path": "int.joblib",
                      "intensity_artifact_sha256": "%s",
                      "checksum_verified": true
                    }
                    """.formatted(SHA_B, SHA_B)))
            .andExpect(status().isBadRequest());
    }

    @Test
    void evaluationBindingRejectsAllMissingOrIncompatibleMetadataFailClosed() throws Exception {
        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "run_id": "run_bind_001",
                      "model_family": "BaselineRidge",
                      "model_version": "2.3.0",
                      "status": "COMPLETED",
                      "dataset_name": "IBTrACS",
                      "dataset_version": "v04r01",
                      "dataset_sha256": "%s",
                      "forecast_horizon_hours": 24,
                      "split_manifest": {"strategy": "storm_aware"},
                      "artifact_manifest": {
                        "track_artifact_sha256": "%s",
                        "intensity_artifact_sha256": "%s"
                      }
                    }
                    """.formatted(SHA_A, SHA_A, SHA_B)))
            .andExpect(status().isCreated());

        // Valid matching evaluation -> promotion_eligible=true
        saveEval("eval-valid", "BaselineRidgeTrackModel", "2.3.0", "IBTrACS", "v04r01", "test", 24, 50, 50,
            Map.of("training_run_id", "run_bind_001", "dataset_sha256", SHA_A));
        mockMvc.perform(post("/api/v1/internal/models/lifecycle/register")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "model_name": "BaselineRidgeTrackModel",
                      "model_version": "2.3.0",
                      "training_run_id_str": "run_bind_001",
                      "evaluation_id": "eval-valid",
                      "track_artifact_path": "track.joblib",
                      "track_artifact_sha256": "%s",
                      "intensity_artifact_path": "int.joblib",
                      "intensity_artifact_sha256": "%s"
                    }
                    """.formatted(SHA_A, SHA_B)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.promotion_eligible").value(true))
            .andExpect(jsonPath("$.eligibility_reasons", Matchers.empty()));

        // All fail-closed evaluation cases
        saveEval("eval-null-meta", "BaselineRidgeTrackModel", "2.3.0-a", "IBTrACS", "v04r01", "test", 24, 50, 50, null);
        saveEval("eval-no-runid", "BaselineRidgeTrackModel", "2.3.0-b", "IBTrACS", "v04r01", "test", 24, 50, 50,
            Map.of("dataset_sha256", SHA_A));
        saveEval("eval-bad-runid", "BaselineRidgeTrackModel", "2.3.0-c", "IBTrACS", "v04r01", "test", 24, 50, 50,
            Map.of("training_run_id", "run_other", "dataset_sha256", SHA_A));
        saveEval("eval-no-sha", "BaselineRidgeTrackModel", "2.3.0-d", "IBTrACS", "v04r01", "test", 24, 50, 50,
            Map.of("training_run_id", "run_bind_001"));
        saveEval("eval-bad-sha-fmt", "BaselineRidgeTrackModel", "2.3.0-e", "IBTrACS", "v04r01", "test", 24, 50, 50,
            Map.of("training_run_id", "run_bind_001", "dataset_sha256", "not-hex"));
        saveEval("eval-wrong-sha", "BaselineRidgeTrackModel", "2.3.0-f", "IBTrACS", "v04r01", "test", 24, 50, 50,
            Map.of("training_run_id", "run_bind_001", "dataset_sha256", SHA_B));
        saveEval("eval-wrong-dsver", "BaselineRidgeTrackModel", "2.3.0-g", "IBTrACS", "v04r00", "test", 24, 50, 50,
            Map.of("training_run_id", "run_bind_001", "dataset_sha256", SHA_A));
        saveEval("eval-wrong-dsname", "BaselineRidgeTrackModel", "2.3.0-h", "HURDAT2", "v04r01", "test", 24, 50, 50,
            Map.of("training_run_id", "run_bind_001", "dataset_sha256", SHA_A));
        saveEval("eval-wrong-mname", "OtherModel", "2.3.0-i", "IBTrACS", "v04r01", "test", 24, 50, 50,
            Map.of("training_run_id", "run_bind_001", "dataset_sha256", SHA_A));
        saveEval("eval-wrong-mver", "BaselineRidgeTrackModel", "1.0.0", "IBTrACS", "v04r01", "test", 24, 50, 50,
            Map.of("training_run_id", "run_bind_001", "dataset_sha256", SHA_A));
        saveEval("eval-val-split", "BaselineRidgeTrackModel", "2.3.0-k", "IBTrACS", "v04r01", "val", 24, 50, 50,
            Map.of("training_run_id", "run_bind_001", "dataset_sha256", SHA_A));
        saveEval("eval-zero-track", "BaselineRidgeTrackModel", "2.3.0-l", "IBTrACS", "v04r01", "test", 24, 0, 50,
            Map.of("training_run_id", "run_bind_001", "dataset_sha256", SHA_A));
        saveEval("eval-zero-int", "BaselineRidgeTrackModel", "2.3.0-m", "IBTrACS", "v04r01", "test", 24, 50, 0,
            Map.of("training_run_id", "run_bind_001", "dataset_sha256", SHA_A));
        saveEval("eval-wrong-hrz", "BaselineRidgeTrackModel", "2.3.0-n", "IBTrACS", "v04r01", "test", 48, 50, 50,
            Map.of("training_run_id", "run_bind_001", "dataset_sha256", SHA_A));

        String[][] cases = {
            {"2.3.0-a", "eval-null-meta", "EVALUATION_METADATA_MISSING"},
            {"2.3.0-b", "eval-no-runid", "EVALUATION_TRAINING_RUN_ID_MISSING"},
            {"2.3.0-c", "eval-bad-runid", "EVALUATION_TRAINING_RUN_ID_MISMATCH"},
            {"2.3.0-d", "eval-no-sha", "EVALUATION_DATASET_CHECKSUM_MISSING"},
            {"2.3.0-e", "eval-bad-sha-fmt", "EVALUATION_DATASET_CHECKSUM_MALFORMED"},
            {"2.3.0-f", "eval-wrong-sha", "EVALUATION_DATASET_CHECKSUM_MISMATCH"},
            {"2.3.0-g", "eval-wrong-dsver", "EVALUATION_DATASET_VERSION_MISMATCH"},
            {"2.3.0-h", "eval-wrong-dsname", "EVALUATION_DATASET_NAME_MISMATCH"},
            {"2.3.0-i", "eval-wrong-mname", "EVALUATION_MODEL_NAME_MISMATCH"},
            {"2.3.0-j", "eval-wrong-mver", "EVALUATION_MODEL_VERSION_MISMATCH"},
            {"2.3.0-k", "eval-val-split", "EVALUATION_SPLIT_NOT_TEST"},
            {"2.3.0-l", "eval-zero-track", "EVALUATION_TRACK_SAMPLES_INVALID"},
            {"2.3.0-m", "eval-zero-int", "EVALUATION_INTENSITY_SAMPLES_INVALID"},
            {"2.3.0-n", "eval-wrong-hrz", "EVALUATION_FORECAST_HORIZON_MISMATCH"}
        };
        for (String[] tc : cases) {
            mockMvc.perform(post("/api/v1/internal/models/lifecycle/register")
                    .header("X-Internal-Token", TOKEN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {
                          "model_name": "BaselineRidgeTrackModel",
                          "model_version": "%s",
                          "training_run_id_str": "run_bind_001",
                          "evaluation_id": "%s",
                          "track_artifact_path": "track.joblib",
                          "track_artifact_sha256": "%s",
                          "intensity_artifact_path": "int.joblib",
                          "intensity_artifact_sha256": "%s"
                        }
                        """.formatted(tc[0], tc[1], SHA_A, SHA_B)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.promotion_eligible").value(false))
                .andExpect(jsonPath("$.eligibility_reasons", Matchers.hasItem(Matchers.startsWith(tc[2]))));
        }

        // Missing training-run dataset_version must also fail closed
        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "run_id": "run_no_dsver",
                      "model_family": "BaselineRidge",
                      "model_version": "2.3.1",
                      "status": "COMPLETED",
                      "dataset_name": "IBTrACS",
                      "dataset_sha256": "%s",
                      "split_manifest": {"strategy": "storm_aware"},
                      "artifact_manifest": {
                        "track_artifact_sha256": "%s",
                        "intensity_artifact_sha256": "%s"
                      }
                    }
                    """.formatted(SHA_A, SHA_A, SHA_B)))
            .andExpect(status().isCreated());
        saveEval("eval-no-dsver-run", "BaselineRidgeTrackModel", "2.3.1", "IBTrACS", "v04r01", "test", 24, 50, 50,
            Map.of("training_run_id", "run_no_dsver", "dataset_sha256", SHA_A));
        mockMvc.perform(post("/api/v1/internal/models/lifecycle/register")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "model_name": "BaselineRidgeTrackModel",
                      "model_version": "2.3.1",
                      "training_run_id_str": "run_no_dsver",
                      "evaluation_id": "eval-no-dsver-run",
                      "track_artifact_path": "track.joblib",
                      "track_artifact_sha256": "%s",
                      "intensity_artifact_path": "int.joblib",
                      "intensity_artifact_sha256": "%s"
                    }
                    """.formatted(SHA_A, SHA_B)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.promotion_eligible").value(false))
            .andExpect(jsonPath("$.eligibility_reasons", Matchers.hasItem(Matchers.startsWith("TRAINING_DATASET_VERSION_MISSING"))));
    }

    @Test
    void trainingRunLifecycleEnforcesTransitionsManifestsAndInterruptedRecovery() throws Exception {
        // COMPLETED without artifact_manifest / split_manifest must fail
        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "run_id": "run_no_manifest",
                      "model_family": "BaselineRidge",
                      "model_version": "2.4.0",
                      "status": "COMPLETED",
                      "dataset_name": "IBTrACS",
                      "dataset_sha256": "%s"
                    }
                    """.formatted(SHA_A)))
            .andExpect(status().isBadRequest());

        // QUEUED -> COMPLETED skip must fail (409)
        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "run_id": "run_queued_001",
                      "model_family": "BaselineRidge",
                      "model_version": "2.4.0",
                      "status": "QUEUED",
                      "dataset_name": "IBTrACS",
                      "dataset_sha256": "%s"
                    }
                    """.formatted(SHA_A)))
            .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/internal/models/training/runs/run_queued_001/transition")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\"}"))
            .andExpect(status().isConflict());

        // Stale RUNNING run recovery marks it INTERRUPTED
        ModelTrainingRun stale = new ModelTrainingRun();
        stale.setRunId("run_stale_001");
        stale.setModelFamily("BaselineRidge");
        stale.setModelVersion("2.4.1");
        stale.setStatus("RUNNING");
        stale.setDatasetName("IBTrACS");
        stale.setDatasetSha256(SHA_A);
        stale.setStartedAtUtc(Instant.now().minusSeconds(7200));
        trainingRunRepository.save(stale);

        mockMvc.perform(post("/api/v1/internal/models/training/runs/recover-interrupted")
                .header("X-Internal-Token", TOKEN)
                .param("staleSeconds", "3600"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.interrupted_count").value(1));

        assertThat(trainingRunRepository.findByRunId("run_stale_001").orElseThrow().getStatus())
            .isEqualTo("INTERRUPTED");
    }

    @Test
    void runningToFailedTransitionRetainsPartialManifestsAndErrorSummary() throws Exception {
        mockMvc.perform(post("/api/v1/internal/models/training/runs")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "run_id": "run_partial_fail",
                      "model_family": "BaselineRidge",
                      "model_version": "2.5.0",
                      "status": "RUNNING",
                      "dataset_name": "IBTrACS",
                      "dataset_version": "v04r01",
                      "dataset_sha256": "%s"
                    }
                    """.formatted(SHA_A)))
            .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/internal/models/training/runs/run_partial_fail/transition")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "status": "FAILED",
                      "artifact_manifest": {"track_artifact_sha256": "%s"},
                      "training_manifest": {"stage": "intensity_fit", "completed_steps": 1},
                      "error_summary": "Intensity training diverged"
                    }
                    """.formatted(SHA_A)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("FAILED"))
            .andExpect(jsonPath("$.error_summary").value("Intensity training diverged"));

        ModelTrainingRun failed = trainingRunRepository.findByRunId("run_partial_fail").orElseThrow();
        assertThat(failed.getArtifactManifest()).containsEntry("track_artifact_sha256", SHA_A);
        assertThat(failed.getTrainingManifest()).containsEntry("stage", "intensity_fit");
        assertThat(failed.getCompletedAtUtc()).isNotNull();
    }

    private void saveEval(
        String evalId,
        String modelName,
        String modelVersion,
        String datasetName,
        String datasetVersion,
        String split,
        int horizon,
        int trackCount,
        int intCount,
        Map<String, Object> additionalMetadata
    ) {
        ModelEvaluation eval = new ModelEvaluation();
        eval.setEvaluationId(evalId);
        eval.setEvaluatedAtUtc(Instant.now());
        eval.setModelName(modelName);
        eval.setModelVersion(modelVersion);
        eval.setDatasetName(datasetName);
        eval.setDatasetVersion(datasetVersion);
        eval.setDatasetSplit(split);
        eval.setEvaluationMethod("storm_aware_chronological_holdout");
        eval.setForecastHorizonHours(horizon);
        eval.setTrackSampleCount(trackCount);
        eval.setIntensitySampleCount(intCount);
        eval.setAdditionalMetadata(additionalMetadata);
        evaluationRepository.save(eval);
    }
}
