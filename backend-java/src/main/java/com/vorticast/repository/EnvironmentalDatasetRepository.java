package com.vorticast.repository;

import com.vorticast.entity.EnvironmentalDataset;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface EnvironmentalDatasetRepository
    extends JpaRepository<EnvironmentalDataset, Integer>, JpaSpecificationExecutor<EnvironmentalDataset> {
    Optional<EnvironmentalDataset> findByDatasetKey(String datasetKey);
}
