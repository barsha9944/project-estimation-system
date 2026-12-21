package com.projectestimation.backend.estimation.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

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
import lombok.Data;

@Entity
@Table(name = "estimation_analysis")
@Data
public class EstimationAnalysis {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "opportunity_id")
    private Opportunity opportunity;

    private Integer actorWeight;      // AW

    private Integer uucp;

    private Double tcf;

    private Double ef;

    private Double ucp;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
    
    private Double benchmarkProductivityRatio;
    
    private Double hoursOfEffort;
    
    private String currency;

    private BigDecimal hourlyRate;

    private BigDecimal projectPrice;

    private String filePath;

    private String fileName;

    private String fileHash;

    private LocalDateTime fileLastModified;

    @Column(name = "record_status", length = 20)
    private String recordStatus = "ACTIVE";

    @Column(name = "version_number")
    private Integer versionNumber = 1;
}