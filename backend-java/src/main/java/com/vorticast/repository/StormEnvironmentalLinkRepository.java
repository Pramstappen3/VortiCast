package com.vorticast.repository;

import com.vorticast.entity.StormEnvironmentalLink;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface StormEnvironmentalLinkRepository
    extends JpaRepository<StormEnvironmentalLink, Integer>, JpaSpecificationExecutor<StormEnvironmentalLink> {

    List<StormEnvironmentalLink> findByStormIdAndDatasetIdIn(Integer stormId, Collection<Integer> datasetIds);

    @EntityGraph(attributePaths = {"stormObservation", "dataset"})
    List<StormEnvironmentalLink> findByStormIdAndIsSyntheticFalse(Integer stormId);

    @EntityGraph(attributePaths = {"stormObservation", "dataset"})
    List<StormEnvironmentalLink> findByStormId(Integer stormId);
}
