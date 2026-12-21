package com.projectestimation.backend.pmp.review.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "pmp_review_documents")
public class PmpReviewDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "review_id", nullable = false)
    private PmpReview review;

    @Column(name = "document_type", nullable = false)
    private String documentType;

    @Column(nullable = false)
    private String status = "PENDING";

    @Column(name = "file_path", length = 1000)
    private String filePath;

    @Column(name = "generated_at")
    private LocalDateTime generatedAt;

    @Column(name = "last_error", length = 2000)
    private String lastError;

    @Column(nullable = false)
    private int attempts = 0;

    @Column(name = "record_status", length = 20)
    private String recordStatus = "ACTIVE";

    @Column(name = "version_number")
    private Integer versionNumber = 1;

    @Column(name = "document_record_id")
    private Long documentRecordId;

    @Column(name = "document_version")
    private Integer documentVersion;

    @Column(name = "original_file_name", length = 500)
    private String originalFileName;

    public Long getId() { return id; }

    public PmpReview getReview() { return review; }
    public void setReview(PmpReview value) { review = value; }

    public String getDocumentType() { return documentType; }
    public void setDocumentType(String value) {
        documentType = value;
    }

    public String getStatus() { return status; }
    public void setStatus(String value) { status = value; }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String value) {
        filePath = value;
    }

    public LocalDateTime getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(LocalDateTime value) {
        generatedAt = value;
    }

    public String getLastError() { return lastError; }
    public void setLastError(String value) { lastError = value; }

    public int getAttempts() { return attempts; }
    public void setAttempts(int value) { attempts = value; }

    public String getRecordStatus() { return recordStatus; }
    public void setRecordStatus(String value) { recordStatus = value; }

    public Integer getVersionNumber() { return versionNumber; }
    public void setVersionNumber(Integer value) { versionNumber = value; }

    public Long getDocumentRecordId() { return documentRecordId; }
    public void setDocumentRecordId(Long value) { documentRecordId = value; }

    public Integer getDocumentVersion() { return documentVersion; }
    public void setDocumentVersion(Integer value) { documentVersion = value; }

    public String getOriginalFileName() { return originalFileName; }
    public void setOriginalFileName(String value) { originalFileName = value; }
}
