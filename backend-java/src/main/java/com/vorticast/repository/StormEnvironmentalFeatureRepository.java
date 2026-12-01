package com.vorticast.repository;

import com.vorticast.entity.StormEnvironmentalFeature;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface StormEnvironmentalFeatureRepository
    extends JpaRepository<StormEnvironmentalFeature, Integer>, JpaSpecificationExecutor<StormEnvironmentalFeature> {

    List<StormEnvironmentalFeature> findByStormIdAndFeatureVersionAndHistoricalAsOfModeAndIsSynthetic(
        Integer stormId,
        String featureVersion,
        Boolean historicalAsOfMode,
        Boolean isSynthetic
    );

    List<StormEnvironmentalFeature> findByStormId(Integer stormId);
}
