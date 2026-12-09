package com.projectestimation.backend.projectschedule.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public class SaveProjectScheduleTaskRequest {

    private Long id;

    private Integer sequence;
    
    private Integer sprintNumber;

    private String taskName;

    private Integer duration;

    private LocalDate plannedStartDate;

    private LocalDate plannedEndDate;

    private LocalDate actualStartDate;

    private LocalDate actualEndDate;

    private String predecessor;

    private String status;
    
    private BigDecimal plannedResourceCount;
    private BigDecimal actualResourceCount;
    private BigDecimal plannedHours;
    private BigDecimal actualHours;
    
    private List<SaveTaskBreakdownRequest> taskBreakdowns;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Integer getSequence() {
        return sequence;
    }

    public void setSequence(Integer sequence) {
        this.sequence = sequence;
    }

    public Integer getSprintNumber() {
        return sprintNumber;
    }

    public void setSprintNumber(Integer sprintNumber) {
        this.sprintNumber = sprintNumber;
    }
    
    public String getTaskName() {
        return taskName;
    }

    public void setTaskName(String taskName) {
        this.taskName = taskName;
    }

    public Integer getDuration() {
        return duration;
    }

    public void setDuration(Integer duration) {
        this.duration = duration;
    }

    public LocalDate getPlannedStartDate() {
        return plannedStartDate;
    }

    public void setPlannedStartDate(LocalDate plannedStartDate) {
        this.plannedStartDate = plannedStartDate;
    }

    public LocalDate getPlannedEndDate() {
        return plannedEndDate;
    }

    public void setPlannedEndDate(LocalDate plannedEndDate) {
        this.plannedEndDate = plannedEndDate;
    }

    public LocalDate getActualStartDate() {
        return actualStartDate;
    }

    public void setActualStartDate(LocalDate actualStartDate) {
        this.actualStartDate = actualStartDate;
    }

    public LocalDate getActualEndDate() {
        return actualEndDate;
    }

    public void setActualEndDate(LocalDate actualEndDate) {
        this.actualEndDate = actualEndDate;
    }

    public String getPredecessor() {
        return predecessor;
    }

    public void setPredecessor(String predecessor) {
        this.predecessor = predecessor;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public BigDecimal getPlannedResourceCount() {
        return plannedResourceCount;
    }

    public void setPlannedResourceCount(BigDecimal plannedResourceCount) {
        this.plannedResourceCount = plannedResourceCount;
    }

    public BigDecimal getActualResourceCount() {
        return actualResourceCount;
    }

    public void setActualResourceCount(BigDecimal actualResourceCount) {
        this.actualResourceCount = actualResourceCount;
    }

    public BigDecimal getPlannedHours() {
        return plannedHours;
    }

    public void setPlannedHours(BigDecimal plannedHours) {
        this.plannedHours = plannedHours;
    }

    public BigDecimal getActualHours() {
        return actualHours;
    }

    public void setActualHours(BigDecimal actualHours) {
        this.actualHours = actualHours;
    }
    
	public List<SaveTaskBreakdownRequest> getTaskBreakdowns() {
		return taskBreakdowns;
	}

	public void setTaskBreakdowns(List<SaveTaskBreakdownRequest> taskBreakdowns) {
		this.taskBreakdowns = taskBreakdowns;
	}
    
    
}