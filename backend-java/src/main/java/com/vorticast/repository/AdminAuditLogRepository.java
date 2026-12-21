package com.vorticast.repository;

import com.vorticast.entity.AdminAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLog, Integer> {
    Page<AdminAuditLog> findAllByOrderByCreatedAtUtcDesc(Pageable pageable);
}
