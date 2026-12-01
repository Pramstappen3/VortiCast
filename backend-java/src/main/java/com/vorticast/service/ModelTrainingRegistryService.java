package com.vorticast.service;

import com.vorticast.client.MlServiceClient;
import com.vorticast.dto.ml.MlHealthResponse;
import com.vorticast.dto.request.ModelLifecycleRegisterRequest;
import com.vorticast.dto.request.ModelLifecycleTransitionRequest;
import com.vorticast.dto.response.ModelLifecycleDto;
import com.vorticast.dto.response.ModelTrainingRunDto;
import com.vorticast.entity.ModelEvaluation;
import com.vorticast.entity.ModelLifecycleRecord;
import com.vorticast.entity.ModelTrainingRun;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.ModelEvaluationRepository;
import com.vorticast.repository.ModelLifecycleRecordRepository;
import com.vorticast.repository.ModelTrainingRunRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ModelTrainingRegistryService {

    private static final Set<String> VALID_RUN_STATUSES = Set.of(
        "QUEUED", "RUNNING", "COMPLETED", "FAILED", "INTERRUPTED", "CANCELLED"
    );
    private static final Map<String, Set<String>> ALLOWED_RUN_TRANSITIONS = Map.of(
        "QUEUED", Set.of("RUNNING", "FAILED", "CANCELLED"),
        "RUNNING", Set.of("COMPLETED", "FAILED", "INTERRUPTED", "CANCELLED"),
        "COMPLETED", Set.of(),
        "FAILED", Set.of(),
        "INTERRUPTED", Set.of(),
        "CANCELLED", Set.of()
    );
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[a-fA-F0-9]{64}$");

    private static final Map<String, Set<String>> ALLOWED_TRANSITIONS = Map.of(
        "TRAINED", Set.of("EVALUATED", "REJECTED"),
        "EVALUATED", Set.of("REVIEW_REQUIRED", "REJECTED"),
        "REVIEW_REQUIRED", Set.of("APPROVED", "REJECTED"),
        "APPROVED", Set.of("DEPLOYED", "REJECTED"),
        "REJECTED", Set.of(),
        "DEPLOYED", Set.of()
    );

    private final ModelTrainingRunRepository runRepository;
    private final ModelLifecycleRecordRepository lifecycleRepository;
    private final ModelEvaluationRepository evaluationRepository;
    private final MlServiceClient mlServiceClient;

    public ModelTrainingRegistryService(
        ModelTrainingRunRepository runRepository,
        ModelLifecycleRecordRepository lifecycleRepository,
        ModelEvaluationRepository evaluationRepository,
        MlServiceClient mlServiceClient
    ) {
        this.runRepository = runRepository;
        this.lifecycleRepository = lifecycleRepository;
        this.evaluationRepository = evaluationRepository;
        this.mlServiceClient = mlServiceClient;
    }

    @Transactional
    public ModelTrainingRunDto registerTrainingRun(ModelTrainingRunDto dto) {
        String runId = dto.runId().trim();
        if (runRepository.existsByRunId(runId)) {
            throw new DuplicateRunException("Training run '" + runId + "' already exists.");
        }
        String status = dto.status().trim().toUpperCase(Locale.ROOT);
        if (!VALID_RUN_STATUSES.contains(status)) {
            throw new IllegalArgumentException("Invalid training run status: " + dto.status());
        }
        if (!SHA256_PATTERN.matcher(dto.datasetSha256().trim()).matches()) {
            throw new IllegalArgumentException("dataset_sha256 must be a valid 64-character hex SHA-256 digest.");
        }

        Map<String, Object> splitManifest = dto.splitManifest() != null ? dto.splitManifest() : Map.of();
        Map<String, Object> artifactManifest = dto.artifactManifest() != null ? dto.artifactManifest() : Map.of();
        Map<String, Object> trainingManifest = dto.trainingManifest() != null ? dto.trainingManifest() : Map.of();

        if ("COMPLETED".equals(status)) {
            validateCompletedRunManifests(splitManifest, artifactManifest);
        }

        ModelTrainingRun run = new ModelTrainingRun();
        run.setRunId(runId);
        run.setModelFamily(dto.modelFamily().trim());
        run.setModelVersion(dto.modelVersion().trim());
        run.setStatus(status);
        run.setDatasetName(dto.datasetName().trim());
        run.setDatasetVersion(dto.datasetVersion());
        run.setDatasetSha256(dto.datasetSha256().trim().toLowerCase(Locale.ROOT));
        run.setDatasetRowCount(dto.datasetRowCount() != null ? dto.datasetRowCount() : 0);
        run.setStormCount(dto.stormCount() != null ? dto.stormCount() : 0);
        run.setTrainStormCount(dto.trainStormCount() != null ? dto.trainStormCount() : 0);
        run.setValStormCount(dto.valStormCount() != null ? dto.valStormCount() : 0);
        run.setTestStormCount(dto.testStormCount() != null ? dto.testStormCount() : 0);
        run.setForecastHorizonHours(dto.forecastHorizonHours() != null ? dto.forecastHorizonHours() : 24);
        run.setRandomSeed(dto.randomSeed() != null ? dto.randomSeed() : 42);
        run.setPythonVersion(dto.pythonVersion());
        run.setGitCommit(dto.gitCommit());
        run.setDurationSeconds(dto.durationSeconds());
        run.setHyperparameters(dto.hyperparameters() != null ? dto.hyperparameters() : Map.of());
        run.setValidationMetrics(dto.validationMetrics() != null ? dto.validationMetrics() : Map.of());
        run.setTestMetrics(dto.testMetrics() != null ? dto.testMetrics() : Map.of());
        run.setSplitManifest(splitManifest);
        run.setArtifactManifest(artifactManifest);
        run.setTrainingManifest(trainingManifest);
        run.setErrorSummary(dto.errorSummary());
        run.setStartedAtUtc(dto.startedAtUtc() != null ? dto.startedAtUtc() : Instant.now());
        if ("COMPLETED".equals(status) || "FAILED".equals(status) || "INTERRUPTED".equals(status) || "CANCELLED".equals(status)) {
            run.setCompletedAtUtc(dto.completedAtUtc() != null ? dto.completedAtUtc() : Instant.now());
        } else {
            run.setCompletedAtUtc(dto.completedAtUtc());
        }

        return ModelTrainingRunDto.from(runRepository.save(run));
    }

    @Transactional
    public ModelTrainingRunDto transitionTrainingRun(
        String runId,
        String targetStatusRaw,
        Map<String, Object> splitManifest,
        Map<String, Object> artifactManifest,
        Map<String, Object> trainingManifest,
        Map<String, Object> validationMetrics,
        Map<String, Object> testMetrics,
        Double durationSeconds,
        String errorSummary
    ) {
        ModelTrainingRun run = runRepository.findByRunId(runId.trim())
            .orElseThrow(() -> new ResourceNotFoundException("ModelTrainingRun", runId));

        String currentStatus = run.getStatus().trim().toUpperCase(Locale.ROOT);
        String targetStatus = targetStatusRaw != null ? targetStatusRaw.trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_RUN_STATUSES.contains(targetStatus)) {
            throw new IllegalArgumentException("Invalid training run status: " + targetStatusRaw);
        }
        Set<String> allowed = ALLOWED_RUN_TRANSITIONS.getOrDefault(currentStatus, Set.of());
        if (!allowed.contains(targetStatus)) {
            throw new IllegalStateException(
                "Invalid training run transition from '" + currentStatus + "' to '" + targetStatus + "'."
            );
        }

        if (splitManifest != null) run.setSplitManifest(splitManifest);
        if (artifactManifest != null) run.setArtifactManifest(artifactManifest);
        if (trainingManifest != null) run.setTrainingManifest(trainingManifest);
        if (validationMetrics != null) run.setValidationMetrics(validationMetrics);
        if (testMetrics != null) run.setTestMetrics(testMetrics);
        if (durationSeconds != null) run.setDurationSeconds(durationSeconds);
        if (errorSummary != null) run.setErrorSummary(errorSummary);

        if ("COMPLETED".equals(targetStatus)) {
            validateCompletedRunManifests(run.getSplitManifest(), run.getArtifactManifest());
            run.setCompletedAtUtc(Instant.now());
        } else if ("FAILED".equals(targetStatus) || "INTERRUPTED".equals(targetStatus) || "CANCELLED".equals(targetStatus)) {
            run.setCompletedAtUtc(Instant.now());
        }

        run.setStatus(targetStatus);
        return ModelTrainingRunDto.from(runRepository.save(run));
    }

    @Transactional
    public int markInterruptedRuns(Instant startedBeforeUtc, String reason) {
        List<ModelTrainingRun> stale = runRepository.findByStatusAndStartedAtUtcBefore("RUNNING", startedBeforeUtc);
        String summary = (reason != null && !reason.isBlank())
            ? reason.trim()
            : "Training run interrupted before completion.";
        Instant now = Instant.now();
        for (ModelTrainingRun run : stale) {
            run.setStatus("INTERRUPTED");
            run.setCompletedAtUtc(now);
            if (run.getErrorSummary() == null || run.getErrorSummary().isBlank()) {
                run.setErrorSummary(summary);
            }
            runRepository.save(run);
        }
        return stale.size();
    }

    @Transactional(readOnly = true)
    public Page<ModelTrainingRunDto> listTrainingRuns(int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)));
        return runRepository.findAllByOrderByStartedAtUtcDesc(pageable).map(r -> ModelTrainingRunDto.from(r));
    }

    @Transactional(readOnly = true)
    public ModelTrainingRunDto getTrainingRun(String runId) {
        ModelTrainingRun run = runRepository.findByRunId(runId)
            .orElseThrow(() -> new ResourceNotFoundException("ModelTrainingRun", runId));
        return ModelTrainingRunDto.from(run);
    }

    @Transactional
    public ModelLifecycleDto registerModelLifecycle(ModelLifecycleRegisterRequest dto) {
        String modelName = dto.modelName().trim();
        String modelVersion = dto.modelVersion().trim();
        if (lifecycleRepository.findByModelNameAndModelVersion(modelName, modelVersion).isPresent()) {
            throw new DuplicateRunException("Lifecycle record already exists for " + modelName + " v" + modelVersion);
        }

        if (dto.trainingRunIdStr() == null || dto.trainingRunIdStr().isBlank()) {
            throw new IllegalArgumentException("training_run_id_str is required to register a model lifecycle record.");
        }
        ModelTrainingRun run = runRepository.findByRunId(dto.trainingRunIdStr().trim())
            .orElseThrow(() -> new ResourceNotFoundException("ModelTrainingRun", dto.trainingRunIdStr()));

        if (!"COMPLETED".equalsIgnoreCase(run.getStatus())) {
            throw new IllegalArgumentException(
                "Linked training run '" + run.getRunId() + "' must be COMPLETED before registering model lifecycle."
            );
        }

        String suppliedTrackSha = dto.trackArtifactSha256().trim().toLowerCase(Locale.ROOT);
        String suppliedIntensitySha = dto.intensityArtifactSha256().trim().toLowerCase(Locale.ROOT);
        if (!SHA256_PATTERN.matcher(suppliedTrackSha).matches()
            || !SHA256_PATTERN.matcher(suppliedIntensitySha).matches()) {
            throw new IllegalArgumentException("Artifact SHA-256 digests must be valid 64-character hex strings.");
        }

        String expectedTrackSha = extractManifestSha256(run.getArtifactManifest(), "track_artifact_sha256");
        String expectedIntensitySha = extractManifestSha256(run.getArtifactManifest(), "intensity_artifact_sha256");
        if (!suppliedTrackSha.equals(expectedTrackSha) || !suppliedIntensitySha.equals(expectedIntensitySha)) {
            throw new IllegalArgumentException(
                "Artifact SHA-256 checksum mismatch against linked training run artifact_manifest."
            );
        }

        ModelLifecycleRecord rec = new ModelLifecycleRecord();
        rec.setModelName(modelName);
        rec.setModelVersion(modelVersion);
        rec.setTrainingRun(run);
        rec.setEvaluationId(dto.evaluationId());
        // Always start newly registered models at TRAINED (never auto-APPROVED or DEPLOYED)
        rec.setLifecycleState("TRAINED");
        rec.setTrackArtifactPath(dto.trackArtifactPath().trim());
        rec.setTrackArtifactSha256(suppliedTrackSha);
        rec.setIntensityArtifactPath(dto.intensityArtifactPath().trim());
        rec.setIntensityArtifactSha256(suppliedIntensitySha);
        // Never trust caller-supplied checksum_verified; only mark verified after manifest match.
        rec.setChecksumVerified(true);
        rec.setReviewerNotes(dto.reviewerNotes());

        evaluatePromotionEligibility(rec);
        return ModelLifecycleDto.from(lifecycleRepository.save(rec));
    }

    @Transactional
    public ModelLifecycleDto transitionLifecycle(
        String modelName,
        String modelVersion,
        ModelLifecycleTransitionRequest req
    ) {
        ModelLifecycleRecord rec = lifecycleRepository.findByModelNameAndModelVersion(modelName, modelVersion)
            .orElseThrow(() -> new ResourceNotFoundException("ModelLifecycleRecord", modelName + ":" + modelVersion));

        String currentState = rec.getLifecycleState().trim().toUpperCase(Locale.ROOT);
        String targetState = req.targetState().trim().toUpperCase(Locale.ROOT);

        Set<String> allowed = ALLOWED_TRANSITIONS.getOrDefault(currentState, Set.of());
        if (!allowed.contains(targetState)) {
            throw new IllegalStateException(
                "Invalid lifecycle transition from '" + currentState + "' to '" + targetState + "'."
            );
        }

        if (req.evaluationId() != null && !req.evaluationId().isBlank()) {
            rec.setEvaluationId(req.evaluationId().trim());
        }
        if (req.reviewerNotes() != null) {
            rec.setReviewerNotes(req.reviewerNotes());
        }

        evaluatePromotionEligibility(rec);

        if ("EVALUATED".equals(targetState)) {
            if (rec.getEvaluationId() == null || rec.getEvaluationId().isBlank()
                || evaluationRepository.findByEvaluationId(rec.getEvaluationId()).isEmpty()) {
                throw new IllegalArgumentException(
                    "Transition to EVALUATED requires a persisted evaluation_id in model_evaluations."
                );
            }
        }

        if ("APPROVED".equals(targetState) || "DEPLOYED".equals(targetState)) {
            if (!Boolean.TRUE.equals(rec.getPromotionEligible())) {
                throw new IllegalArgumentException(
                    "Model is not eligible for promotion: " + String.join("; ", rec.getEligibilityReasons())
                );
            }
            if ("APPROVED".equals(targetState)) {
                if (req.approvedBy() == null || req.approvedBy().isBlank()) {
                    throw new IllegalArgumentException("approved_by is required to approve a model.");
                }
                rec.setApprovedBy(req.approvedBy().trim());
                rec.setApprovedAtUtc(Instant.now());
            }
            if ("DEPLOYED".equals(targetState)) {
                verifyDeploymentEvidence(rec, req);
            }
        }

        rec.setLifecycleState(targetState);
        return ModelLifecycleDto.from(lifecycleRepository.save(rec));
    }

    private void verifyDeploymentEvidence(ModelLifecycleRecord rec, ModelLifecycleTransitionRequest req) {
        if (req.deploymentReference() == null || req.deploymentReference().isBlank()) {
            throw new IllegalStateException(
                "Transition to DEPLOYED requires explicit deployment_reference evidence."
            );
        }
        Optional<MlHealthResponse> healthOpt = mlServiceClient != null ? mlServiceClient.checkHealth() : Optional.empty();
        if (healthOpt.isEmpty()) {
            throw new IllegalStateException(
                "Cannot transition to DEPLOYED: ml-service runtime health could not be verified."
            );
        }
        MlHealthResponse health = healthOpt.get();
        String targetVer = rec.getModelVersion().trim();
        boolean runtimeMatches = health.trackModelAvailable()
            && health.intensityModelAvailable()
            && targetVer.equals(health.configuredModelVersion())
            && targetVer.equals(health.trackModelVersion())
            && targetVer.equals(health.intensityModelVersion());
        if (!runtimeMatches) {
            throw new IllegalStateException(
                "Cannot transition to DEPLOYED: ml-service runtime reports configured_model_version='"
                    + health.configuredModelVersion() + "', track='" + health.trackModelVersion()
                    + "', intensity='" + health.intensityModelVersion()
                    + "' instead of '" + targetVer + "'."
            );
        }
    }

    @Transactional(readOnly = true)
    public Page<ModelLifecycleDto> listLifecycleRecords(int page, int size) {
        PageRequest pageable = PageRequest.of(
            Math.max(0, page),
            Math.min(100, Math.max(1, size)),
            Sort.by(Sort.Order.desc("createdAtUtc"))
        );
        return lifecycleRepository.findAll(pageable).map(r -> ModelLifecycleDto.from(r));
    }

    @Transactional(readOnly = true)
    public ModelLifecycleDto getLifecycleRecord(String modelName, String modelVersion) {
        ModelLifecycleRecord rec = lifecycleRepository.findByModelNameAndModelVersion(modelName, modelVersion)
            .orElseThrow(() -> new ResourceNotFoundException("ModelLifecycleRecord", modelName + ":" + modelVersion));
        return ModelLifecycleDto.from(rec);
    }

    private void evaluatePromotionEligibility(ModelLifecycleRecord rec) {
        List<String> reasons = new ArrayList<>();

        if (!Boolean.TRUE.equals(rec.getChecksumVerified())) {
            reasons.add("ARTIFACT_CHECKSUM_UNVERIFIED: Artifact SHA-256 checksums are not verified.");
        }
        ModelTrainingRun run = rec.getTrainingRun();
        if (run == null || !"COMPLETED".equalsIgnoreCase(run.getStatus())) {
            reasons.add("TRAINING_RUN_NOT_COMPLETED: Linked training run is missing or not COMPLETED.");
        } else {
            if (run.getDatasetSha256() == null || !SHA256_PATTERN.matcher(run.getDatasetSha256().trim()).matches()) {
                reasons.add("TRAINING_DATASET_CHECKSUM_MISSING: Linked training run lacks a valid dataset_sha256.");
            }
            if (run.getDatasetVersion() == null || run.getDatasetVersion().isBlank()) {
                reasons.add("TRAINING_DATASET_VERSION_MISSING: Linked training run lacks a non-blank dataset_version.");
            }
        }

        if (rec.getEvaluationId() == null || rec.getEvaluationId().isBlank()) {
            reasons.add("EVALUATION_NOT_LINKED: Held-out evaluation_id is not linked.");
        } else {
            ModelEvaluation eval = evaluationRepository.findByEvaluationId(rec.getEvaluationId()).orElse(null);
            if (eval == null) {
                reasons.add("EVALUATION_NOT_FOUND: Referenced evaluation_id '" + rec.getEvaluationId() + "' not found in model_evaluations.");
            } else {
                if (eval.getModelName() == null || !eval.getModelName().trim().equals(rec.getModelName())) {
                    reasons.add("EVALUATION_MODEL_NAME_MISMATCH: Evaluation model_name '" + eval.getModelName() + "' does not match '" + rec.getModelName() + "'.");
                }
                if (eval.getModelVersion() == null || !eval.getModelVersion().trim().equals(rec.getModelVersion())) {
                    reasons.add("EVALUATION_MODEL_VERSION_MISMATCH: Evaluation model_version '" + eval.getModelVersion() + "' does not match '" + rec.getModelVersion() + "'.");
                }
                if (eval.getDatasetSplit() == null || !"test".equalsIgnoreCase(eval.getDatasetSplit().trim())) {
                    reasons.add("EVALUATION_SPLIT_NOT_TEST: Evaluation dataset_split must be 'test', got '" + eval.getDatasetSplit() + "'.");
                }
                if (eval.getTrackSampleCount() == null || eval.getTrackSampleCount() <= 0) {
                    reasons.add("EVALUATION_TRACK_SAMPLES_INVALID: Evaluation lacks positive track_sample_count.");
                }
                if (eval.getIntensitySampleCount() == null || eval.getIntensitySampleCount() <= 0) {
                    reasons.add("EVALUATION_INTENSITY_SAMPLES_INVALID: Evaluation lacks positive intensity_sample_count.");
                }

                Map<String, Object> evalMeta = eval.getAdditionalMetadata();
                if (evalMeta == null || evalMeta.isEmpty()) {
                    reasons.add("EVALUATION_METADATA_MISSING: Evaluation additional_metadata is required to bind training_run_id and dataset_sha256.");
                } else {
                    Object rawRunId = evalMeta.get("training_run_id");
                    String evalRunId = rawRunId != null ? String.valueOf(rawRunId).trim() : "";
                    if (evalRunId.isBlank()) {
                        reasons.add("EVALUATION_TRAINING_RUN_ID_MISSING: Evaluation additional_metadata must include non-blank training_run_id.");
                    } else if (run != null && !evalRunId.equals(run.getRunId())) {
                        reasons.add("EVALUATION_TRAINING_RUN_ID_MISMATCH: Evaluation training_run_id '" + evalRunId + "' does not match '" + run.getRunId() + "'.");
                    }

                    Object rawDatasetSha = evalMeta.get("dataset_sha256");
                    String evalSha = rawDatasetSha != null ? String.valueOf(rawDatasetSha).trim().toLowerCase(Locale.ROOT) : "";
                    if (evalSha.isBlank()) {
                        reasons.add("EVALUATION_DATASET_CHECKSUM_MISSING: Evaluation additional_metadata must include dataset_sha256.");
                    } else if (!SHA256_PATTERN.matcher(evalSha).matches()) {
                        reasons.add("EVALUATION_DATASET_CHECKSUM_MALFORMED: Evaluation dataset_sha256 must be a valid 64-character hex digest.");
                    } else if (run != null && run.getDatasetSha256() != null
                        && !evalSha.equals(run.getDatasetSha256().trim().toLowerCase(Locale.ROOT))) {
                        reasons.add("EVALUATION_DATASET_CHECKSUM_MISMATCH: Evaluation dataset_sha256 does not match linked training run.");
                    }
                }

                if (run != null) {
                    if (eval.getDatasetName() == null || !eval.getDatasetName().trim().equals(run.getDatasetName())) {
                        reasons.add("EVALUATION_DATASET_NAME_MISMATCH: Evaluation dataset_name does not match linked training run.");
                    }
                    if (eval.getDatasetVersion() == null || eval.getDatasetVersion().isBlank()) {
                        reasons.add("EVALUATION_DATASET_VERSION_MISSING: Evaluation dataset_version is missing.");
                    } else if (run.getDatasetVersion() != null && !run.getDatasetVersion().isBlank()
                        && !eval.getDatasetVersion().trim().equals(run.getDatasetVersion().trim())) {
                        reasons.add("EVALUATION_DATASET_VERSION_MISMATCH: Evaluation dataset_version does not match linked training run.");
                    }
                    if (eval.getForecastHorizonHours() == null
                        || !eval.getForecastHorizonHours().equals(run.getForecastHorizonHours())) {
                        reasons.add("EVALUATION_FORECAST_HORIZON_MISMATCH: Evaluation forecast_horizon_hours does not match linked training run.");
                    }
                }
            }
        }

        rec.setPromotionEligible(reasons.isEmpty());
        rec.setEligibilityReasons(reasons);
    }

    private static void validateCompletedRunManifests(
        Map<String, Object> splitManifest,
        Map<String, Object> artifactManifest
    ) {
        if (splitManifest == null || splitManifest.isEmpty()) {
            throw new IllegalArgumentException("COMPLETED training run requires a non-empty split_manifest.");
        }
        extractManifestSha256(artifactManifest, "track_artifact_sha256");
        extractManifestSha256(artifactManifest, "intensity_artifact_sha256");
    }

    private static String extractManifestSha256(Map<String, Object> artifactManifest, String key) {
        if (artifactManifest == null || artifactManifest.isEmpty()) {
            throw new IllegalArgumentException("artifact_manifest must be non-empty and include '" + key + "'.");
        }
        Object raw = artifactManifest.get(key);
        if (raw == null) {
            throw new IllegalArgumentException("artifact_manifest is missing required '" + key + "'.");
        }
        String sha = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
        if (!SHA256_PATTERN.matcher(sha).matches()) {
            throw new IllegalArgumentException("artifact_manifest '" + key + "' must be a valid 64-character hex SHA-256.");
        }
        return sha;
    }

    public static class DuplicateRunException extends RuntimeException {
        public DuplicateRunException(String message) {
            super(Objects.requireNonNull(message));
        }
    }
}
