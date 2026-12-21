package com.vorticast.service;

import com.vorticast.entity.AdminAuditLog;
import com.vorticast.entity.UserAccount;
import com.vorticast.repository.AdminAuditLogRepository;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminAuditService {

    private final AdminAuditLogRepository auditRepository;

    public AdminAuditService(AdminAuditLogRepository auditRepository) {
        this.auditRepository = auditRepository;
    }

    @Transactional
    public void record(UserAccount actor, String action, String targetType, String targetId, Map<String, Object> details) {
        AdminAuditLog log = new AdminAuditLog();
        log.setActorUser(actor);
        log.setActorUsername(actor != null ? actor.getUsername() : "system");
        log.setAction(action);
        log.setTargetType(targetType);
        log.setTargetId(targetId);
        log.setDetails(details != null ? details : Map.of());
        auditRepository.save(log);
    }

    @Transactional(readOnly = true)
    public Page<AdminAuditLog> listLogs(int page, int size) {
        return auditRepository.findAllByOrderByCreatedAtUtcDesc(
            PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)))
        );
    }
}
