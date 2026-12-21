package com.vorticast.repository;

import com.vorticast.entity.SatelliteAnalysisRecord;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SatelliteAnalysisRecordRepository extends JpaRepository<SatelliteAnalysisRecord, Integer> {
    List<SatelliteAnalysisRecord> findByStormIdOrderByCreatedAtUtcDesc(Integer stormId);
    List<SatelliteAnalysisRecord> findBySatelliteImageIdOrderByCreatedAtUtcDesc(Integer satelliteImageId);
    Optional<SatelliteAnalysisRecord> findFirstBySatelliteImageIdOrderByCreatedAtUtcDesc(Integer satelliteImageId);
    boolean existsBySatelliteImageIdAndStatusIn(Integer satelliteImageId, List<String> statuses);
}
