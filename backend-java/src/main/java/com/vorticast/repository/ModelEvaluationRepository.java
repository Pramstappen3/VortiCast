package com.vorticast.repository;

import com.vorticast.entity.ModelEvaluation;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ModelEvaluationRepository extends JpaRepository<ModelEvaluation, Integer> {
    Optional<ModelEvaluation> findFirstByOrderByEvaluatedAtUtcDesc();
    Optional<ModelEvaluation> findByEvaluationId(String evaluationId);
    boolean existsByEvaluationId(String evaluationId);
    Page<ModelEvaluation> findAllByOrderByEvaluatedAtUtcDesc(Pageable pageable);
    Page<ModelEvaluation> findByModelNameOrderByEvaluatedAtUtcDesc(String modelName, Pageable pageable);
}

