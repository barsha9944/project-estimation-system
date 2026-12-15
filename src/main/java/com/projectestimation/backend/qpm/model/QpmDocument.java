package com.projectestimation.backend.qpm.model;

import java.time.LocalDateTime;

import com.projectestimation.backend.opportunity.model.Opportunity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(
        name = "qpm_documents",
        indexes = {
                @Index(name = "idx_qpm_documents_opportunity_id", columnList = "opportunity_id"),
                @Index(name = "idx_qpm_documents_opp_generated", columnList = "opportunity_id, generated_at")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QpmDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "opportunity_id", nullable = false)
    private Opportunity opportunity;

    @Column(name = "document_sequence")
    private Integer documentSequence;

    @Column(name = "document_name", length = 255)
    private String documentName;

    @Column(name = "start_sprint")
    private Integer startSprint;

    @Column(name = "end_sprint")
    private Integer endSprint;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    @Builder.Default
    private QpmStatus status = QpmStatus.PENDING;

    @Column(name = "file_name", length = 255)
    private String fileName;

    @Column(name = "file_path", length = 1000)
    private String filePath;

    @Column(name = "file_hash", length = 128)
    private String fileHash;

    @Column(name = "file_last_modified")
    private LocalDateTime fileLastModified;

    @Column(name = "source_metrics_file_path", length = 1000)
    private String sourceMetricsFilePath;

    @Column(name = "source_metrics_file_hash", length = 128)
    private String sourceMetricsFileHash;

    @Column(name = "sprint_count")
    private Integer sprintCount;

    @Column(name = "data_sufficiency_status", length = 64)
    private String dataSufficiencyStatus;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "generated_at")
    private LocalDateTime generatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
        if (this.status == null) {
            this.status = QpmStatus.PENDING;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
