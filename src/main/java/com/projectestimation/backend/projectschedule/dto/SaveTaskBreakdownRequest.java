package com.projectestimation.backend.projectschedule.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class SaveTaskBreakdownRequest {

	private Long id;
	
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
    
    private BigDecimal estimatedHours;

    private BigDecimal plannedResourceCount;

    private BigDecimal actualResourceCount;

    private BigDecimal actualHoursPerDay;
    
    private BigDecimal plannedHours;
    private BigDecimal actualHours;
}
