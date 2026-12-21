package com.vorticast.controller;

import com.vorticast.config.RbacAuthFilter;
import com.vorticast.entity.Storm;
import com.vorticast.entity.UserAccount;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.StormRepository;
import com.vorticast.service.AdminAuditService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/cyclones")
public class AdminCycloneController {

    private final StormRepository stormRepository;
    private final AdminAuditService auditService;

    public AdminCycloneController(StormRepository stormRepository, AdminAuditService auditService) {
        this.stormRepository = stormRepository;
        this.auditService = auditService;
    }

    @PostMapping
    @Transactional
    public ResponseEntity<Object> createCyclone(
        @RequestBody Map<String, Object> body,
        HttpServletRequest request
    ) {
        String externalId = str(body.get("external_id"));
        String basin = str(body.get("basin"));
        if (externalId.isBlank() || basin.isBlank()) {
            return ResponseEntity.badRequest()
                .body(Map.of("error", "INVALID_REQUEST", "message", "external_id and basin are required."));
        }
        if (stormRepository.findByExternalId(externalId).isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", "DUPLICATE_STORM", "message", "Storm '" + externalId + "' already exists."));
        }

        Storm storm = new Storm();
        storm.setExternalId(externalId);
        storm.setName(strOrNull(body.get("name")));
        storm.setBasin(basin.toUpperCase());
        storm.setDataSource(strOrDefault(body.get("data_source"), "ADMIN_MANUAL"));
        if (body.get("start_time") instanceof String s && !s.isBlank()) {
            storm.setStartTime(Instant.parse(s));
        }
        if (body.get("end_time") instanceof String s && !s.isBlank()) {
            storm.setEndTime(Instant.parse(s));
        }

        Storm saved = stormRepository.save(Objects.requireNonNull(storm));
        UserAccount actor = (UserAccount) request.getAttribute(RbacAuthFilter.AUTH_USER_ATTR);
        auditService.record(actor, "CREATE_CYCLONE", "STORM", String.valueOf(saved.getId()),
            Map.of("external_id", saved.getExternalId(), "basin", saved.getBasin()));

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
            "id", saved.getId(),
            "external_id", saved.getExternalId(),
            "name", saved.getName() != null ? saved.getName() : "",
            "basin", saved.getBasin(),
            "data_source", saved.getDataSource()
        ));
    }

    @PutMapping("/{stormId}")
    @Transactional
    public ResponseEntity<Object> updateCyclone(
        @PathVariable Integer stormId,
        @RequestBody Map<String, Object> body,
        HttpServletRequest request
    ) {
        Storm storm = stormRepository.findById(Objects.requireNonNull(stormId))
            .orElseThrow(() -> new ResourceNotFoundException("Storm", stormId));

        if (body.containsKey("name")) {
            storm.setName(strOrNull(body.get("name")));
        }
        if (body.get("basin") instanceof String b && !b.isBlank()) {
            storm.setBasin(b.trim().toUpperCase());
        }
        if (body.get("data_source") instanceof String ds && !ds.isBlank()) {
            storm.setDataSource(ds.trim());
        }
        if (body.get("start_time") instanceof String s && !s.isBlank()) {
            storm.setStartTime(Instant.parse(s));
        }
        if (body.get("end_time") instanceof String s && !s.isBlank()) {
            storm.setEndTime(Instant.parse(s));
        }

        Storm saved = stormRepository.save(Objects.requireNonNull(storm));
        UserAccount actor = (UserAccount) request.getAttribute(RbacAuthFilter.AUTH_USER_ATTR);
        auditService.record(actor, "UPDATE_CYCLONE", "STORM", String.valueOf(saved.getId()),
            Map.of("external_id", saved.getExternalId(), "basin", saved.getBasin()));

        return ResponseEntity.ok(Map.of(
            "id", saved.getId(),
            "external_id", saved.getExternalId(),
            "name", saved.getName() != null ? saved.getName() : "",
            "basin", saved.getBasin(),
            "data_source", saved.getDataSource()
        ));
    }

    @DeleteMapping("/{stormId}")
    @Transactional
    public ResponseEntity<Object> deleteCyclone(
        @PathVariable Integer stormId,
        HttpServletRequest request
    ) {
        Storm storm = stormRepository.findById(Objects.requireNonNull(stormId))
            .orElseThrow(() -> new ResourceNotFoundException("Storm", stormId));
        String extId = storm.getExternalId();
        stormRepository.delete(Objects.requireNonNull(storm));

        UserAccount actor = (UserAccount) request.getAttribute(RbacAuthFilter.AUTH_USER_ATTR);
        auditService.record(actor, "DELETE_CYCLONE", "STORM", String.valueOf(stormId),
            Map.of("external_id", extId));

        return ResponseEntity.ok(Map.of("status", "deleted", "storm_id", stormId));
    }

    private static String str(Object o) {
        return o != null ? String.valueOf(o).trim() : "";
    }

    private static String strOrNull(Object o) {
        String s = str(o);
        return s.isBlank() ? null : s;
    }

    private static String strOrDefault(Object o, String def) {
        String s = str(o);
        return s.isBlank() ? def : s;
    }
}
