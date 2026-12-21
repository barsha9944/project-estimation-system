package com.projectestimation.backend.document.upload;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(
        name = "opportunity_document_sources",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_opp_doc_source_opp_module",
                columnNames = {"opportunity_id", "module_name"}
        )
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OpportunityDocumentSource {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "opportunity_id", nullable = false)
    private Long opportunityId;

    @Column(name = "module_name", nullable = false, length = 60)
    private String moduleName;

    @Column(name = "record_id")
    private Long recordId;

    @Column(name = "file_name", length = 500)
    private String fileName;

    @Column(name = "relative_path", length = 1000)
    private String relativePath;

    @Column(name = "file_extension", length = 20)
    private String fileExtension;

    @Column(name = "file_hash", length = 128)
    private String fileHash;

    @Column(name = "uploaded_at")
    private LocalDateTime uploadedAt;
}
