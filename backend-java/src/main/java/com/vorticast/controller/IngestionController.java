package com.vorticast.controller;

import com.vorticast.dto.request.StormIngestionBatchRequest;
import com.vorticast.dto.response.DataIngestionRunResponse;
import com.vorticast.entity.SatelliteAnalysisRecord;
import com.vorticast.entity.SatelliteImage;
import com.vorticast.entity.Storm;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.SatelliteAnalysisRecordRepository;
import com.vorticast.repository.SatelliteImageRepository;
import com.vorticast.repository.StormRepository;
import com.vorticast.service.SatelliteImageService;
import com.vorticast.service.StormIngestionService;
import jakarta.validation.Valid;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/internal/ingestion")
public class IngestionController {

    private static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg");

    private final StormIngestionService ingestionService;
    private final StormRepository stormRepository;
    private final SatelliteImageRepository imageRepository;
    private final SatelliteAnalysisRecordRepository analysisRepository;
    private final SatelliteImageService imageService;
    private final String internalImportToken;

    public IngestionController(
        StormIngestionService ingestionService,
        StormRepository stormRepository,
        SatelliteImageRepository imageRepository,
        SatelliteAnalysisRecordRepository analysisRepository,
        SatelliteImageService imageService,
        @Value("${vorticast.internal-import-token:}") String internalImportToken
    ) {
        this.ingestionService = ingestionService;
        this.stormRepository = stormRepository;
        this.imageRepository = imageRepository;
        this.analysisRepository = analysisRepository;
        this.imageService = imageService;
        this.internalImportToken = internalImportToken;
    }

    @PostMapping("/storms")
    public ResponseEntity<Object> ingestStormBatch(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @Valid @RequestBody StormIngestionBatchRequest request
    ) {
        ResponseEntity<Object> authError = validateInternalToken(token);
        if (authError != null) {
            return authError;
        }
        return ResponseEntity.status(HttpStatus.OK).body(ingestionService.ingestBatch(request));
    }

    /**
     * Stores one satellite pass from the live feed and runs the T-number model on it. Sending the same pass
     * again is safe: it is stored once, and only analysed again if no analysis has succeeded yet.
     */
    @PostMapping(value = "/satellite-images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Object> ingestSatelliteImage(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @RequestParam("storm_id") Integer stormId,
        @RequestParam("source") String source,
        @RequestParam("captured_at_utc") Instant capturedAtUtc,
        @RequestParam("file") MultipartFile file,
        @RequestParam(name = "infrared", required = false) MultipartFile infrared
    ) throws IOException {
        ResponseEntity<Object> authError = validateInternalToken(token);
        if (authError != null) {
            return authError;
        }
        String contentType = file.getContentType();
        if (file.isEmpty() || contentType == null || !IMAGE_TYPES.contains(contentType)
            || !source.matches("[A-Za-z0-9_-]{1,64}")
            || (infrared != null && !"image/png".equals(infrared.getContentType()))) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "INVALID_IMAGE",
                "message", "Send a non-empty PNG or JPEG with a short source name. The infrared image must be a PNG."
            ));
        }
        Storm storm = stormRepository.findById(Objects.requireNonNull(stormId))
            .orElseThrow(() -> new ResourceNotFoundException("Storm", stormId));

        SatelliteImage image = imageRepository
            .findByStormIdAndSourceAndCapturedAtUtc(stormId, source, capturedAtUtc)
            .orElse(null);
        if (image == null) {
            String extension = contentType.endsWith("png") ? ".png" : ".jpg";
            String filename = source + "_" + capturedAtUtc.toString().replace(":", "") + extension;
            image = imageService.store(storm, file.getBytes(), filename, contentType, source, capturedAtUtc, null);
        } else if (analysisRepository.existsBySatelliteImageIdAndStatusIn(image.getId(), List.of("COMPLETED"))) {
            return ResponseEntity.ok(Map.of("image_id", image.getId(), "status", "ALREADY_ANALYZED"));
        }

        if (infrared != null && !infrared.isEmpty()) {
            imageService.storeInfrared(image, infrared.getBytes());
        }
        SatelliteAnalysisRecord analysis = imageService.analyze(image, null);
        return ResponseEntity.ok(Map.of(
            "image_id", image.getId(),
            "status", analysis.getStatus(),
            "predicted_t_number", Objects.requireNonNullElse(analysis.getPredictedTNumber(), ""),
            "error_message", Objects.requireNonNullElse(analysis.getErrorMessage(), "")
        ));
    }

    @GetMapping("/runs")
    public ResponseEntity<Object> listIngestionRuns(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        ResponseEntity<Object> authError = validateInternalToken(token);
        if (authError != null) {
            return authError;
        }
        List<DataIngestionRunResponse> runs = ingestionService.listRuns(page, size);
        return ResponseEntity.ok(Map.of("total", runs.size(), "items", runs));
    }

    private ResponseEntity<Object> validateInternalToken(String token) {
        if (internalImportToken == null || internalImportToken.isBlank()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "error", "IMPORT_DISABLED",
                "message", "Data ingestion is disabled until VORTICAST_INTERNAL_IMPORT_TOKEN is configured."
            ));
        }

        if (token == null || token.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                "error", "UNAUTHORIZED",
                "message", "Missing X-Internal-Token header."
            ));
        }

        boolean valid = MessageDigest.isEqual(
            token.getBytes(StandardCharsets.UTF_8),
            internalImportToken.getBytes(StandardCharsets.UTF_8)
        );
        if (!valid) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "error", "FORBIDDEN",
                "message", "Invalid X-Internal-Token header."
            ));
        }
        return null;
    }
}
