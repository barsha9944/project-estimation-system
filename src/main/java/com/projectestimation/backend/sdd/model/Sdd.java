package com.projectestimation.backend.sdd.model;

import com.projectestimation.backend.opportunity.model.Opportunity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "sdd")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Sdd {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "opportunity_id", nullable = false)
    private Opportunity opportunity;

    @Column(name = "sdd_data", columnDefinition = "TEXT")
    private String sddData;

    @Column(name = "file_path")
    private String filePath;

    @Column(name = "file_hash")
    private String fileHash;

    @Column(name = "file_last_modified")
    private java.time.LocalDateTime fileLastModified;

    @Column(name = "record_status", length = 20)
    @Builder.Default
    private String recordStatus = "ACTIVE";

    @Column(name = "version_number")
    @Builder.Default
    private Integer versionNumber = 1;
}