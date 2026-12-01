package com.vorticast.repository;

import com.vorticast.entity.StormEnvironmentalFeatureRun;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

@Repository
public interface StormEnvironmentalFeatureRunRepository
    extends JpaRepository<StormEnvironmentalFeatureRun, Integer>, JpaSpecificationExecutor<StormEnvironmentalFeatureRun> {
    Page<StormEnvironmentalFeatureRun> findByStormIdOrderByStartedAtUtcDesc(Integer stormId, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"storm"})
    @NonNull
    Page<StormEnvironmentalFeatureRun> findAll(@Nullable Specification<StormEnvironmentalFeatureRun> spec, @NonNull Pageable pageable);
}
