package com.vorticast.repository;

import com.vorticast.entity.SatelliteAnalysisRecord;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface SatelliteAnalysisRecordRepository extends JpaRepository<SatelliteAnalysisRecord, Integer> {
    List<SatelliteAnalysisRecord> findByStormIdOrderByCreatedAtUtcDesc(Integer stormId);
    List<SatelliteAnalysisRecord> findBySatelliteImageIdOrderByCreatedAtUtcDesc(Integer satelliteImageId);
    Optional<SatelliteAnalysisRecord> findFirstBySatelliteImageIdOrderByCreatedAtUtcDesc(Integer satelliteImageId);

    /** Wind estimates from the storm's other images in a time span, newest analysis first. */
    @Query("""
        select r from SatelliteAnalysisRecord r join fetch r.satelliteImage i
        where r.storm.id = :stormId and i.id <> :imageId and r.estimatedWindKts is not null
          and i.capturedAtUtc between :from and :to
        order by r.id desc""")
    List<SatelliteAnalysisRecord> findEarlierEstimates(Integer stormId, Integer imageId, Instant from, Instant to);

    boolean existsBySatelliteImageIdAndStatusIn(Integer satelliteImageId, List<String> statuses);
}
