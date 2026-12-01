package com.vorticast.repository;

import com.vorticast.entity.ModelTrainingRun;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ModelTrainingRunRepository extends JpaRepository<ModelTrainingRun, Integer> {
    Optional<ModelTrainingRun> findByRunId(String runId);
    boolean existsByRunId(String runId);
    Page<ModelTrainingRun> findAllByOrderByStartedAtUtcDesc(Pageable pageable);
    List<ModelTrainingRun> findByStatusAndStartedAtUtcBefore(String status, Instant cutoff);
}
