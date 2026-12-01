package com.vorticast.repository;

import com.vorticast.entity.DataIngestionRun;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DataIngestionRunRepository extends JpaRepository<DataIngestionRun, Integer> {
    Page<DataIngestionRun> findAllByOrderByStartedAtUtcDesc(Pageable pageable);
}
