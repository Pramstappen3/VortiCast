package com.vorticast.repository;

import com.vorticast.entity.SatelliteImage;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SatelliteImageRepository extends JpaRepository<SatelliteImage, Integer> {
    List<SatelliteImage> findByStormIdOrderByUploadedAtUtcDesc(Integer stormId);
}
