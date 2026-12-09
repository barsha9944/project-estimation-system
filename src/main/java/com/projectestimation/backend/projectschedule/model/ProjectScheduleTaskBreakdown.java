package com.projectestimation.backend.projectschedule.model;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Data
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "project_schedule_task_breakdown")
public class ProjectScheduleTaskBreakdown {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_schedule_task_id")
    private ProjectScheduleTask projectScheduleTask;

    private String activityName;

    private Integer duration;

    private LocalDate plannedStartDate;

    private LocalDate plannedEndDate;
    
    private LocalDate actualStartDate;

    private LocalDate actualEndDate;
    
    private String status;
    
    private Integer progress;
    
    private Integer sequence;

    private String predecessor;
    
 // Original effort allocated to this task breakdown
    private BigDecimal estimatedHours;

    // Resource allocation recommended by Gemini
    private BigDecimal plannedResourceCount;

    // Actual resources assigned by the user
    private BigDecimal actualResourceCount;

    // Actual working capacity per day
    private BigDecimal actualHoursPerDay;
    
 // Total planned and actual effort in hours.
    private BigDecimal plannedHours;
    private BigDecimal actualHours;
}
