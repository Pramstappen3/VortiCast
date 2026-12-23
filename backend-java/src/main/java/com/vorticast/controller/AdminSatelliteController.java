package com.vorticast.controller;

import com.vorticast.config.RbacAuthFilter;
import com.vorticast.entity.AdminAuditLog;
import com.vorticast.entity.SatelliteAnalysisRecord;
import com.vorticast.entity.SatelliteImage;
import com.vorticast.entity.Storm;
import com.vorticast.entity.UserAccount;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.SatelliteAnalysisRecordRepository;
import com.vorticast.repository.SatelliteImageRepository;
import com.vorticast.repository.StormRepository;
import com.vorticast.service.AdminAuditService;
import com.vorticast.service.SatelliteImageService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminSatelliteController {

    private static final Set<String> ALLOWED_TYPES = Set.of("image/png", "image/jpeg", "image/jpg");
    private static final long MAX_BYTES = 25L * 1024 * 1024;

    private final StormRepository stormRepository;
    private final SatelliteImageRepository imageRepository;
    private final SatelliteAnalysisRecordRepository analysisRepository;
    private final AdminAuditService auditService;
    private final SatelliteImageService imageService;

    public AdminSatelliteController(
        StormRepository stormRepository,
        SatelliteImageRepository imageRepository,
        SatelliteAnalysisRecordRepository analysisRepository,
        AdminAuditService auditService,
        SatelliteImageService imageService
    ) {
        this.stormRepository = stormRepository;
        this.imageRepository = imageRepository;
        this.analysisRepository = analysisRepository;
        this.auditService = auditService;
        this.imageService = imageService;
    }

    @PostMapping(value = "/storms/{stormId}/satellite-images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public ResponseEntity<Object> uploadSatelliteImage(
        @PathVariable Integer stormId,
        @RequestParam("file") MultipartFile file,
        HttpServletRequest request
    ) throws IOException {
        Storm storm = stormRepository.findById(Objects.requireNonNull(stormId))
            .orElseThrow(() -> new ResourceNotFoundException("Storm", stormId));

        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "INVALID_FILE", "message", "File must not be empty."));
        }
        if (file.getSize() > MAX_BYTES) {
            return ResponseEntity.badRequest().body(Map.of("error", "FILE_TOO_LARGE", "message", "Max file size is 25 MB."));
        }
        String rawType = file.getContentType();
        String contentType = rawType != null ? rawType.toLowerCase() : "";
        if (!ALLOWED_TYPES.contains(contentType)) {
            return ResponseEntity.badRequest().body(Map.of("error", "UNSUPPORTED_MEDIA_TYPE", "message", "Only PNG and JPEG images are supported."));
        }

        String origName = file.getOriginalFilename() != null
            ? Path.of(file.getOriginalFilename()).getFileName().toString()
            : "upload.png";
        UserAccount actor = (UserAccount) request.getAttribute(RbacAuthFilter.AUTH_USER_ATTR);
        SatelliteImage saved = imageService.store(storm, file.getBytes(), origName, contentType, "UPLOAD", null, actor);

        auditService.record(actor, "UPLOAD_SATELLITE_IMAGE", "SATELLITE_IMAGE", String.valueOf(saved.getId()),
            Map.of("storm_id", stormId, "filename", origName, "sha256", saved.getSha256Checksum()));

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
            "id", saved.getId(),
            "storm_id", stormId,
            "original_filename", saved.getOriginalFilename(),
            "content_type", saved.getContentType(),
            "file_size_bytes", saved.getFileSizeBytes(),
            "sha256_checksum", saved.getSha256Checksum(),
            "uploaded_at_utc", saved.getUploadedAtUtc().toString()
        ));
    }

    @PostMapping("/satellite-images/{imageId}/analyze")
    @Transactional
    public ResponseEntity<Object> analyzeSatelliteImage(
        @PathVariable Integer imageId,
        @RequestParam(defaultValue = "false") boolean force,
        HttpServletRequest request
    ) throws IOException {
        SatelliteImage img = imageRepository.findById(Objects.requireNonNull(imageId))
            .orElseThrow(() -> new ResourceNotFoundException("SatelliteImage", imageId));

        if (!force && analysisRepository.existsBySatelliteImageIdAndStatusIn(imageId, List.of("PENDING", "COMPLETED"))) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "error", "ANALYSIS_ALREADY_EXISTS",
                "message", "Satellite image already has a PENDING or COMPLETED analysis. Pass force=true to re-run."
            ));
        }

        UserAccount actor = (UserAccount) request.getAttribute(RbacAuthFilter.AUTH_USER_ATTR);
        SatelliteAnalysisRecord saved = imageService.analyze(img, actor);
        auditService.record(actor, "ANALYZE_SATELLITE_IMAGE", "SATELLITE_ANALYSIS", String.valueOf(saved.getId()),
            Map.of("image_id", imageId, "status", saved.getStatus()));

        return ResponseEntity.ok(Map.of(
            "id", saved.getId(),
            "satellite_image_id", imageId,
            "storm_id", saved.getStorm().getId(),
            "status", saved.getStatus(),
            "predicted_t_number", saved.getPredictedTNumber() != null ? saved.getPredictedTNumber() : "",
            "error_message", saved.getErrorMessage() != null ? saved.getErrorMessage() : ""
        ));
    }

    @GetMapping("/audit-logs")
    public Map<String, Object> listAuditLogs(
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        Page<AdminAuditLog> logs = auditService.listLogs(page, size);
        return Map.of(
            "total", logs.getTotalElements(),
            "page", logs.getNumber(),
            "size", logs.getSize(),
            "items", logs.getContent().stream().map(l -> Map.of(
                "id", l.getId(),
                "actor_username", l.getActorUsername(),
                "action", l.getAction(),
                "target_type", l.getTargetType(),
                "target_id", l.getTargetId() != null ? l.getTargetId() : "",
                "details", l.getDetails(),
                "created_at_utc", l.getCreatedAtUtc().toString()
            )).toList()
        );
    }
}
