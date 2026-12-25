package com.vorticast.repository;

import com.vorticast.entity.EnvironmentalObservation;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface EnvironmentalObservationRepository extends JpaRepository<EnvironmentalObservation, Integer> {
    Optional<EnvironmentalObservation> findByDatasetIdAndValidTimeUtcAndLatitudeAndLongitude(
        Integer datasetId,
        Instant validTimeUtc,
        Double latitude,
        Double longitude
    );
    List<EnvironmentalObservation> findByDatasetIdAndValidTimeUtcIn(Integer datasetId, Collection<Instant> validTimes);
    Page<EnvironmentalObservation> findByDatasetIdOrderByValidTimeUtcAsc(Integer datasetId, Pageable pageable);
    long countByDatasetId(Integer datasetId);

    record Reading(Instant time, Double value, String units) {}

    /** All values of a dataset without the rest of the entity, for statistics. */
    @Query("SELECT new com.vorticast.repository.EnvironmentalObservationRepository$Reading(e.validTimeUtc, e.value, e.units) "
        + "FROM EnvironmentalObservation e WHERE e.dataset.id = :datasetId")
    List<Reading> findReadings(@Param("datasetId") Integer datasetId);
    List<EnvironmentalObservation> findByStormIdOrderByValidTimeUtcAsc(Integer stormId);

    @Query("""
        SELECT e FROM EnvironmentalObservation e
        WHERE e.dataset.id = :datasetId
          AND e.validTimeUtc >= :startTime
          AND e.validTimeUtc <= :endTime
          AND e.latitude >= :minLat
          AND e.latitude <= :maxLat
          AND e.longitude >= :minLon
          AND e.longitude <= :maxLon
        ORDER BY e.validTimeUtc ASC
        """)
    List<EnvironmentalObservation> findWindowedCandidates(
        @Param("datasetId") Integer datasetId,
        @Param("startTime") Instant startTime,
        @Param("endTime") Instant endTime,
        @Param("minLat") double minLat,
        @Param("maxLat") double maxLat,
        @Param("minLon") double minLon,
        @Param("maxLon") double maxLon
    );

    @Query("""
        SELECT e FROM EnvironmentalObservation e
        WHERE e.dataset.id = :datasetId
          AND e.validTimeUtc >= :startTime
          AND e.validTimeUtc <= :endTime
          AND e.latitude >= :minLat
          AND e.latitude <= :maxLat
          AND (e.longitude >= :minLon OR e.longitude <= :maxLon)
        ORDER BY e.validTimeUtc ASC
        """)
    List<EnvironmentalObservation> findWindowedCandidatesCrossingAntimeridian(
        @Param("datasetId") Integer datasetId,
        @Param("startTime") Instant startTime,
        @Param("endTime") Instant endTime,
        @Param("minLat") double minLat,
        @Param("maxLat") double maxLat,
        @Param("minLon") double minLon,
        @Param("maxLon") double maxLon
    );
}
