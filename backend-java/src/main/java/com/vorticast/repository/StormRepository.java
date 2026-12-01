package com.vorticast.repository;

import com.vorticast.entity.Storm;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface StormRepository extends JpaRepository<Storm, Integer>, JpaSpecificationExecutor<Storm> {
    Optional<Storm> findByExternalId(String externalId);
    List<Storm> findByExternalIdIn(Collection<String> externalIds);
    Page<Storm> findByBasin(String basin, Pageable pageable);
    long countByBasin(String basin);
}
