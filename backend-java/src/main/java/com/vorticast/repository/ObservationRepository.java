package com.vorticast.repository;

import com.vorticast.entity.Observation;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ObservationRepository extends JpaRepository<Observation, Integer> {
    List<Observation> findByStormIdOrderByTimestampUtcAsc(Integer stormId);
    Optional<Observation> findFirstByStormIdOrderByTimestampUtcDesc(Integer stormId);
    Optional<Observation> findFirstByStormIdAndTimestampUtcLessThanEqualOrderByTimestampUtcDesc(Integer stormId, Instant time);
    long countByStormId(Integer stormId);

    @Query("SELECT new com.vorticast.repository.StormPeak(o.storm.id, MAX(o.windSpeedKts), MIN(o.centralPressureMb)) "
        + "FROM Observation o WHERE o.storm.id IN :stormIds GROUP BY o.storm.id")
    List<StormPeak> findPeaks(@Param("stormIds") Collection<Integer> stormIds);

    /** Storm id and the time of its last observation, latest first. */
    @Query("SELECT o.storm.id, MAX(o.timestampUtc) FROM Observation o GROUP BY o.storm.id ORDER BY MAX(o.timestampUtc) DESC")
    List<Object[]> findLastObservationTimes();

    @EntityGraph(attributePaths = "storm")
    Optional<Observation> findFirstByWindSpeedKtsIsNotNullOrderByWindSpeedKtsDescIdAsc();

    @Query("SELECT COUNT(s.id) FROM Storm s WHERE (SELECT COUNT(o.id) FROM Observation o WHERE o.storm = s) >= :minCount")
    long countStormsWithMinObservations(@Param("minCount") long minCount);

    @Query("SELECT MIN(o.timestampUtc), MAX(o.timestampUtc), MAX(o.windSpeedKts), MIN(o.windSpeedKts), AVG(o.windSpeedKts) FROM Observation o")
    Object[] findGlobalObservationSummary();
}

