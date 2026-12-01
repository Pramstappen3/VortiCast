package com.vorticast.repository;

import com.vorticast.entity.PredictionExplanation;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PredictionExplanationRepository extends JpaRepository<PredictionExplanation, Integer> {
    Optional<PredictionExplanation> findFirstByCurrentPredictionId(Integer currentPredictionId);
}

