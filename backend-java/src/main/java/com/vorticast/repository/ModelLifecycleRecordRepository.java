package com.vorticast.repository;

import com.vorticast.entity.ModelLifecycleRecord;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Repository;

@Repository
public interface ModelLifecycleRecordRepository extends JpaRepository<ModelLifecycleRecord, Integer> {
    Optional<ModelLifecycleRecord> findByModelNameAndModelVersion(String modelName, String modelVersion);

    @Override
    @EntityGraph(attributePaths = {"trainingRun"})
    @NonNull
    Page<ModelLifecycleRecord> findAll(@NonNull Pageable pageable);
}
