package com.vorticast.repository;

import com.vorticast.entity.EnvironmentalIngestionRun;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface EnvironmentalIngestionRunRepository extends JpaRepository<EnvironmentalIngestionRun, Integer> {
    Page<EnvironmentalIngestionRun> findAllByOrderByStartedAtUtcDesc(Pageable pageable);
}
