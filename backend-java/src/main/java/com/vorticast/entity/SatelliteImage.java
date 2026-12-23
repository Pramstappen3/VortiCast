package com.vorticast.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "satellite_images")
public class SatelliteImage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "storm_id", nullable = false)
    private Storm storm;

    @Column(name = "original_filename", length = 255, nullable = false)
    private String originalFilename;

    @Column(name = "stored_path", length = 512, nullable = false)
    private String storedPath;

    @Column(name = "content_type", length = 64, nullable = false)
    private String contentType;

    @Column(name = "file_size_bytes", nullable = false)
    private long fileSizeBytes;

    @Column(name = "sha256_checksum", length = 64, nullable = false)
    private String sha256Checksum;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uploaded_by")
    private UserAccount uploadedBy;

    @Column(name = "uploaded_at_utc", nullable = false, updatable = false)
    private Instant uploadedAtUtc;

    @Column(name = "source", length = 64, nullable = false)
    private String source = "UPLOAD";

    @Column(name = "captured_at_utc")
    private Instant capturedAtUtc;

    @PrePersist
    void onCreate() {
        if (this.uploadedAtUtc == null) this.uploadedAtUtc = Instant.now();
    }

    public Integer getId() { return id; }
    public Storm getStorm() { return storm; }
    public void setStorm(Storm storm) { this.storm = storm; }
    public String getOriginalFilename() { return originalFilename; }
    public void setOriginalFilename(String originalFilename) { this.originalFilename = originalFilename; }
    public String getStoredPath() { return storedPath; }
    public void setStoredPath(String storedPath) { this.storedPath = storedPath; }
    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }
    public long getFileSizeBytes() { return fileSizeBytes; }
    public void setFileSizeBytes(long fileSizeBytes) { this.fileSizeBytes = fileSizeBytes; }
    public String getSha256Checksum() { return sha256Checksum; }
    public void setSha256Checksum(String sha256Checksum) { this.sha256Checksum = sha256Checksum; }
    public UserAccount getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(UserAccount uploadedBy) { this.uploadedBy = uploadedBy; }
    public Instant getUploadedAtUtc() { return uploadedAtUtc; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public Instant getCapturedAtUtc() { return capturedAtUtc; }
    public void setCapturedAtUtc(Instant capturedAtUtc) { this.capturedAtUtc = capturedAtUtc; }
}
