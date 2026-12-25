package com.vorticast.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vorticast.entity.Observation;
import com.vorticast.entity.SatelliteAnalysisRecord;
import com.vorticast.entity.SatelliteImage;
import com.vorticast.entity.Storm;
import com.vorticast.entity.UserAccount;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.SatelliteAnalysisRecordRepository;
import com.vorticast.repository.SatelliteImageRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/** Stores satellite images and runs the T-number model on them, for admin uploads and the live feed alike. */
@Service
public class SatelliteImageService {

    private static final String UPLOAD = "UPLOAD";
    private static final Duration HISTORY = Duration.ofHours(72);

    private final SatelliteImageRepository imageRepository;
    private final SatelliteAnalysisRecordRepository analysisRepository;
    private final ObservationRepository observationRepository;
    private final ObjectMapper objectMapper;
    private final Path uploadRoot;
    private final RestClient mlRestClient;

    public SatelliteImageService(
        SatelliteImageRepository imageRepository,
        SatelliteAnalysisRecordRepository analysisRepository,
        ObservationRepository observationRepository,
        @Value("${vorticast.satellite-upload-dir:uploads/satellite}") String uploadDir,
        @Value("${vorticast.ml-service.base-url:http://localhost:8001/ml/v1}") String mlBaseUrl
    ) {
        this.imageRepository = imageRepository;
        this.analysisRepository = analysisRepository;
        this.observationRepository = observationRepository;
        this.objectMapper = new ObjectMapper();
        this.uploadRoot = Path.of(uploadDir).toAbsolutePath().normalize();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(5_000);
        requestFactory.setReadTimeout(60_000);
        this.mlRestClient = RestClient.builder()
            .requestFactory(requestFactory)
            .baseUrl(Objects.requireNonNull(mlBaseUrl))
            .build();
    }

    /** {@code capturedAtUtc} is when the satellite took the image, or null when that is not known. */
    public SatelliteImage store(
        Storm storm, byte[] bytes, String filename, String contentType,
        String source, Instant capturedAtUtc, UserAccount uploadedBy
    ) throws IOException {
        String sha = sha256Hex(bytes);
        Path stormDir = uploadRoot.resolve("storm_" + storm.getId());
        Files.createDirectories(stormDir);
        Path target = stormDir.resolve(sha.substring(0, 12) + "_" + filename.replaceAll("[^A-Za-z0-9._-]", "_"));
        Files.write(target, bytes);

        SatelliteImage image = new SatelliteImage();
        image.setStorm(storm);
        image.setOriginalFilename(filename);
        image.setStoredPath(target.toString());
        image.setContentType(contentType);
        image.setFileSizeBytes(bytes.length);
        image.setSha256Checksum(sha);
        image.setSource(source);
        image.setCapturedAtUtc(capturedAtUtc);
        image.setUploadedBy(uploadedBy);
        return imageRepository.save(image);
    }

    /** Keeps the infrared image of the same pass next to the colour image, where {@link #analyze} finds it. */
    public void storeInfrared(SatelliteImage image, byte[] png) throws IOException {
        Files.write(infraredPath(image), png);
    }

    private static Path infraredPath(SatelliteImage image) {
        return Path.of(image.getStoredPath() + ".infrared.png");
    }

    /** Never throws when the model fails: the returned record says FAILED and why. */
    public SatelliteAnalysisRecord analyze(SatelliteImage image, UserAccount requestedBy) {
        SatelliteAnalysisRecord rec = new SatelliteAnalysisRecord();
        rec.setSatelliteImage(image);
        rec.setStorm(image.getStorm());
        rec.setStatus("PENDING");
        rec.setRequestedBy(requestedBy);
        rec = analysisRepository.save(rec);

        try {
            byte[] bytes = Files.readAllBytes(Path.of(image.getStoredPath()));
            Map<String, Object> request = new HashMap<>(Map.of(
                "image_base64", Base64.getEncoder().encodeToString(bytes),
                "filename", image.getOriginalFilename()
            ));
            if (!UPLOAD.equals(image.getSource())) {
                Instant taken = image.getCapturedAtUtc();
                Integer stormId = image.getStorm().getId();
                Optional<Observation> fix = taken == null ? Optional.empty()
                    : observationRepository.findFirstByStormIdAndTimestampUtcLessThanEqualOrderByTimestampUtcDesc(stormId, taken);
                fix.or(() -> observationRepository.findFirstByStormIdOrderByTimestampUtcDesc(stormId))
                    .ifPresent(o -> request.put("live_feed_latitude", o.getLatitude()));
                fix.ifPresent(o -> {
                    request.put("live_feed_longitude", o.getLongitude());
                    request.put("captured_at_utc", taken.toString());
                });
                Path infrared = infraredPath(image);
                if (Files.isRegularFile(infrared)) {
                    request.put("infrared_base64", Base64.getEncoder().encodeToString(Files.readAllBytes(infrared)));
                    request.put("earlier_winds", earlierWinds(image));
                }
            }
            String payload = objectMapper.writeValueAsString(request);
            @SuppressWarnings("unchecked")
            Map<String, Object> mlResp = mlRestClient.post()
                .uri("/satellite/classify")
                .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                .body(Objects.requireNonNull(payload))
                .retrieve()
                .body(Map.class);

            rec.setStatus("COMPLETED");
            rec.setPredictedTNumber(mlResp != null ? String.valueOf(mlResp.get("predicted_t_number")) : null);
            rec.setConfidenceScore(mlResp != null && mlResp.get("confidence_score") instanceof Number n ? n.doubleValue() : null);
            rec.setEstimatedWindKts(mlResp != null && mlResp.get("estimated_wind_kts") instanceof Number n ? n.doubleValue() : null);
            rec.setStormWindKts(mlResp != null && mlResp.get("storm_wind_kts") instanceof Number n ? n.doubleValue() : null);
            rec.setStrengthGroup(mlResp != null && mlResp.get("strength_group") instanceof String g ? g : null);
            rec.setGroupConfidence(mlResp != null && mlResp.get("group_confidence") instanceof Number n ? n.doubleValue() : null);
            rec.setModelName(mlResp != null ? String.valueOf(mlResp.get("model_name")) : null);
            rec.setModelVersion(mlResp != null ? String.valueOf(mlResp.get("model_version")) : null);
        } catch (Exception ex) {
            rec.setStatus("FAILED");
            rec.setErrorMessage(ex.getMessage());
        }
        rec.setCompletedAtUtc(Instant.now());
        return analysisRepository.save(rec);
    }

    /** The storm's own earlier passes: one estimate per image, with its age in hours. */
    private List<Map<String, Double>> earlierWinds(SatelliteImage image) {
        Instant time = image.getCapturedAtUtc();
        if (time == null) {
            return List.of();
        }
        Map<Integer, Map<String, Double>> byImage = new LinkedHashMap<>();
        analysisRepository.findEarlierEstimates(image.getStorm().getId(), image.getId(), time.minus(HISTORY), time)
            .forEach(r -> byImage.putIfAbsent(r.getSatelliteImage().getId(), Map.of(
                "hours_ago", Duration.between(r.getSatelliteImage().getCapturedAtUtc(), time).toSeconds() / 3600.0,
                "wind_kts", r.getEstimatedWindKts())));
        return List.copyOf(byImage.values());
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
