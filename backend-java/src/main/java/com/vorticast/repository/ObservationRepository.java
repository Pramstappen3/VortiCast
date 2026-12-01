package com.vorticast.repository;

import com.vorticast.entity.Observation;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ObservationRepository extends JpaRepository<Observation, Integer> {
    List<Observation> findByStormIdOrderByTimestampUtcAsc(Integer stormId);
    long countByStormId(Integer stormId);

    @Query("SELECT COUNT(s.id) FROM Storm s WHERE (SELECT COUNT(o.id) FROM Observation o WHERE o.storm = s) >= :minCount")
    long countStormsWithMinObservations(@Param("minCount") long minCount);

    @Query("SELECT MIN(o.timestampUtc), MAX(o.timestampUtc), MAX(o.windSpeedKts), MIN(o.windSpeedKts), AVG(o.windSpeedKts) FROM Observation o")
    Object[] findGlobalObservationSummary();
}

