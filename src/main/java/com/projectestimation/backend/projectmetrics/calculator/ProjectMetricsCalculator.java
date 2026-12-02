package com.projectestimation.backend.projectmetrics.calculator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.time.DayOfWeek;
import java.time.LocalDate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.estimation.model.EstimationAnalysis;
import com.projectestimation.backend.estimation.model.EstimationUseCase;
import com.projectestimation.backend.estimation.repository.EstimationAnalysisRepository;
import com.projectestimation.backend.estimation.repository.EstimationUseCaseRepository;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.projectmetrics.dto.AnalysisMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.CodingMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.DesignMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.OtherActivityMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.ProjectMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.QualityMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.SitMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.SprintMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.SummaryMetricsResponse;
import com.projectestimation.backend.projectmetrics.service.CodeReviewDefectService;
import com.projectestimation.backend.projectschedule.model.ProjectSchedule;
import com.projectestimation.backend.projectschedule.model.ProjectScheduleTask;
import com.projectestimation.backend.projectschedule.model.ProjectScheduleTaskBreakdown;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleRepository;
import com.projectestimation.backend.proposal.repository.ProposalRepository;
import com.projectestimation.backend.review.dto.ReviewFindingDto;
import com.projectestimation.backend.review.model.DocumentReview;
import com.projectestimation.backend.review.model.DocumentReviewType;
import com.projectestimation.backend.review.repository.DocumentReviewRepository;
import com.projectestimation.backend.testcase.model.TestCase;
import com.projectestimation.backend.testcase.model.TestCaseScenario;
import com.projectestimation.backend.testcase.model.TestCaseStep;
import com.projectestimation.backend.testcase.repository.TestCaseRepository;
import net.sourceforge.plantuml.utils.Log;
@Component
public class ProjectMetricsCalculator {
      private final OpportunityRepository opportunityRepository;
      private final EstimationAnalysisRepository estimationAnalysisRepository;
      private final EstimationUseCaseRepository estimationUseCaseRepository;
      private final ProposalRepository proposalRepository;
      private final ProjectScheduleRepository projectScheduleRepository;
      private final TestCaseRepository testCaseRepository;
      private final DocumentReviewRepository documentReviewRepository;
      private final ObjectMapper objectMapper;
      private final CodeReviewDefectService codeReviewDefectService;
      public ProjectMetricsCalculator(
              OpportunityRepository opportunityRepository,
              EstimationAnalysisRepository estimationAnalysisRepository,
              EstimationUseCaseRepository estimationUseCaseRepository,
              ProposalRepository proposalRepository,
              ProjectScheduleRepository projectScheduleRepository,
              TestCaseRepository testCaseRepository,
              DocumentReviewRepository documentReviewRepository,
              ObjectMapper objectMapper,
              CodeReviewDefectService codeReviewDefectService) {
          this.opportunityRepository = opportunityRepository;
          this.estimationAnalysisRepository = estimationAnalysisRepository;
          this.proposalRepository = proposalRepository;
          this.projectScheduleRepository = projectScheduleRepository;
          this.testCaseRepository = testCaseRepository;
          this.documentReviewRepository = documentReviewRepository;
          this.objectMapper = objectMapper;
          this.estimationUseCaseRepository = estimationUseCaseRepository;
          this.codeReviewDefectService = codeReviewDefectService;
      }
      @Transactional(readOnly = true)
      public ProjectMetricsResponse calculate(
              Long opportunityId) {
      	Opportunity opportunity =
      	        opportunityRepository.findById(opportunityId)
      	        .orElseThrow(() ->
      	                new ResourceNotFoundException("Opportunity not found"));
      	EstimationAnalysis analysis =
      	        estimationAnalysisRepository
      	        .findByOpportunityId(opportunityId)
      	        .orElseThrow(() ->
      	                new ResourceNotFoundException("Estimation not found"));
      	List<EstimationUseCase> estimationUseCases =
      	        estimationUseCaseRepository.findByEstimationAnalysisId(
      	                analysis.getId()
      	        );
//    	Proposal proposal =
//    	        proposalRepository
//    	        .findFirstByOpportunity_IdOrderByVersionDesc(opportunityId)
//    	        .orElseThrow(() ->
//    	                new ResourceNotFoundException("Proposal not found"));
      	ProjectSchedule schedule =
      	        projectScheduleRepository
      	        .findByOpportunityIdWithTasks(opportunityId)
      	        .orElseThrow(() ->
      	                new ResourceNotFoundException("Project Schedule not found"));
      	SummaryMetricsResponse summary =
      	        new SummaryMetricsResponse();
      	AnalysisMetricsResponse analysisResponse =
      	        new AnalysisMetricsResponse();
      	DesignMetricsResponse designResponse =
      	        new DesignMetricsResponse();
      	CodingMetricsResponse codingResponse =
      	        new CodingMetricsResponse();
      	List<Integer> codeReviewDefectCounts =
      	        codeReviewDefectService.getSprintDefectCounts(opportunityId);
      	int totalCodeReviewDefects = codeReviewDefectCounts.stream()
      	        .mapToInt(Integer::intValue)
      	        .sum();
      	codingResponse.setCodeReviewDefects(totalCodeReviewDefects);
      	SitMetricsResponse sitResponse =
      	        new SitMetricsResponse();
      	OtherActivityMetricsResponse otherActivityMetricsResponse =
      	        calculateOtherActivity(schedule);
      	QualityMetricsResponse qualityResponse =
      	        new QualityMetricsResponse();
      	summary.setProjectName(
      	        opportunity.getOpportunityName()
      	);
//    	summary.setReleaseNo(
//    	        proposal.getVersion()
//    	);
      	// Barsha: need to come later
      	summary.setTotalPlannedEffortWithoutPm(
               calculatePlannedTotalEffort(schedule)
       );
      	summary.setTotalPlannedEffort(
               summary.getTotalPlannedEffortWithoutPm()
       );
      	summary.setPlannedDuration(
      	        schedule.getDurationDays()
      	);
      	summary.setOriginalSize(
               calculateTotalUseCaseUcp(estimationUseCases)
       );
       summary.setActualSize(
               calculateActualUseCaseSize(
                       estimationUseCases,
                       schedule
               )
       );
       summary.setSizeVariance(
      	        calculateSizeVariance(
      	                summary.getOriginalSize(),
      	                summary.getActualSize()
      	        )
      	);
      	summary.setTotalActualEffortWithoutPm(
      	        calculateActualTotalEffort(schedule)
      	);
      	summary.setTotalActualEffort(
      	        summary.getTotalActualEffortWithoutPm()
      	);
      	summary.setEffortVariance(
      	        calculateEffortVariance(
      	                summary.getTotalPlannedEffort(),
      	                summary.getTotalActualEffort()
      	        )
      	);
      	summary.setActualDuration(
      	        calculateActualDuration(schedule)
      	);
      	summary.setScheduleVariance(
      	        calculateScheduleVariance(
      	                summary.getPlannedDuration(),
      	                summary.getActualDuration()
      	        )
      	);
      	summary.setActualOverallProductivity(
      	        calculateProductivity(
      	                summary.getActualSize(),
      	                summary.getTotalActualEffort()
      	        )
      	);
      	ProjectScheduleTask uatTask =
      	        getUatTask(schedule);
      	Double plannedUatEffort =
      	        calculateTaskEffort(
      	                uatTask.getDuration(),
      	                schedule
      	        );
      	Integer actualUatDuration =
      	        getActualTaskDuration(uatTask);
      	Double actualUatEffort =
      	        calculateTaskEffort(
      	                actualUatDuration,
      	                schedule
      	        );
      	qualityResponse.setPlannedUatEffort(
      	        plannedUatEffort
      	);
      	qualityResponse.setActualUatEffort(
      	        actualUatEffort
      	);
      	ProjectScheduleTask analysisTask =
      	        getAnalysisTask(schedule);
      	Integer plannedAnalysisDuration =
      	        getTaskBreakdownWorkingDays(analysisTask, false);
      	analysisResponse.setPlannedDuration(
      	        plannedAnalysisDuration
      	);
      	Integer actualAnalysisDuration =
      	        getTaskBreakdownWorkingDays(analysisTask, true);
      	analysisResponse.setActualDuration(
      	        actualAnalysisDuration
      	);
      	analysisResponse.setScheduleVariance(
      	        calculateScheduleVariance(
      	                analysisResponse.getPlannedDuration(),
      	                analysisResponse.getActualDuration()
      	        )
      	);
      	analysisResponse.setPlannedEffort(
      	        calculateTaskEffort(
      	                plannedAnalysisDuration,
      	                schedule
      	        )
      	);
      	analysisResponse.setActualEffort(
      	        calculateTaskEffort(
      	                actualAnalysisDuration,
      	                schedule
      	        )
      	);
      	analysisResponse.setProductivity(
      	        calculateProductivity(
      	                analysis.getUcp(),
      	                analysisResponse.getActualEffort()
      	        )
      	);
      	analysisResponse.setEffortVariance(
      	        calculateEffortVariance(
      	                analysisResponse.getPlannedEffort(),
      	                analysisResponse.getActualEffort()
      	        )
      	);
      	analysisResponse.setEffortInAnalysis(null);
        // SRS Review Defects. Missing or not-yet-generated reviews count as zero.
        int srsReviewDefects = getReviewDefectCount(
                opportunityId,
                DocumentReviewType.SRS
        );
        analysisResponse.setReviewDefects(srsReviewDefects);
        analysisResponse.setReviewEffort(
                calculateTaskReviewEffort(analysisTask, schedule)
        );
        analysisResponse.setDefectDensity(
                calculateReviewDefectMetric(
                        srsReviewDefects,
                        calculateActualUseCaseSize(estimationUseCases, schedule)
                )
        );
        analysisResponse.setDefectDetectionRate(
                calculateReviewDefectMetric(
                        srsReviewDefects,
                        calculateTaskReviewEffort(analysisTask, schedule)
                )
        );
      	analysisResponse.setDefectRate(null);
      	ProjectScheduleTask designTask =
      	        getDesignTask(schedule);
      	Integer plannedDesignDuration =
      	        getTaskBreakdownWorkingDays(designTask, false);
      	designResponse.setPlannedDuration(
      	        plannedDesignDuration
      	);
      	Integer actualDesignDuration =
      	        getTaskBreakdownWorkingDays(designTask, true);
      	designResponse.setActualDuration(
      	        actualDesignDuration
      	);
      	designResponse.setScheduleVariance(
      	        calculateScheduleVariance(
      	                designResponse.getPlannedDuration(),
      	                designResponse.getActualDuration()
      	        )
      	);
      	designResponse.setPlannedEffort(
      	        calculateTaskEffort(
      	                plannedDesignDuration,
      	                schedule
      	        )
      	);
      	designResponse.setActualEffort(
      	        calculateTaskEffort(
      	                actualDesignDuration,
      	                schedule
      	        )
      	);
      	designResponse.setProductivity(
      	        calculateProductivity(
      	                analysis.getUcp(),
      	                designResponse.getActualEffort()
      	        )
      	);
      	designResponse.setEffortVariance(
      	        calculateEffortVariance(
      	                designResponse.getPlannedEffort(),
      	                designResponse.getActualEffort()
      	        )
      	);
      	designResponse.setEffortInAnalysis(null);
        // SDD Review Defects. Missing or not-yet-generated reviews count as zero.
        int sddReviewDefects = getReviewDefectCount(
                opportunityId,
                DocumentReviewType.SDD
        );
        designResponse.setReviewDefects(sddReviewDefects);
        designResponse.setReviewEffort(
                calculateTaskReviewEffort(designTask, schedule)
        );
        designResponse.setDefectDensity(
                calculateReviewDefectMetric(
                        sddReviewDefects,
                        calculateActualUseCaseSize(estimationUseCases, schedule)
                )
        );
        designResponse.setDefectDetectionRate(
                calculateReviewDefectMetric(
                        sddReviewDefects,
                        calculateTaskReviewEffort(designTask, schedule)
                )
        );
      	designResponse.setDefectRate(null);
      	codingResponse.setPlannedDuration(
      	        getCodingTaskDuration(schedule)
      	);
      	Integer actualCodingDuration =
      	        getCodingTasks(schedule)
      	                .stream()
      	                .mapToInt(this::getActualTaskDuration)
      	                .sum();
      	codingResponse.setActualDuration(
      	        actualCodingDuration
      	);
      	codingResponse.setScheduleVariance(
      	        calculateScheduleVariance(
      	                codingResponse.getPlannedDuration(),
      	                codingResponse.getActualDuration()
      	        )
      	);
      	codingResponse.setPlannedEffort(
      	        calculateCodingPlannedEffort(schedule)
      	);
      	codingResponse.setActualEffort(
      	        calculateTaskEffort(
      	                actualCodingDuration,
      	                schedule
      	        )
      	);
      	codingResponse.setCodingEffort(
      	        calculateBreakdownEffort(
      	                schedule,
      	                "Coding")
      	);
      	codingResponse.setCodeReviewEffort(
      	        calculateBreakdownEffort(
      	                schedule,
      	                "Code Review")
      	);
      	// Coding Defect Density = Code Review Defects / Actual Project UCP
      codingResponse.setDefectDensity(
              calculateDefectMetric(
                      codingResponse.getCodeReviewDefects(),
                      calculateActualUseCaseSize(estimationUseCases, schedule)
              )
      );
      // Code Review Detection Rate = Code Review Defects / Code Review Effort
      codingResponse.setCodeReviewDetectionRate(
              calculateDefectMetric(
                      codingResponse.getCodeReviewDefects(),
                      codingResponse.getCodeReviewEffort()
              )
      );
      // Unit Testing Defects are not available yet, so these remain uncalculated.
      codingResponse.setUnitTestingDefects(null);
      codingResponse.setUnitTestingDetectionRate(null);
      // Combined Coding Defect Rate requires Unit Testing Defects; leave it blank.
      codingResponse.setDefectRate(null);
      codingResponse.setUnitTestingEffort(
      	        calculateBreakdownEffort(
      	                schedule,
      	                "Unit Testing")
      	);
      	codingResponse.setProductivity(
      	        calculateProductivity(
      	                analysis.getUcp(),
      	                codingResponse.getActualEffort()
      	        )
      	);
      	codingResponse.setEffortVariance(
      	        calculateEffortVariance(
      	                codingResponse.getPlannedEffort(),
      	                codingResponse.getActualEffort()
      	        )
      	);
      	ProjectScheduleTask sitTask =
      	        getSitTask(schedule);
      	Integer plannedSitDuration =
      	        getTaskBreakdownWorkingDays(sitTask, false);
      	Integer actualSitDuration =
      	        getTaskBreakdownWorkingDays(sitTask, true);
      	sitResponse.setPlannedDuration(
      	        plannedSitDuration
      	);
      	sitResponse.setActualDuration(
      	        actualSitDuration
      	);
      	sitResponse.setScheduleVariance(
      	        calculateScheduleVariance(
      	                sitResponse.getPlannedDuration(),
      	                sitResponse.getActualDuration()
      	        )
      	);
      	sitResponse.setPlannedEffort(
      	        calculateTaskEffort(
      	                plannedSitDuration,
      	                schedule
      	        )
      	);
      	sitResponse.setActualEffort(
      	        calculateTaskEffort(
      	                actualSitDuration,
      	                schedule
      	        )
      	);
      	sitResponse.setEffortVariance(
      	        calculateEffortVariance(
      	                sitResponse.getPlannedEffort(),
      	                sitResponse.getActualEffort()
      	        )
      	);
      	sitResponse.setTestExecutionEffort(
      	        calculateBreakdownEffort(
      	                schedule,
      	                "Testing"
      	        )
      	);
      	populateTestCaseMetrics(opportunityId, sitResponse);
        // SIT Detection Rate = SIT Defects / Test Execution Effort
        sitResponse.setSitDetectionRate(
                calculateDefectMetric(
                        sitResponse.getSitDefects(),
                        sitResponse.getTestExecutionEffort()
                )
        );
      	sitResponse.setTestCaseReviewEffort(
                calculateTaskBreakdownEffort(
                        sitTask,
                        "SIT Review",
                        schedule
                )
        );
        sitResponse.setSitEffort(
      	        calculateSitEffort(schedule)
      	);
      	List<SprintMetricsResponse> sprintMetrics =
      	        calculateSprintMetrics(
      	                schedule,
      	                analysis.getUcp(),
      	                estimationUseCases,
      	                summary,
      	                qualityResponse,
      	                analysisResponse,
      	                designResponse,
      	                codingResponse,
      	                codeReviewDefectCounts,
      	                sitResponse,
      	                otherActivityMetricsResponse
      	        );
      	ProjectMetricsResponse response =
      	        new ProjectMetricsResponse();
      	response.setSummary(summary);
      	response.setQuality(qualityResponse);
      	// Overall / cumulative metrics
      	response.setAnalysis(analysisResponse);
      	response.setDesign(designResponse);
      	response.setCoding(codingResponse);
      	response.setSit(sitResponse);
      	response.setOtherActivity(otherActivityMetricsResponse);
      	// Individual coding sprint metrics
      	response.setSprints(sprintMetrics);
      	return response;
      }
      private double calculatePlannedEffort(
              ProjectSchedule schedule) {
          return schedule.getEstimatedHours();
      }
      private int calculateActualDuration(
              ProjectSchedule schedule) {
          return schedule.getTasks()
                  .stream()
                  .mapToInt(this::getActualTaskDuration)
                  .sum();
      }
      private Double calculatePlannedTotalEffort(ProjectSchedule schedule) {
    if (schedule.getTasks() == null) {
        return 0.0;
    }
    return schedule.getTasks().stream()
            .filter(task -> task.getTaskBreakdowns() != null)
            .flatMap(task -> task.getTaskBreakdowns().stream())
            .mapToDouble(breakdown ->
                    countWorkingDays(
                            breakdown.getPlannedStartDate(),
                            breakdown.getPlannedEndDate()
                    ) * schedule.getWorkingHoursPerDay()
            )
            .sum();
}
private Double calculateActualTotalEffort(ProjectSchedule schedule) {
    if (schedule.getTasks() == null) {
        return 0.0;
    }
    double workingHoursPerDay =
            schedule.getWorkingHoursPerDay() != null
                    ? schedule.getWorkingHoursPerDay()
                    : 8.0;
    return schedule.getTasks().stream()
            .filter(task -> task.getTaskBreakdowns() != null)
            .flatMap(task -> task.getTaskBreakdowns().stream())
            .mapToDouble(breakdown ->
                    countWorkingDays(
                            breakdown.getActualStartDate(),
                            breakdown.getActualEndDate()
                    ) * workingHoursPerDay
            )
            .sum();
}
   /**
    * Counts weekdays inclusively. Saturdays and Sundays are excluded.
    * Missing dates contribute zero because no working-day interval is recorded.
    */
   private int countWorkingDays(LocalDate startDate, LocalDate endDate) {
       if (startDate == null || endDate == null || endDate.isBefore(startDate)) {
           return 0;
       }
       int workingDays = 0;
       LocalDate date = startDate;
       while (!date.isAfter(endDate)) {
           DayOfWeek day = date.getDayOfWeek();
           if (day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY) {
               workingDays++;
           }
           date = date.plusDays(1);
       }
       return workingDays;
   }
   private int calculatePlannedDuration(
              ProjectSchedule schedule) {
          return schedule.getDurationDays();
      }
      private Double calculateSizeVariance(
              Double originalSize,
              Double actualSize) {
          if (originalSize == null || originalSize == 0) {
              return 0.0;
          }
          return ((actualSize - originalSize) * 100)
                  / originalSize;
      }
      private Double calculateEffortVariance(
              Double plannedEffort,
              Double actualEffort) {
          if (plannedEffort == null || plannedEffort == 0) {
              return 0.0;
          }
          return ((actualEffort - plannedEffort) * 100)
                  / plannedEffort;
      }
      private Double calculateScheduleVariance(
              Integer plannedDuration,
              Integer actualDuration) {
          if (plannedDuration == null || plannedDuration == 0) {
              return 0.0;
          }
          return ((actualDuration - plannedDuration) * 100.0)
                  / plannedDuration;
      }
      private Double calculateProductivity(
              Double actualSize,
              Double actualEffort) {
          if (actualEffort == null || actualEffort == 0) {
              return 0.0;
          }
          return actualSize / actualEffort;
      }
      private String normalizeTaskName(String taskName) {
          return taskName == null
                  ? ""
                  : taskName.trim().toLowerCase();
      }
      private ProjectScheduleTask getAnalysisTask(
          ProjectSchedule schedule) {
      return schedule.getTasks()
              .stream()
              .filter(task -> {
                  String taskName =
                          normalizeTaskName(task.getTaskName());
                  return taskName.equals("requirement analysis")
                          || taskName.contains("requirement gathering")
                          || taskName.contains("analysis");
              })
              .findFirst()
              .orElseThrow(() ->
                      new ResourceNotFoundException(
                              "Requirement Analysis task not found"));
}
      /**
       * Returns the inclusive weekday duration across a task's breakdowns.
       * Parent task dates/duration may be empty; breakdown dates are the
       * authoritative schedule values used by Project Metrics.
       */
      private int getTaskBreakdownWorkingDays(
              ProjectScheduleTask task,
              boolean actual) {
          if (task == null || task.getTaskBreakdowns() == null) {
              return 0;
          }
          return task.getTaskBreakdowns().stream()
                  .mapToInt(breakdown -> countWorkingDays(
                          actual
                                  ? breakdown.getActualStartDate()
                                  : breakdown.getPlannedStartDate(),
                          actual
                                  ? breakdown.getActualEndDate()
                                  : breakdown.getPlannedEndDate()
                  ))
                  .sum();
      }
      private Double calculateTaskEffort(
        Integer duration,
        ProjectSchedule schedule) {
    if (duration == null || duration <= 0) {
        return 0.0;
    }
    return duration * 8.0;
}
      private ProjectScheduleTask getDesignTask(
          ProjectSchedule schedule) {
      return schedule.getTasks()
              .stream()
              .filter(task ->
                      normalizeTaskName(task.getTaskName())
                              .equals("solution design"))
              .findFirst()
              .orElseGet(() ->
                      schedule.getTasks()
                              .stream()
                              .filter(task ->
                                      normalizeTaskName(task.getTaskName())
                                              .contains("design"))
                              .findFirst()
                              .orElseThrow(() ->
                                      new ResourceNotFoundException(
                                              "Design task not found")));
}
      private Integer getBreakdownDuration(
              ProjectSchedule schedule,
              String activityName) {
          return schedule.getTasks()
                  .stream()
                  .flatMap(task -> task.getTaskBreakdowns().stream())
                  .filter(b ->
                          b.getActivityName()
                                  .equalsIgnoreCase(activityName))
                  .map(ProjectScheduleTaskBreakdown::getDuration)
                  .reduce(0, Integer::sum);
      }
      private Integer getCodingTaskDuration(
              ProjectSchedule schedule) {
          return schedule.getTasks()
                  .stream()
                  .filter(task ->
                          task.getTaskBreakdowns()
                                  .stream()
                                  .anyMatch(b ->
                                          b.getActivityName()
                                                  .equalsIgnoreCase("Coding")))
                  .map(ProjectScheduleTask::getDuration)
                  .reduce(0, Integer::sum);
      }
      private List<ProjectScheduleTask> getCodingTasks(
              ProjectSchedule schedule) {
          return schedule.getTasks()
                  .stream()
                  .filter(task ->
                          task.getTaskBreakdowns()
                                  .stream()
                                  .anyMatch(b ->
                                          b.getActivityName()
                                                  .equalsIgnoreCase("Coding")))
                  .toList();
      }
      private double calculateSprintRatio(
              ProjectScheduleTask codingTask,
              int totalCodingDuration) {
          if (totalCodingDuration <= 0) {
              return 0.0;
          }
          return (double) getTaskBreakdownWorkingDays(codingTask, false)
                  / totalCodingDuration;
      }
      private Double proportionalValue(
              Double totalValue,
              double ratio) {
          if (totalValue == null) {
              return null;
          }
          return totalValue * ratio;
      }
      private Integer proportionalInteger(
              Integer totalValue,
              double ratio) {
          if (totalValue == null) {
              return null;
          }
          return (int) Math.round(totalValue * ratio);
      }
      private DesignMetricsResponse calculateSprintDesign(
              DesignMetricsResponse overall,
              Double ucp,
              double ratio) {
          DesignMetricsResponse sprint =
                  new DesignMetricsResponse();
          sprint.setPlannedDuration(
                  proportionalDuration(
                          overall.getPlannedDuration(),
                          ratio
                  )
          );
          sprint.setActualDuration(
                  proportionalDuration(
                          overall.getActualDuration(),
                          ratio
                  )
          );
          sprint.setScheduleVariance(
                  calculateScheduleVariance(
                          sprint.getPlannedDuration(),
                          sprint.getActualDuration()
                  )
          );
          sprint.setPlannedEffort(
                  proportionalValue(
                          overall.getPlannedEffort(),
                          ratio
                  )
          );
          sprint.setActualEffort(
                  proportionalValue(
                          overall.getActualEffort(),
                          ratio
                  )
          );
          sprint.setProductivity(
                  calculateProductivity(
                          proportionalValue(ucp, ratio),
                          sprint.getActualEffort()
                  )
          );
          sprint.setEffortVariance(
                  calculateEffortVariance(
                          sprint.getPlannedEffort(),
                          sprint.getActualEffort()
                  )
          );
          sprint.setEffortInAnalysis(
                  proportionalValue(
                          overall.getEffortInAnalysis(),
                          ratio
                  )
          );
          sprint.setReviewDefects(
                  proportionalInteger(
                          overall.getReviewDefects(),
                          ratio
                  )
          );
          sprint.setReviewEffort(
                  proportionalValue(
                          overall.getReviewEffort(),
                          ratio
                  )
          );
          // Sprint Design Defect Density = Sprint Review Defects / Sprint UCP
          sprint.setDefectDensity(
                  calculateDefectMetric(
                          sprint.getReviewDefects(),
                          ucp
                  )
          );
          // Sprint Design Defect Detection Rate = Sprint Review Defects / Sprint Review Effort
          sprint.setDefectDetectionRate(
                  calculateDefectMetric(
                          sprint.getReviewDefects(),
                          sprint.getReviewEffort()
                  )
          );
          sprint.setDefectRate(null);
          return sprint;
      }
      private CodingMetricsResponse calculateSprintCoding(
              ProjectScheduleTask codingTask,
              ProjectSchedule schedule,
              Double ucp,
              Integer codeReviewDefects) {
          CodingMetricsResponse sprint =
                  new CodingMetricsResponse();
          sprint.setCodeReviewDefects(
                  codeReviewDefects == null ? 0 : codeReviewDefects
          );
          int duration =
                  getTaskBreakdownWorkingDays(codingTask, false);
          sprint.setPlannedDuration(duration);
          Integer actualDuration =
                  getTaskBreakdownWorkingDays(codingTask, true);
          sprint.setActualDuration(actualDuration);
          sprint.setScheduleVariance(
                  calculateScheduleVariance(
                          duration,
                          actualDuration
                  )
          );
          Double plannedEffort =
                  calculateTaskEffort(
                          duration,
                          schedule
                  );
          sprint.setPlannedEffort(plannedEffort);
          sprint.setActualEffort(
                  calculateTaskEffort(
                          actualDuration,
                          schedule
                  )
          );
          sprint.setCodingEffort(
                  calculateTaskBreakdownEffort(
                          codingTask,
                          "Coding",
                          schedule
                  )
          );
          sprint.setCodeReviewEffort(
                  calculateTaskBreakdownEffort(
                          codingTask,
                          "Code Review",
                          schedule
                  )
          );
          sprint.setUnitTestingEffort(
                  calculateTaskBreakdownEffort(
                          codingTask,
                          "Unit Testing",
                          schedule
                  )
          );
          // Sprint Coding Defect Density = Sprint Code Review Defects / Sprint UCP
          sprint.setDefectDensity(
                  calculateDefectMetric(
                          sprint.getCodeReviewDefects(),
                          ucp
                  )
          );
          // Sprint Code Review Detection Rate = Sprint Code Review Defects / Sprint Code Review Effort
          sprint.setCodeReviewDetectionRate(
                  calculateDefectMetric(
                          sprint.getCodeReviewDefects(),
                          sprint.getCodeReviewEffort()
                  )
          );
          // Unit Testing Defects are not available yet.
          sprint.setUnitTestingDefects(null);
          sprint.setUnitTestingDetectionRate(null);
          sprint.setDefectRate(null);
          sprint.setProductivity(
                  calculateProductivity(
                          ucp,
                          sprint.getCodingEffort()
                  )
          );
          sprint.setEffortVariance(
                  calculateEffortVariance(
                          sprint.getPlannedEffort(),
                          sprint.getActualEffort()
                  )
          );
          return sprint;
      }
      /**
       * Calculates a defect metric without producing NaN or Infinity.
       * Returns null when the defect count or denominator is unavailable,
       * or when the denominator is zero.
       */
      private Double calculateDefectMetric(Integer defects, Double denominator) {
          if (defects == null || denominator == null || denominator <= 0.0) {
              return null;
          }
          return defects.doubleValue() / denominator;
      }

      private Double calculateReviewDefectMetric(Integer defects, Double denominator) {
          // No findings means zero review defects, even when the denominator is zero.
          if (defects == null || defects == 0) {
              return 0.0;
          }
          return calculateDefectMetric(defects, denominator);
      }

      private Double calculateTaskReviewEffort(
              ProjectScheduleTask task,
              ProjectSchedule schedule) {

          if (task == null || task.getTaskBreakdowns() == null
                  || schedule.getWorkingHoursPerDay() == null) {
              return 0.0;
          }

          return task.getTaskBreakdowns().stream()
                  .filter(b -> b.getActivityName() != null
                          && b.getActivityName().toLowerCase().contains("review"))
                  .mapToDouble(b -> b.getDuration() == null
                          ? 0.0
                          : b.getDuration().doubleValue()
                                  * schedule.getWorkingHoursPerDay())
                  .sum();
      }

      private Double calculateTaskBreakdownEffort(
              ProjectScheduleTask task,
              String activityName,
              ProjectSchedule schedule) {
          Integer duration =
                  task.getTaskBreakdowns()
                          .stream()
                          .filter(b ->
                                  b.getActivityName()
                                          .equalsIgnoreCase(activityName))
                          .map(ProjectScheduleTaskBreakdown::getDuration)
                          .reduce(0, Integer::sum);
          return duration == null || schedule.getWorkingHoursPerDay() == null
                  ? 0.0
                  : duration.doubleValue() * schedule.getWorkingHoursPerDay();
      }
      private SitMetricsResponse calculateSprintSit(
              SitMetricsResponse overall,
              double ratio) {
          SitMetricsResponse sprint =
                  new SitMetricsResponse();
          sprint.setPlannedDuration(
                  proportionalDuration(
                          overall.getPlannedDuration(),
                          ratio
                  )
          );
          sprint.setActualDuration(
                  proportionalDuration(
                          overall.getActualDuration(),
                          ratio
                  )
          );
          sprint.setScheduleVariance(
                  calculateScheduleVariance(
                          sprint.getPlannedDuration(),
                          sprint.getActualDuration()
                  )
          );
          sprint.setPlannedEffort(
                  proportionalValue(
                          overall.getPlannedEffort(),
                          ratio
                  )
          );
          sprint.setActualEffort(
                  proportionalValue(
                          overall.getActualEffort(),
                          ratio
                  )
          );
          sprint.setEffortVariance(
                  calculateEffortVariance(
                          sprint.getPlannedEffort(),
                          sprint.getActualEffort()
                  )
          );
          sprint.setTotalTestConditions(
                  proportionalInteger(
                          overall.getTotalTestConditions(),
                          ratio
                  )
          );
          sprint.setTestCaseWritingEffort(
                  proportionalValue(
                          overall.getTestCaseWritingEffort(),
                          ratio
                  )
          );
          sprint.setTestCaseReviewDefects(
                  proportionalInteger(
                          overall.getTestCaseReviewDefects(),
                          ratio
                  )
          );
          sprint.setTestCaseReviewEffort(
                  proportionalValue(
                          overall.getTestCaseReviewEffort(),
                          ratio
                  )
          );
          sprint.setTestExecutionEffort(
                  proportionalValue(
                          overall.getTestExecutionEffort(),
                          ratio
                  )
          );
          sprint.setTestCaseReviewDetectionRate(
                  overall.getTestCaseReviewDetectionRate()
          );
          sprint.setSitDefects(
                  proportionalInteger(
                          overall.getSitDefects(),
                          ratio
                  )
          );
          sprint.setSitEffort(
                  proportionalValue(
                          overall.getSitEffort(),
                          ratio
                  )
          );
          // Sprint SIT Detection Rate = Sprint SIT Defects / Sprint Test Execution Effort
          sprint.setSitDetectionRate(
                  calculateDefectMetric(
                          sprint.getSitDefects(),
                          sprint.getTestExecutionEffort()
                  )
          );
          return sprint;
      }
      private OtherActivityMetricsResponse calculateSprintOtherActivity(
              OtherActivityMetricsResponse overall,
              double ratio) {
          OtherActivityMetricsResponse sprint =
                  new OtherActivityMetricsResponse();
          sprint.setActualTotal(
                  proportionalValue(
                          overall.getActualTotal(),
                          ratio
                  )
          );
          sprint.setActualProjectManagement(
                  proportionalValue(
                          overall.getActualProjectManagement(),
                          ratio
                  )
          );
          sprint.setActualSupportGroup(
                  proportionalValue(
                          overall.getActualSupportGroup(),
                          ratio
                  )
          );
          sprint.setActualOthers(
                  proportionalValue(
                          overall.getActualOthers(),
                          ratio
                  )
          );
          sprint.setPlannedTotal(
                  proportionalValue(
                          overall.getPlannedTotal(),
                          ratio
                  )
          );
          sprint.setPlannedProjectManagement(
                  proportionalValue(
                          overall.getPlannedProjectManagement(),
                          ratio
                  )
          );
          sprint.setPlannedSupportGroup(
                  proportionalValue(
                          overall.getPlannedSupportGroup(),
                          ratio
                  )
          );
          sprint.setPlannedOthers(
                  proportionalValue(
                          overall.getPlannedOthers(),
                          ratio
                  )
          );
          return sprint;
      }
      private Integer proportionalDuration(
              Integer totalDuration,
              double ratio) {
          if (totalDuration == null) {
              return 0;
          }
          return (int) Math.round(
                  totalDuration * ratio
          );
      }
      private SummaryMetricsResponse calculateSprintSummary(
              SummaryMetricsResponse overall,
              Double originalSprintUcp,
              Double actualSprintUcp,
              ProjectScheduleTask codingTask,
              ProjectSchedule schedule) {
          SummaryMetricsResponse sprint =
                  new SummaryMetricsResponse();
          // =========================
          // BASIC INFORMATION
          // =========================
          sprint.setProjectName(
                  overall.getProjectName()
          );
          sprint.setReleaseNo(
                  overall.getReleaseNo()
          );
          // =========================
          // SIZE
          // =========================
          sprint.setOriginalSize(
                  originalSprintUcp
          );
          sprint.setActualSize(actualSprintUcp);
          sprint.setSizeVariance(
                  calculateSizeVariance(
                          sprint.getOriginalSize(),
                          sprint.getActualSize()
                  )
          );
          // =========================
          // EFFORT
          // =========================
          int plannedSprintDuration =
                  getTaskBreakdownWorkingDays(codingTask, false);
          int actualSprintDuration =
                  getTaskBreakdownWorkingDays(codingTask, true);
          double plannedSprintEffort =
                  calculateTaskEffort(plannedSprintDuration, schedule);
          double actualSprintEffort =
                  calculateTaskEffort(actualSprintDuration, schedule);
          sprint.setTotalPlannedEffortWithoutPm(plannedSprintEffort);
          sprint.setTotalPlannedEffort(plannedSprintEffort);
          sprint.setTotalActualEffortWithoutPm(actualSprintEffort);
          sprint.setTotalActualEffort(actualSprintEffort);
          sprint.setEffortVariance(
                  calculateEffortVariance(
                          sprint.getTotalPlannedEffort(),
                          sprint.getTotalActualEffort()
                  )
          );
          // =========================
          // DURATION
          // =========================
          sprint.setPlannedDuration(plannedSprintDuration);
          sprint.setActualDuration(actualSprintDuration);
          sprint.setScheduleVariance(
                  calculateScheduleVariance(
                          sprint.getPlannedDuration(),
                          sprint.getActualDuration()
                  )
          );
          // =========================
          // PRODUCTIVITY
          // =========================
          sprint.setActualOverallProductivity(
                  calculateProductivity(
                          sprint.getActualSize(),
                          sprint.getTotalActualEffort()
                  )
          );
          // =========================
          // EFFECTIVENESS
          // =========================
          sprint.setReviewEffectiveness(
                  overall.getReviewEffectiveness()
          );
          sprint.setTestingEffectiveness(
                  overall.getTestingEffectiveness()
          );
          return sprint;
      }
      private QualityMetricsResponse calculateSprintQuality(
              QualityMetricsResponse overall,
              double ratio) {
          QualityMetricsResponse sprint =
                  new QualityMetricsResponse();
          // =========================
          // DEFECT DENSITY
          // =========================
          sprint.setAveragePreDeliveryDefectDensity(
                  overall.getAveragePreDeliveryDefectDensity()
          );
          // =========================
          // UAT DEFECTS
          // =========================
          sprint.setUatDefects(
                  proportionalInteger(
                          overall.getUatDefects(),
                          ratio
                  )
          );
          // =========================
          // POST DELIVERY DEFECT DENSITY
          // =========================
          sprint.setPostDeliveryDefectDensity(
                  overall.getPostDeliveryDefectDensity()
          );
          // =========================
          // OVERALL DEFECT DENSITY
          // =========================
          sprint.setOverallDefectDensity(
                  overall.getOverallDefectDensity()
          );
          // =========================
          // UAT EFFORT
          // =========================
          sprint.setPlannedUatEffort(
                  proportionalValue(
                          overall.getPlannedUatEffort(),
                          ratio
                  )
          );
          sprint.setActualUatEffort(
                  proportionalValue(
                          overall.getActualUatEffort(),
                          ratio
                  )
          );
          // =========================
          // DEFECT RATE
          // =========================
          sprint.setOverallDefectRate(
                  overall.getOverallDefectRate()
          );
          sprint.setDefectRemovalEfficiency(
                  overall.getDefectRemovalEfficiency()
          );
          return sprint;
      }
      private List<SprintMetricsResponse> calculateSprintMetrics(
              ProjectSchedule schedule,
              Double analysisUcp,
              List<EstimationUseCase> estimationUseCases,
              SummaryMetricsResponse overallSummary,
              QualityMetricsResponse overallQuality,
              AnalysisMetricsResponse overallAnalysis,
              DesignMetricsResponse overallDesign,
              CodingMetricsResponse overallCoding,
              List<Integer> codeReviewDefectCounts,
              SitMetricsResponse overallSit,
              OtherActivityMetricsResponse overallOther) {
          List<ProjectScheduleTask> codingTasks =
                  getCodingTasks(schedule);
          List<SprintMetricsResponse> sprints =
                  new ArrayList<>();
          if (codingTasks.isEmpty()) {
              return sprints;
          }
          int totalCodingDuration = codingTasks.stream()
                  .mapToInt(task -> getTaskBreakdownWorkingDays(task, false))
                  .sum();
          Set<String> assignedUseCaseNames = new HashSet<>();
          for (int i = 0; i < codingTasks.size(); i++) {
              ProjectScheduleTask codingTask =
                      codingTasks.get(i);
              double ratio =
                      calculateSprintRatio(
                              codingTask,
                              totalCodingDuration
                      );
              Double originalSprintUcp = calculateTaskUseCaseUcp(
                      codingTask,
                      estimationUseCases,
                      assignedUseCaseNames
              );
              Double actualSprintUcp = isCodingTaskCompleted(codingTask)
                      ? originalSprintUcp
                      : 0.0;
              SprintMetricsResponse sprint =
                      new SprintMetricsResponse();
              sprint.setSprintNumber(i + 1);
              sprint.setTaskName(
                      codingTask.getTaskName()
              );
           // =========================
           // SUMMARY
           // =========================
              sprint.setSummary(
                      calculateSprintSummary(
                              overallSummary,
                              originalSprintUcp,
                              actualSprintUcp,
                              codingTask,
                              schedule
                      )
              );
           // =========================
           // QUALITY / UAT
           // =========================
           sprint.setQuality(
                   calculateSprintQuality(
                           overallQuality,
                           ratio
                   )
           );
              sprint.setAnalysis(
                      calculateSprintAnalysis(
                              overallAnalysis,
                              actualSprintUcp,
                              ratio
                      )
              );
              sprint.setDesign(
                      calculateSprintDesign(
                              overallDesign,
                              actualSprintUcp,
                              ratio
                      )
              );
              sprint.setCoding(
                      calculateSprintCoding(
                              codingTask,
                              schedule,
                              actualSprintUcp,
                              i < codeReviewDefectCounts.size()
                                      ? codeReviewDefectCounts.get(i)
                                      : 0
                      )
              );
              sprint.setSit(
                      calculateSprintSit(
                              overallSit,
                              ratio
                      )
              );
              sprint.setOtherActivity(
                      calculateSprintOtherActivity(
                              overallOther,
                              ratio
                      )
              );
              sprints.add(sprint);
          }
          return sprints;
      }
      private AnalysisMetricsResponse calculateSprintAnalysis(
              AnalysisMetricsResponse overall,
              Double ucp,
              double ratio) {
          AnalysisMetricsResponse sprint =
                  new AnalysisMetricsResponse();
          sprint.setPlannedDuration(
                  proportionalDuration(
                          overall.getPlannedDuration(),
                          ratio
                  )
          );
          sprint.setActualDuration(
                  proportionalDuration(
                          overall.getActualDuration(),
                          ratio
                  )
          );
          sprint.setScheduleVariance(
                  calculateScheduleVariance(
                          sprint.getPlannedDuration(),
                          sprint.getActualDuration()
                  )
          );
          sprint.setPlannedEffort(
                  proportionalValue(
                          overall.getPlannedEffort(),
                          ratio
                  )
          );
          sprint.setActualEffort(
                  proportionalValue(
                          overall.getActualEffort(),
                          ratio
                  )
          );
          sprint.setProductivity(
                  calculateProductivity(
                          proportionalValue(ucp, ratio),
                          sprint.getActualEffort()
                  )
          );
          sprint.setEffortVariance(
                  calculateEffortVariance(
                          sprint.getPlannedEffort(),
                          sprint.getActualEffort()
                  )
          );
          sprint.setEffortInAnalysis(
                  proportionalValue(
                          overall.getEffortInAnalysis(),
                          ratio
                  )
          );
          sprint.setReviewDefects(
                  proportionalInteger(
                          overall.getReviewDefects(),
                          ratio
                  )
          );
          sprint.setReviewEffort(
                  proportionalValue(
                          overall.getReviewEffort(),
                          ratio
                  )
          );
          // Sprint Analysis Defect Density = Sprint Review Defects / Sprint UCP
          sprint.setDefectDensity(
                  calculateDefectMetric(
                          sprint.getReviewDefects(),
                          ucp
                  )
          );
          // Sprint Analysis Defect Detection Rate = Sprint Review Defects / Sprint Review Effort
          sprint.setDefectDetectionRate(
                  calculateDefectMetric(
                          sprint.getReviewDefects(),
                          sprint.getReviewEffort()
                  )
          );
          sprint.setDefectRate(null);
          return sprint;
      }
      private Double calculateCodingPlannedEffort(
              ProjectSchedule schedule) {
          return schedule.getTasks()
                  .stream()
                  .filter(task ->
                          task.getTaskBreakdowns()
                                  .stream()
                                  .anyMatch(b ->
                                          b.getActivityName()
                                                  .equalsIgnoreCase("Coding")))
                  .mapToDouble(task ->
                          calculateTaskEffort(
                                  task.getDuration(),
                                  schedule))
                  .sum();
      }
      private Double calculateBreakdownEffort(
              ProjectSchedule schedule,
              String activityName) {
          Integer duration = getBreakdownDuration(schedule, activityName);
          Double workingHoursPerDay = 8.0;
          if (duration == null || workingHoursPerDay == null) {
              return 0.0;
          }
          return duration.doubleValue() * workingHoursPerDay;
      }
      private ProjectScheduleTask getSitTask(
          ProjectSchedule schedule) {
      return schedule.getTasks()
              .stream()
              .filter(task -> {
                  String taskName =
                          normalizeTaskName(task.getTaskName());
                  return taskName.contains("system integration testing")
                  		|| taskName.contains("integration testing")
                          || taskName.equals("sit");
              })
              .findFirst()
              .orElseThrow(() ->
                      new ResourceNotFoundException(
                              "System Integration Testing task not found"));
}
      private Double calculateSitEffort(
              ProjectSchedule schedule) {
          return calculateBreakdownEffort(schedule, "Testing")
                  + calculateBreakdownEffort(schedule, "Debugging");
      }
      private ProjectScheduleTask getUatTask(
              ProjectSchedule schedule) {
          return schedule.getTasks()
                  .stream()
                  .filter(task -> {
                      String taskName =
                              task.getTaskName() == null
                                      ? ""
                                      : task.getTaskName()
                                              .trim()
                                              .toLowerCase();
                      return taskName.contains("user acceptance testing")
                              || taskName.equals("uat")
                              || taskName.contains("user acceptance test")
                              || taskName.contains("accepance testing");
                  })
                  .findFirst()
                  .orElseThrow(() ->
                          new ResourceNotFoundException(
                                  "User Acceptance Testing task not found"));
      }
      private Integer getActualTaskDuration(
              ProjectScheduleTask task) {
          if (task.getActualStartDate() == null
                  || task.getActualEndDate() == null) {
              return task.getDuration();
          }
          return (int) (
                  java.time.temporal.ChronoUnit.DAYS.between(
                          task.getActualStartDate(),
                          task.getActualEndDate()
                  ) + 1
          );
      }
      private boolean isPrimaryActivity(String taskName) {
      String normalizedName = normalizeTaskName(taskName);
      return normalizedName.contains("requirement analysis")
              || normalizedName.contains("requirement gathering")
              || normalizedName.contains("analysis")
              || normalizedName.contains("design")
              || normalizedName.contains("coding")
              || normalizedName.contains("development")
              || normalizedName.contains("system integration testing")
              || normalizedName.contains("itegrtion testing")
              || normalizedName.equals("sit")
              || normalizedName.contains("user acceptance testing")
              || normalizedName.contains("acceptance testing")
              || normalizedName.equals("uat");
}
      private OtherActivityMetricsResponse calculateOtherActivity(
              ProjectSchedule schedule) {
          double plannedProjectManagement = 0.0;
          double plannedSupportGroup = 0.0;
          double plannedOthers = 0.0;
          double actualProjectManagement = 0.0;
          double actualSupportGroup = 0.0;
          double actualOthers = 0.0;
          for (ProjectScheduleTask task : schedule.getTasks()) {
              String taskName =
                      task.getTaskName() == null
                              ? ""
                              : task.getTaskName().trim().toLowerCase();
              /*
               * These are already represented by their own
               * metrics and must NOT be counted as Other Activity.
               */
              if (isPrimaryActivity(taskName)) {
                  continue;
              }
              double plannedEffort =
                      calculateTaskEffort(
                              task.getDuration(),
                              schedule
                      );
              double actualEffort =
                      calculateTaskEffort(
                              getActualTaskDuration(task),
                              schedule
                      );
              if (taskName.contains("project management")
                      || taskName.equals("pm")) {
                  plannedProjectManagement += plannedEffort;
                  actualProjectManagement += actualEffort;
              } else if (taskName.contains("support group")
                      || taskName.contains("support")) {
                  plannedSupportGroup += plannedEffort;
                  actualSupportGroup += actualEffort;
              } else {
                  plannedOthers += plannedEffort;
                  actualOthers += actualEffort;
              }
          }
          OtherActivityMetricsResponse response =
                  new OtherActivityMetricsResponse();
          response.setPlannedProjectManagement(
                  plannedProjectManagement
          );
          response.setPlannedSupportGroup(
                  plannedSupportGroup
          );
          response.setPlannedOthers(
                  plannedOthers
          );
          response.setPlannedTotal(
                  plannedProjectManagement
                          + plannedSupportGroup
                          + plannedOthers
          );
          response.setActualProjectManagement(
                  actualProjectManagement
          );
          response.setActualSupportGroup(
                  actualSupportGroup
          );
          response.setActualOthers(
                  actualOthers
          );
          response.setActualTotal(
                  actualProjectManagement
                          + actualSupportGroup
                          + actualOthers
          );
          return response;
      }
      private void populateTestCaseMetrics(
              Long opportunityId,
              SitMetricsResponse sitResponse) {
          List<TestCase> testCases =
                  testCaseRepository.findByOpportunityId(opportunityId);
          int totalTestConditions = 0;
          int failedTestStepCount = 0;
          for (TestCase testCase : testCases) {
              if (testCase.getTestCaseScenario() != null) {
                  for (TestCaseScenario scenario :
                          testCase.getTestCaseScenario()) {
                      if (scenario.getTestCondition() != null
                              && !scenario.getTestCondition().isBlank()) {
                          totalTestConditions++;
                      }
                  }
              }
              if (testCase.getSteps() == null) {
                  continue;
              }
              for (TestCaseStep step : testCase.getSteps()) {
                  // Every failed test step contributes exactly one
                  // Test Case Review Defect, regardless of whether
                  // multiple failed steps share the same Defect ID.
                  if (step.getPassFail() != null
                          && "FAIL".equalsIgnoreCase(
                                  step.getPassFail().trim())) {
                      failedTestStepCount++;
                  }
              }
          }
          sitResponse.setTotalTestConditions(totalTestConditions);
          // Test Case Review Defects remains based on the failed-step rule
          // agreed for the review metric.
          sitResponse.setTestCaseReviewDefects(failedTestStepCount);
          // SIT Defects must also count each failed test step individually.
          // Do not use distinct Defect IDs here: multiple failed steps count
          // as separate testing defects, even when they share an ID or have
          // no Defect ID entered.
          sitResponse.setSitDefects(failedTestStepCount);
      }
      /**
       * Returns the number of findings from the latest SRS or SDD review.
       *
       * Returns zero when the review has not been created or findings are not available.
       */
      private Integer getReviewDefectCount(
              Long opportunityId,
              DocumentReviewType documentType) {
          DocumentReview review = documentReviewRepository
                  .findByOpportunityIdAndDocumentType(
                          opportunityId,
                          documentType
                  )
                  .orElse(null);
          // Review has not been created yet.
          if (review == null) {
              return 0;
          }
          // Review findings have not been generated yet.
          if (review.getFindingsData() == null
                  || review.getFindingsData().isBlank()) {
              return 0;
          }
          try {
              List<ReviewFindingDto> findings =
                      objectMapper.readValue(
                              review.getFindingsData(),
                              new TypeReference<List<ReviewFindingDto>>() {}
                      );
              return findings == null ? 0 : findings.size();
          } catch (Exception e) {
              throw new IllegalStateException(
                      "Unable to read " + documentType
                              + " review findings for opportunity "
                              + opportunityId,
                      e
              );
          }
      }
private String normalizeUseCaseName(String name) {
      return name == null
              ? ""
              : name.trim()
                      .toLowerCase()
                      .replaceAll("[^a-z0-9]", "");
}
private Double calculateTotalUseCaseUcp(List<EstimationUseCase> useCases) {
      if (useCases == null || useCases.isEmpty()) {
          return 0.0;
      }
      return useCases.stream()
              .mapToDouble(useCase ->
                      useCase.getUcp() == null ? 0.0 : useCase.getUcp()
              )
              .sum();
}
private Double calculateTaskUseCaseUcp(
          ProjectScheduleTask task,
          List<EstimationUseCase> useCases,
          Set<String> alreadyAssignedUseCaseNames) {
      if (task == null || task.getTaskName() == null
              || useCases == null || useCases.isEmpty()) {
          return 0.0;
      }
      Set<String> taskUseCaseNames = new HashSet<>();
      for (String name : task.getTaskName().split(",")) {
          String normalized = normalizeUseCaseName(name);
          if (!normalized.isBlank()) {
              taskUseCaseNames.add(normalized);
          }
      }
      return useCases.stream()
              .filter(useCase -> {
                  String normalizedName = normalizeUseCaseName(useCase.getUseCaseName());
                  return taskUseCaseNames.contains(normalizedName)
                          && !alreadyAssignedUseCaseNames.contains(normalizedName);
              })
              .mapToDouble(useCase -> {
                  String normalizedName = normalizeUseCaseName(useCase.getUseCaseName());
                  alreadyAssignedUseCaseNames.add(normalizedName);
                  return useCase.getUcp() == null ? 0.0 : useCase.getUcp();
              })
              .sum();
}
private boolean isCodingTaskCompleted(ProjectScheduleTask task) {
      if (task == null) {
          return false;
      }
      List<ProjectScheduleTaskBreakdown> breakdowns =
              task.getTaskBreakdowns();
      if (breakdowns == null || breakdowns.isEmpty()) {
          return "Completed".equalsIgnoreCase(
                  task.getStatus() == null
                          ? ""
                          : task.getStatus().trim()
          );
      }
      return breakdowns.stream().allMatch(breakdown ->
              "Completed".equalsIgnoreCase(
                      breakdown.getStatus() == null
                              ? ""
                              : breakdown.getStatus().trim()
              )
      );
}
private Double calculateActualUseCaseSize(
          List<EstimationUseCase> useCases,
          ProjectSchedule schedule) {
      if (useCases == null || useCases.isEmpty()
              || schedule == null || schedule.getTasks() == null) {
          return 0.0;
      }
      Set<String> countedUseCaseNames = new HashSet<>();
      double actualUcp = 0.0;
      for (ProjectScheduleTask task : getCodingTasks(schedule)) {
          Double taskUcp = calculateTaskUseCaseUcp(
                  task,
                  useCases,
                  countedUseCaseNames
          );
          if (isCodingTaskCompleted(task)) {
              actualUcp += taskUcp;
          }
      }
      return actualUcp;
}
}
