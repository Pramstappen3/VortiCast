package com.vorticast.repository;

import com.vorticast.entity.Prediction;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PredictionRepository extends JpaRepository<Prediction, Integer> {
    Optional<Prediction> findFirstByStormIdOrderByCreatedAtDesc(Integer stormId);
    Optional<Prediction> findFirstByStormIdAndForecastHorizonHoursOrderByCreatedAtDesc(Integer stormId, Integer forecastHorizonHours);
    List<Prediction> findByStormIdOrderByCreatedAtAsc(Integer stormId);
}

