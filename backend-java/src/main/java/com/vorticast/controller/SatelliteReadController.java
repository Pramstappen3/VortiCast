package com.vorticast.controller;

import com.vorticast.entity.SatelliteAnalysisRecord;
import com.vorticast.entity.SatelliteImage;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.SatelliteAnalysisRecordRepository;
import com.vorticast.repository.SatelliteImageRepository;
import com.vorticast.repository.StormRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/storms")
public class SatelliteReadController {

    private final StormRepository stormRepository;
    private final SatelliteImageRepository imageRepository;
    private final SatelliteAnalysisRecordRepository analysisRepository;

    public SatelliteReadController(
        StormRepository stormRepository,
        SatelliteImageRepository imageRepository,
        SatelliteAnalysisRecordRepository analysisRepository
    ) {
        this.stormRepository = stormRepository;
        this.imageRepository = imageRepository;
        this.analysisRepository = analysisRepository;
    }

    @GetMapping("/{stormId}/satellite-images")
    public Map<String, Object> listStormSatelliteImages(@PathVariable Integer stormId) {
        if (!stormRepository.existsById(Objects.requireNonNull(stormId))) {
            throw new ResourceNotFoundException("Storm", stormId);
        }
        List<SatelliteImage> images = imageRepository.findByStormIdOrderByUploadedAtUtcDesc(stormId);
        List<Map<String, Object>> items = images.stream().map(img -> {
            Map<String, Object> item = new HashMap<>();
            item.put("id", img.getId());
            item.put("storm_id", stormId);
            item.put("original_filename", img.getOriginalFilename());
            item.put("content_type", img.getContentType());
            item.put("file_size_bytes", img.getFileSizeBytes());
            item.put("sha256_checksum", img.getSha256Checksum());
            item.put("uploaded_at_utc", img.getUploadedAtUtc().toString());
            item.put("source", img.getSource());
            item.put("captured_at_utc", img.getCapturedAtUtc() != null ? img.getCapturedAtUtc().toString() : null);
            SatelliteAnalysisRecord latest = analysisRepository
                .findFirstBySatelliteImageIdOrderByCreatedAtUtcDesc(img.getId())
                .orElse(null);
            Map<String, Object> analysis = latest == null ? null : new HashMap<>(Map.of(
                "id", latest.getId(),
                "status", latest.getStatus(),
                "predicted_t_number", latest.getPredictedTNumber() != null ? latest.getPredictedTNumber() : "",
                "confidence_score", latest.getConfidenceScore() != null ? latest.getConfidenceScore() : 0.0,
                "model_name", latest.getModelName() != null ? latest.getModelName() : "",
                "model_version", latest.getModelVersion() != null ? latest.getModelVersion() : "",
                "error_message", latest.getErrorMessage() != null ? latest.getErrorMessage() : ""
            ));
            if (latest != null) {
                analysis.put("storm_wind_kts", latest.getStormWindKts());
                analysis.put("strength_group", latest.getStrengthGroup());
                analysis.put("group_confidence", latest.getGroupConfidence());
            }
            item.put("latest_analysis", analysis);
            return item;
        }).toList();

        return Map.of("storm_id", stormId, "total", items.size(), "items", items);
    }

    @GetMapping("/{stormId}/satellite-images/{imageId}/file")
    public ResponseEntity<Resource> getSatelliteImageFile(
        @PathVariable Integer stormId,
        @PathVariable Integer imageId
    ) throws java.io.IOException {
        SatelliteImage img = imageRepository.findById(Objects.requireNonNull(imageId))
            .filter(i -> Objects.equals(i.getStorm().getId(), stormId))
            .orElseThrow(() -> new ResourceNotFoundException("SatelliteImage", imageId));
        Path path = Path.of(img.getStoredPath());
        if (!Files.exists(path)) {
            throw new ResourceNotFoundException("SatelliteImageFile", imageId);
        }
        byte[] bytes = Files.readAllBytes(path);
        return ResponseEntity.ok()
            .contentType(Objects.requireNonNull(MediaType.parseMediaType(Objects.requireNonNull(img.getContentType()))))
            .body(new ByteArrayResource(Objects.requireNonNull(bytes)));
    }

    @GetMapping("/{stormId}/satellite-images/{imageId}/analyses")
    public Map<String, Object> listImageAnalyses(
        @PathVariable Integer stormId,
        @PathVariable Integer imageId
    ) {
        SatelliteImage img = imageRepository.findById(Objects.requireNonNull(imageId))
            .filter(i -> Objects.equals(i.getStorm().getId(), stormId))
            .orElseThrow(() -> new ResourceNotFoundException("SatelliteImage", imageId));
        List<SatelliteAnalysisRecord> records = analysisRepository.findBySatelliteImageIdOrderByCreatedAtUtcDesc(img.getId());
        List<Map<String, Object>> items = records.stream().map(rec -> {
            Map<String, Object> m = new HashMap<>();
            m.put("id", rec.getId());
            m.put("status", rec.getStatus());
            m.put("predicted_t_number", rec.getPredictedTNumber() != null ? rec.getPredictedTNumber() : "");
            m.put("confidence_score", rec.getConfidenceScore());
            m.put("model_name", rec.getModelName() != null ? rec.getModelName() : "");
            m.put("model_version", rec.getModelVersion() != null ? rec.getModelVersion() : "");
            m.put("error_message", rec.getErrorMessage() != null ? rec.getErrorMessage() : "");
            m.put("created_at_utc", rec.getCreatedAtUtc() != null ? rec.getCreatedAtUtc().toString() : null);
            m.put("completed_at_utc", rec.getCompletedAtUtc() != null ? rec.getCompletedAtUtc().toString() : null);
            return m;
        }).toList();
        return Map.of("image_id", imageId, "total", items.size(), "items", items);
    }
}
