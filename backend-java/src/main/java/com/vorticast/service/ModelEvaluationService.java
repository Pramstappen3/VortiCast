package com.vorticast.service;

import com.vorticast.dto.response.ModelEvaluationHistoryResponse;
import com.vorticast.dto.response.ModelEvaluationReportDto;
import com.vorticast.entity.ModelEvaluation;
import com.vorticast.exception.DuplicateEvaluationException;
import com.vorticast.repository.ModelEvaluationRepository;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ModelEvaluationService {

    private final ModelEvaluationRepository repository;

    public ModelEvaluationService(ModelEvaluationRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Optional<ModelEvaluationReportDto> getLatestEvaluation() {
        return repository.findFirstByOrderByEvaluatedAtUtcDesc().map(ModelEvaluationReportDto::from);
    }

    @Transactional(readOnly = true)
    public ModelEvaluationHistoryResponse getEvaluationHistory(String modelName, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)));
        Page<ModelEvaluation> result = (modelName != null && !modelName.isBlank())
            ? repository.findByModelNameOrderByEvaluatedAtUtcDesc(modelName, pageable)
            : repository.findAllByOrderByEvaluatedAtUtcDesc(pageable);

        return new ModelEvaluationHistoryResponse(
            result.getTotalElements(),
            result.getNumber(),
            result.getSize(),
            result.getContent().stream().map(ModelEvaluationReportDto::from).toList()
        );
    }

    @Transactional
    public ModelEvaluationReportDto importEvaluation(ModelEvaluationReportDto dto) {
        if (repository.existsByEvaluationId(dto.evaluationId())) {
            throw new DuplicateEvaluationException(dto.evaluationId());
        }

        ModelEvaluation entity = new ModelEvaluation();
        entity.setEvaluationId(dto.evaluationId());
        entity.setModelName(dto.modelName());
        entity.setModelVersion(dto.modelVersion());
        entity.setEvaluatedAtUtc(dto.evaluatedAtUtc());
        entity.setDatasetName(dto.datasetName());
        entity.setDatasetVersion(dto.datasetVersion());
        entity.setDatasetSplit(dto.datasetSplit());
        entity.setEvaluationMethod(dto.evaluationMethod());
        entity.setForecastHorizonHours(dto.forecastHorizonHours() != null ? dto.forecastHorizonHours() : 24);
        entity.setTrackSampleCount(dto.trackSampleCount());
        entity.setIntensitySampleCount(dto.intensitySampleCount());
        entity.setTrackMeanErrorKm(dto.trackMetrics().meanErrorKm());
        entity.setTrackMedianErrorKm(dto.trackMetrics().medianErrorKm());
        entity.setTrackMaxErrorKm(dto.trackMetrics().maxErrorKm());
        entity.setLatitudeMaeDeg(dto.trackMetrics().latitudeMaeDeg());
        entity.setLongitudeMaeDeg(dto.trackMetrics().longitudeMaeDeg());
        entity.setWindMaeKts(dto.intensityMetrics().windMaeKts());
        entity.setWindRmseKts(dto.intensityMetrics().windRmseKts());
        entity.setLimitations(dto.limitations());
        entity.setAdditionalMetadata(dto.additionalMetadata());

        return ModelEvaluationReportDto.from(repository.save(entity));
    }
}

