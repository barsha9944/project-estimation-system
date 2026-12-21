package com.projectestimation.backend.projectschedule.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.projectestimation.backend.auth.model.User;
import com.projectestimation.backend.common.exception.ProjectScheduleFailedException;
import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.common.storage.GeneratedDocumentCapture;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.estimation.model.EstimationActor;
import com.projectestimation.backend.estimation.model.EstimationAnalysis;
import com.projectestimation.backend.estimation.model.EstimationUseCase;
import com.projectestimation.backend.estimation.repository.EstimationActorRepository;
import com.projectestimation.backend.estimation.repository.EstimationAnalysisRepository;
import com.projectestimation.backend.estimation.repository.EstimationUseCaseRepository;
import com.projectestimation.backend.mom.model.Mom;
import com.projectestimation.backend.mom.repository.MomRepository;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.projectmetrics.model.ProjectMetrics;
import com.projectestimation.backend.projectmetrics.repository.ProjectMetricsRepository;
import com.projectestimation.backend.projectmetrics.repository.ProjectMetricsSprintRepository;
import com.projectestimation.backend.projectschedule.ai.AiProjectScheduleResult;
import com.projectestimation.backend.projectschedule.ai.GeminiProjectScheduleOrchestrator;
import com.projectestimation.backend.projectschedule.dto.GenerateProjectScheduleRequest;
import com.projectestimation.backend.projectschedule.dto.ProjectScheduleResponse;
import com.projectestimation.backend.projectschedule.dto.ProjectScheduleTaskResponse;
import com.projectestimation.backend.projectschedule.dto.RecalculateProjectScheduleRequest;
import com.projectestimation.backend.projectschedule.dto.SaveProjectScheduleRequest;
import com.projectestimation.backend.projectschedule.dto.SaveProjectScheduleTaskRequest;
import com.projectestimation.backend.projectschedule.dto.SaveTaskBreakdownRequest;
import com.projectestimation.backend.projectschedule.dto.TaskBreakdownResponse;
import com.projectestimation.backend.projectschedule.excel.ProjectScheduleExcelExporter;
import com.projectestimation.backend.projectschedule.excel.ProjectScheduleExcelParser;
import com.projectestimation.backend.projectschedule.model.ProjectSchedule;
import com.projectestimation.backend.projectschedule.model.ProjectScheduleTask;
import com.projectestimation.backend.projectschedule.model.ProjectScheduleTaskBreakdown;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleRepository;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleTaskBreakdownRepository;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleTaskRepository;
import com.projectestimation.backend.proposal.repository.ProposalRepository;
import com.projectestimation.backend.psr.dto.PsrResponse;
import com.projectestimation.backend.psr.model.ProjectStatusReport;
import com.projectestimation.backend.psr.repository.ProjectStatusReportRepository;
import com.projectestimation.backend.psr.service.PsrPeriod;
import com.projectestimation.backend.psr.service.PsrPeriodCalculator;
import com.projectestimation.backend.psr.service.PsrService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ProjectScheduleService {
	private static final Logger log = LogManager.getLogger(ProjectScheduleService.class);
	private static final String SCHEDULE_FOLDER = "Baseline/PMP";
	private static final String TEMP_SCHEDULE_FILENAME = "project_schedule_temp.xlsx";
	private static final String PENDING_SCHEDULE_FILENAME = "project_schedule_pending.xlsx";

	private final OpportunityRepository opportunityRepository;

	private final EstimationAnalysisRepository estimationAnalysisRepository;

	private final EstimationActorRepository estimationActorRepository;

	private final EstimationUseCaseRepository estimationUseCaseRepository;

	private final ProposalRepository proposalRepository;

	private final GeminiProjectScheduleOrchestrator orchestrator;

	private final ProjectScheduleRepository projectScheduleRepository;

	private final ProjectScheduleTaskRepository projectScheduleTaskRepository;

	private final ProjectScheduleExcelExporter projectScheduleExcelExporter;

	private final ProjectScheduleCalculator projectScheduleCalculator;

	private final ProjectMetricsRepository projectMetricsRepository;

	private final ProjectMetricsSprintRepository projectMetricsSprintRepository;

	private final ProjectStatusReportRepository projectStatusReportRepository;

	private final ProjectScheduleTaskBreakdownRepository projectScheduleTaskBreakdownRepository;
	
	private final MomRepository momRepository;

	private final PsrService psrService;

	private final PsrPeriodCalculator psrPeriodCalculator;
	
	private final OpportunityDocumentStorageService documentStorageService;
	private final ProjectScheduleExcelParser projectScheduleExcelParser;
	private final ApplicationEventPublisher applicationEventPublisher;
	private final TransactionTemplate transactionTemplate;

	@Transactional(readOnly = true)
	public ProjectScheduleResponse generateProjectSchedule(

			Long opportunityId,

			GenerateProjectScheduleRequest request,

			User user) {
		Opportunity opportunity = opportunityRepository.findById(opportunityId)
				.orElseThrow(() -> new ResourceNotFoundException("Opportunity not found."));

		EstimationAnalysis analysis = estimationAnalysisRepository.findByOpportunityId(opportunityId)
				.orElseThrow(() -> new ResourceNotFoundException("Estimation Analysis not found."));

		List<EstimationActor> actors = estimationActorRepository.findByEstimationAnalysisId(analysis.getId());

		List<EstimationUseCase> useCases = estimationUseCaseRepository.findByEstimationAnalysisId(analysis.getId());

		String actorText = actors.stream().map(actor -> actor.getActorName() + " (" + actor.getActorType() + ")")
				.collect(Collectors.joining("\n"));

		String useCaseText = useCases.stream()
				.map(useCase -> useCase.getUseCaseName() + " (" + useCase.getComplexity() + ")")
				.collect(Collectors.joining("\n"));

		LocalDate projectStartDate = request.getProjectStartDate();
		LocalDate projectEndDate = request.getProjectEndDate();

		if (projectStartDate == null || projectEndDate == null) {
		    throw new IllegalArgumentException(
		            "Project start date and end date are required."
		    );
		}

		if (projectStartDate.isAfter(projectEndDate)) {
		    throw new IllegalArgumentException(
		            "Project start date cannot be after project end date."
		    );
		}

		if (isWeekend(projectStartDate) || isWeekend(projectEndDate)) {
		    throw new IllegalArgumentException(
		            "Project start date and end date must be working days."
		    );
		}
		
		if (request.getEstimatedHours() == null
		        || request.getEstimatedHours() <= 0) {
		    throw new IllegalArgumentException(
		            "Valid estimation effort is required to generate the schedule."
		    );
		}

		int durationDays = 0;

		LocalDate currentDate = projectStartDate;

		while (!currentDate.isAfter(projectEndDate)) {
		    if (!isWeekend(currentDate)) {
		        durationDays++;
		    }
		    currentDate = currentDate.plusDays(1);
		}

		System.out.println("Fixed project duration: " + durationDays);

		AiProjectScheduleResult result;
		try {
			result = orchestrator.generate(opportunity, analysis, actorText, useCaseText,
					projectStartDate.toString(), projectEndDate.toString(), request.getTeamSize(), request.getWorkingDaysPerWeek(),
					request.getWorkingHoursPerDay(), request.getBufferPercentage(), durationDays,
					request.getEstimatedHours(), request.getSprintCount());
		} catch (Exception ex) {
			throw new ProjectScheduleFailedException("Failed to generate project schedule", ex);
		}


ProjectScheduleResponse response = result.schedule();
normalizeGeneratedDates(response);

//Every regenerated schedule must start with fresh progress.
response.setCompletedTasks(0);

if (response.getTasks() != null) {
 response.getTasks().forEach(task -> {
     task.setStatus("Not Started");

     if (task.getTaskBreakdowns() != null) {
    	    task.getTaskBreakdowns().forEach(breakdown -> {

    	        breakdown.setStatus("Not Started");
    	        breakdown.setProgress(0);

    	        // Initialize actual allocation from Gemini's recommendation.
    	        breakdown.setActualResourceCount(
    	            breakdown.getPlannedResourceCount()
    	        );

    	        // Default working capacity: 8 hours per resource.
    	        if (breakdown.getPlannedResourceCount() != null) {
    	            breakdown.setActualHoursPerDay(
    	                breakdown.getPlannedResourceCount()
    	                    .multiply(BigDecimal.valueOf(8))
    	            );
    	        }
    	    });
    	}
 });
}

response.setDurationDays(durationDays);
response.setProjectStartDate(projectStartDate);
response.setProjectEndDate(projectEndDate);
response.setEstimatedHours(request.getEstimatedHours());

// Set the generation parameters in the response.
response.setBufferPercentage(request.getBufferPercentage());
response.setTeamSize(request.getTeamSize());
response.setWorkingDaysPerWeek(request.getWorkingDaysPerWeek());
response.setWorkingHoursPerDays(request.getWorkingHoursPerDay());

// Generate and save the pending Excel without overwriting the final saved schedule.
try {

    SaveProjectScheduleRequest excelRequest =
            convertToSaveProjectScheduleRequest(response);

    byte[] excelBytes =
            projectScheduleExcelExporter.export(excelRequest, opportunityId);

    savePendingScheduleExcel(opportunityId, opportunity.getOpportunityName(), excelBytes);

    log.info(
            "Generated pending Project Schedule saved for opportunity {}",
            opportunityId
    );

} catch (Exception e) {

    throw new ProjectScheduleFailedException(
            "Failed to save generated pending Project Schedule Excel.",
            e
    );
}

return response;

	}

	public void saveProjectSchedule(

			Long opportunityId,

			SaveProjectScheduleRequest request,

			User user

	) {

		List<String> filesToBackupAfterCommit = new ArrayList<>();
		ScheduleExcelPromotion excelPromotion = new ScheduleExcelPromotion();

		try {
			Opportunity opportunity = opportunityRepository.findById(opportunityId)
					.orElseThrow(() -> new ResourceNotFoundException("Opportunity not found."));
			byte[] excelBytes = projectScheduleExcelExporter.export(request, opportunityId);
			promotePendingScheduleExcel(opportunityId, opportunity.getOpportunityName(), excelBytes,
					request.isGeneratedSchedulePending(), excelPromotion);
		} catch (Exception ex) {
			restoreScheduleExcelAfterFailure(excelPromotion, ex);
			log.error("Failed finalizing Project Schedule Excel before database save for opportunity {}: {}", opportunityId, ex.getMessage(), ex);
			throw new ProjectScheduleFailedException("Failed to finalize Project Schedule Excel file.", ex);
		}

		try {
			transactionTemplate.execute(status -> {
			ProjectSchedule schedule = projectScheduleRepository.findByOpportunityId(opportunityId).orElse(null);
			boolean replacingGeneratedSchedule = schedule != null && excelPromotion.hadPending;

			Set<Integer> affectedPsrVersions = determineAffectedPsrVersions(request, schedule);

			if (schedule == null) {
				schedule = new ProjectSchedule();
			}

			Opportunity opportunity = opportunityRepository.findById(opportunityId)
					.orElseThrow(() -> new ResourceNotFoundException("Opportunity not found."));

			EstimationAnalysis analysis = estimationAnalysisRepository.findByOpportunityId(opportunityId)
					.orElseThrow(() -> new ResourceNotFoundException("Estimation analysis not found."));

			schedule.setOpportunity(opportunity);
			schedule.setEstimationAnalysis(analysis);
			schedule.setSavedBy(user);
			schedule.setProjectStartDate(request.getProjectStartDate());
			schedule.setProjectEndDate(request.getProjectEndDate());
			schedule.setTeamSize(request.getTeamSize());
			schedule.setWorkingDaysPerWeek(request.getWorkingDaysPerWeek());
			schedule.setWorkingHoursPerDay(request.getWorkingHoursPerDay());
			schedule.setBufferPercentage(request.getBufferPercentage());
			schedule.setDurationDays(request.getDurationDays());
			schedule.setTotalTasks(request.getTotalTasks());
			schedule.setCompletedTasks(request.getCompletedTasks());
			schedule.setCriticalTasks(request.getCriticalTasks());
			schedule.setEstimatedHours(request.getEstimatedHours());

			schedule = projectScheduleRepository.save(schedule);

			List<ProjectScheduleTask> existingTasks = schedule.getTasks();
			if (replacingGeneratedSchedule) {
				// A newly generated replacement invalidates schedule-derived snapshots.
				deleteExistingProjectMetrics(opportunityId);
				filesToBackupAfterCommit.addAll(deleteExistingPsrAndMomRecords(opportunityId));
				projectScheduleRepository.flush();
				if (existingTasks != null) existingTasks.clear();
			}

			if (existingTasks == null) {
				existingTasks = new ArrayList<>();
				schedule.setTasks(existingTasks);
			}

			Map<Long, ProjectScheduleTask> existingTasksById = new HashMap<>();
			Map<String, ProjectScheduleTask> existingTasksByName = new HashMap<>();
			if (!replacingGeneratedSchedule) {
				for (ProjectScheduleTask existingTask : existingTasks) {
					if (existingTask.getId() != null) existingTasksById.put(existingTask.getId(), existingTask);
					if (existingTask.getTaskName() != null) existingTasksByName.putIfAbsent(existingTask.getTaskName().trim().toLowerCase(), existingTask);
				}
			}

			Set<Long> retainedTaskIds = new HashSet<>();
			Set<String> processedTaskNames = new HashSet<>();

			for (SaveProjectScheduleTaskRequest taskRequest : request.getTasks()) {

				if (taskRequest.getTaskName() == null || taskRequest.getTaskName().isBlank()) {
					continue;
				}

				String taskName = taskRequest.getTaskName().trim();
				String nameKey = taskName.toLowerCase();

				if (!processedTaskNames.add(nameKey)) {
					log.warn("Duplicate task '{}' skipped.", taskName);
					continue;
				}

				ProjectScheduleTask task = null;
				if (!replacingGeneratedSchedule && taskRequest.getId() != null) {
				task = existingTasksById.get(taskRequest.getId());
				}
				if (task == null && !replacingGeneratedSchedule) {
				task = existingTasksByName.get(nameKey);
				}
				if (task == null) {
				task = new ProjectScheduleTask();
				task.setProjectSchedule(schedule);
					existingTasks.add(task);
				}

				task.setSequence(taskRequest.getSequence());
				task.setSprintNumber(taskRequest.getSprintNumber());
				task.setTaskName(taskName);
				task.setPlannedResourceCount(taskRequest.getPlannedResourceCount());
				task.setActualResourceCount(taskRequest.getActualResourceCount());
				task.setPlannedHours(taskRequest.getPlannedHours());
				task.setActualHours(taskRequest.getActualHours());
				task.setDuration(
						calculateWorkingDays(
								taskRequest.getPlannedStartDate(),
								taskRequest.getPlannedEndDate()
						)
				);
				task.setPlannedStartDate(taskRequest.getPlannedStartDate());
				task.setPlannedEndDate(taskRequest.getPlannedEndDate());
				task.setActualStartDate(
						taskRequest.getActualStartDate() != null
								? taskRequest.getActualStartDate()
								: taskRequest.getPlannedStartDate()
				);
				task.setActualEndDate(
						taskRequest.getActualEndDate() != null
								? taskRequest.getActualEndDate()
								: taskRequest.getPlannedEndDate()
				);
				task.setPredecessor(taskRequest.getPredecessor());
				task.setStatus(taskRequest.getStatus());

				ProjectScheduleTask savedTask = projectScheduleTaskRepository.save(task);
				if (savedTask.getId() != null) retainedTaskIds.add(savedTask.getId());
				if (savedTask.getTaskName() != null) existingTasksByName.put(nameKey, savedTask);

				if (taskRequest.getTaskBreakdowns() != null) {
					saveOrMergeBreakdowns(savedTask, taskRequest.getTaskBreakdowns());
				}
			}

			if (!replacingGeneratedSchedule) {
				existingTasks.removeIf(existingTask -> existingTask.getId() != null
						&& !retainedTaskIds.contains(existingTask.getId())
						&& !projectMetricsSprintRepository.existsByProjectScheduleTask_Id(existingTask.getId()));
			}

			int completedTasks = (int) existingTasks.stream()
					.filter(task -> {
						List<ProjectScheduleTaskBreakdown> breakdowns = task.getTaskBreakdowns();
						if (breakdowns != null && !breakdowns.isEmpty()) {
							return breakdowns.stream()
									.allMatch(breakdown ->
											"Completed".equalsIgnoreCase(
													breakdown.getStatus() == null ? "" : breakdown.getStatus().trim()));
						}
						return "Completed".equalsIgnoreCase(
								task.getStatus() == null ? "" : task.getStatus().trim());
					})
					.count();

			schedule.setCompletedTasks(completedTasks);
			String finalFileName = buildFinalScheduleFileName(opportunity.getOpportunityName());
			schedule.setFilePath(SCHEDULE_FOLDER + "/" + finalFileName);
			schedule = projectScheduleRepository.save(schedule);
			projectScheduleRepository.flush();

			schedule.setFilePath(excelPromotion.relativePath);
			schedule.setFileHash(excelPromotion.fileHash);
			schedule.setFileLastModified(excelPromotion.fileLastModified);
			schedule = projectScheduleRepository.save(schedule);
			projectScheduleRepository.flush();

			// Publish the save event without requesting automatic MOM regeneration.
			applicationEventPublisher.publishEvent(
					new ProjectScheduleSavedEvent(
							opportunityId,
							affectedPsrVersions,
							false,
							request.getProjectStartDate(),
							request.getProjectEndDate()
					)
			);

			return schedule;
			});
		} catch (RuntimeException ex) {
			restoreScheduleExcelAfterFailure(excelPromotion, ex);
			throw ex;
		}
		cleanupScheduleExcelPromotion(excelPromotion, opportunityId);

		// Post-commit filesystem operations: back up old PSR/MOM files.
		for (String relativePath : filesToBackupAfterCommit) {
			try {
				if (documentStorageService.exists(opportunityId, relativePath)) {
					documentStorageService.backupExistingFile(
							opportunityId,
							documentStorageService.resolveStoredFilePath(opportunityId, relativePath));
				}
			} catch (Exception ex) {
				log.warn("Failed to back up replaced PSR/MOM file {}: {}", relativePath, ex.getMessage());
			}
		}

	}

	public void discardGeneratedSchedule(Long opportunityId) {
		if (GeneratedDocumentCapture.active()) return;
		Opportunity opportunity = opportunityRepository.findById(opportunityId)
				.orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));

		String finalFileName = buildFinalScheduleFileName(opportunity.getOpportunityName());
		try {
			documentStorageService.getDocumentFolder(opportunityId, SCHEDULE_FOLDER);
			Path finalPath = documentStorageService.resolveStoredFilePath(opportunityId, SCHEDULE_FOLDER + "/" + finalFileName);
			Path tempPath = documentStorageService.resolveStoredFilePath(opportunityId, SCHEDULE_FOLDER + "/" + TEMP_SCHEDULE_FILENAME);
			Path pendingPath = documentStorageService.resolveStoredFilePath(opportunityId, SCHEDULE_FOLDER + "/" + PENDING_SCHEDULE_FILENAME);

			Files.deleteIfExists(pendingPath);

			if (Files.exists(tempPath)) {
				moveFileWithReplace(tempPath, finalPath);
				log.info("Restored temporary schedule file {} to {} for opportunity {}",
						TEMP_SCHEDULE_FILENAME, finalFileName, opportunityId);
			}
		} catch (IOException ex) {
			throw new ProjectScheduleFailedException(
					"Failed to discard generated Project Schedule for opportunity " + opportunityId, ex);
		}
	}

	public ResponseEntity<byte[]> downloadProjectSchedule(
        Long opportunityId,
        SaveProjectScheduleRequest request
) {

    Opportunity opportunity = opportunityRepository.findById(opportunityId)
            .orElseThrow(() -> new ResourceNotFoundException(
                    "Opportunity not found: " + opportunityId
            ));

    String fileName = opportunity.getOpportunityName()
            .replaceAll("[\\\\/:*?\"<>|]", "_")
            .replaceAll("\\s+", "_")
            + "_Project_Schedule.xlsx";

    String relativePath = "Baseline/PMP/" + fileName;

    try {
        if (documentStorageService.exists(opportunityId, relativePath)) {
            byte[] fileBytes = documentStorageService.readFile(opportunityId, relativePath);
            return ResponseEntity.ok()
                    .header("Content-Disposition", "attachment; filename=\"" + fileName + "\"")
                    .header("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                    .body(fileBytes);
        }
    } catch (Exception ex) {
        log.warn("Failed reading physical schedule file: {}", ex.getMessage());
    }

    byte[] excel = projectScheduleExcelExporter.export(request, opportunityId);
    try {
        documentStorageService.saveFile(opportunityId, "Baseline/PMP", fileName, excel);
    } catch (Exception ignored) {}

    return ResponseEntity.ok()
            .header(
                    "Content-Disposition",
                    "attachment; filename=\"" + fileName + "\""
            )
            .header(
                    "Content-Type",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            )
            .body(excel);
}

	@Transactional
	public ProjectScheduleResponse getProjectSchedule(Long opportunityId) {

		ProjectSchedule schedule = projectScheduleRepository.findByOpportunityIdWithTasks(opportunityId)
				.orElseThrow(() -> new ResourceNotFoundException("Project schedule not found."));

		// Check physical Excel file for external changes
		Opportunity opp = opportunityRepository.findById(opportunityId).orElse(null);
		if (opp != null) {
			String fileName = opp.getOpportunityName().replaceAll("[\\\\/:*?\"<>|]", "_").replaceAll("\\s+", "_") + "_Project_Schedule.xlsx";
			String relPath = "Baseline/PMP/" + fileName;
			if (documentStorageService.exists(opportunityId, relPath)) {
				try {
					String currentHash = documentStorageService.getFileChecksum(opportunityId, relPath);
					if (schedule.getFileHash() != null && !currentHash.equals(schedule.getFileHash())) {
						// File was changed externally! Synchronize tasks from physical Excel
						byte[] excelBytes = documentStorageService.readFile(opportunityId, relPath);
						List<SaveProjectScheduleTaskRequest> parsedTasks = projectScheduleExcelParser.parseTasks(excelBytes);
						if (!parsedTasks.isEmpty()) {
							syncTasksFromExcel(schedule, parsedTasks);
							schedule.setFileHash(currentHash);
							schedule.setFileLastModified(documentStorageService.getLastModified(opportunityId, relPath));
							projectScheduleRepository.save(schedule);
						}
					}
				} catch (Exception ex) {
					log.warn("Failed checking physical project schedule file for external changes: {}", ex.getMessage());
				}
			}
		}

		ProjectScheduleResponse response = new ProjectScheduleResponse();

		response.setDurationDays(schedule.getDurationDays());
		response.setTotalTasks(schedule.getTotalTasks());
		response.setCompletedTasks(
		        (int) schedule.getTasks().stream()
		                .filter(task -> {
		                    List<ProjectScheduleTaskBreakdown> breakdowns =
		                            task.getTaskBreakdowns();

		                    if (breakdowns != null && !breakdowns.isEmpty()) {
		                        return breakdowns.stream()
		                                .allMatch(breakdown ->
		                                        "Completed".equalsIgnoreCase(
		                                                breakdown.getStatus() == null
		                                                        ? ""
		                                                        : breakdown.getStatus().trim()
		                                        )
		                                );
		                    }

		                    return "Completed".equalsIgnoreCase(
		                            task.getStatus() == null
		                                    ? ""
		                                    : task.getStatus().trim()
		                    );
		                })
		                .count()
		);
		response.setCriticalTasks(schedule.getCriticalTasks());
		response.setEstimatedHours(schedule.getEstimatedHours());
		response.setBufferPercentage(schedule.getBufferPercentage());
		response.setProjectStartDate(schedule.getProjectStartDate());
		response.setProjectEndDate(schedule.getProjectEndDate());
		response.setWorkingDaysPerWeek(schedule.getWorkingDaysPerWeek());
		response.setWorkingHoursPerDays(schedule.getWorkingHoursPerDay());
		response.setTeamSize(schedule.getTeamSize());

		/*
		 * Calculate all PSR periods for this project.
		 */
		List<PsrPeriod> psrPeriods = psrPeriodCalculator.calculatePeriods(schedule.getProjectStartDate(),
				schedule.getProjectEndDate());

		/*
		 * Find the PSR belonging to the current 15-working-day period.
		 */
		PsrPeriod currentPeriod = psrPeriodCalculator.findPeriodForDate(psrPeriods, LocalDate.now());
		if (currentPeriod == null && !psrPeriods.isEmpty()) {
			if (schedule.getProjectStartDate() != null && LocalDate.now().isBefore(schedule.getProjectStartDate())) {
				currentPeriod = psrPeriods.get(0);
			} else if (schedule.getProjectEndDate() != null && LocalDate.now().isAfter(schedule.getProjectEndDate())) {
				currentPeriod = psrPeriods.get(psrPeriods.size() - 1);
			} else {
				currentPeriod = psrPeriods.get(0);
			}
		}

		if (currentPeriod != null) {

			ProjectStatusReport currentPsr = projectStatusReportRepository
					.findByOpportunityIdAndVersion(opportunityId, currentPeriod.version()).orElse(null);

			if (currentPsr == null) {
				// Fallback to earliest available generated PSR for this opportunity
				currentPsr = projectStatusReportRepository
						.findByOpportunityIdOrderByVersionAsc(opportunityId)
						.stream()
						.findFirst()
						.orElse(null);
			}

			// If still null on first save, generate initial PSR on-demand
			if (currentPsr != null) {
			    psrService.syncPsrFromPhysicalFileIfModified(currentPsr);

			    PsrResponse psrResponse = new PsrResponse(
			            currentPsr.getId(),
			            currentPsr.getFileName(),
			            currentPsr.getFileLocation(),
			            currentPsr.getGeneratedAt(),
			            "GENERATED",
			            currentPsr.getMarkdownContent()
			    );

			    response.setPsr(psrResponse);
			}
		}

		List<ProjectScheduleTask> sortedTasks = schedule.getTasks().stream()
				.sorted(
					    Comparator.comparing(
					        b -> b.getSequence() != null
					                ? b.getSequence()
					                : Integer.MAX_VALUE
					    )
					)
				.toList();

		List<ProjectScheduleTaskResponse> tasks = new ArrayList<>();

		for (ProjectScheduleTask task : sortedTasks) {

			ProjectScheduleTaskResponse taskResponse = mapTaskResponse(task);

//			List<ProjectScheduleTaskBreakdown> sortedBreakdowns = task.getTaskBreakdowns().stream()
//					.sorted(Comparator.comparing(b -> b.getId() != null ? b.getId() : Long.MAX_VALUE)).toList();

			List<ProjectScheduleTaskBreakdown> sortedBreakdowns = task.getTaskBreakdowns().stream()
			        .sorted(Comparator.comparing(
			                b -> b.getSequence() != null
			                        ? b.getSequence()
			                        : Integer.MAX_VALUE))
			        .toList();
			List<TaskBreakdownResponse> breakdownResponses = new ArrayList<>();

			for (ProjectScheduleTaskBreakdown breakdown : sortedBreakdowns) {

				TaskBreakdownResponse br = mapTaskBreakdownResponse(breakdown);

				/*
				 * Determine which PSR period this breakdown belongs to.
				 */
				LocalDate breakdownStart = breakdown.getPlannedStartDate();
				LocalDate breakdownEnd = breakdown.getPlannedEndDate();

				if (breakdownStart == null) {
				    breakdownStart = breakdown.getActualStartDate();
				}

				if (breakdownEnd == null) {
				    breakdownEnd = breakdown.getActualEndDate();
				}

				if (breakdownStart != null || breakdownEnd != null) {

				    LocalDate start =
				            breakdownStart != null ? breakdownStart : breakdownEnd;

				    LocalDate end =
				            breakdownEnd != null ? breakdownEnd : breakdownStart;

				    PsrPeriod breakdownPeriod = psrPeriods.stream()
				            .filter(period ->
				                    !end.isBefore(period.startDate())
				                            && !start.isAfter(period.endDate()))
				            .findFirst()
				            .orElse(null);

				    if (breakdownPeriod != null) {

				        ProjectStatusReport breakdownPsr =
				                projectStatusReportRepository
				                        .findByOpportunityIdAndVersion(
				                                opportunityId,
				                                breakdownPeriod.version()
				                        )
				                        .orElse(null);

				        if (breakdownPsr != null) {
				            psrService.syncPsrFromPhysicalFileIfModified(breakdownPsr);
				            br.setPsrFileName(breakdownPsr.getFileName());
				            br.setPsrFileLocation(breakdownPsr.getFileLocation());
				            br.setPsrMarkdown(breakdownPsr.getMarkdownContent());
				        }
				    }
				}

				breakdownResponses.add(br);
			}

			taskResponse.setTaskBreakdowns(breakdownResponses);

			tasks.add(taskResponse);
		}

		response.setTasks(tasks);

		return response;
	}

	private ProjectScheduleTaskResponse mapTaskResponse(ProjectScheduleTask task) {

		ProjectScheduleTaskResponse response = new ProjectScheduleTaskResponse();

		response.setId(task.getId());
		response.setSequence(task.getSequence());
		response.setSprintNumber(task.getSprintNumber());
		response.setTaskName(task.getTaskName());
		response.setDuration(task.getDuration());
		response.setPlannedStartDate(task.getPlannedStartDate());
		response.setPlannedEndDate(task.getPlannedEndDate());
		response.setActualStartDate(
				task.getActualStartDate() != null ? task.getActualStartDate() : task.getPlannedStartDate());
		response.setActualEndDate(task.getActualEndDate() != null ? task.getActualEndDate() : task.getPlannedEndDate());
		response.setStatus(task.getStatus());
		response.setPredecessor(task.getPredecessor());
		
		response.setPlannedResourceCount(task.getPlannedResourceCount());
		response.setActualResourceCount(task.getActualResourceCount());
		response.setPlannedHours(task.getPlannedHours());
		response.setActualHours(task.getActualHours());

		return response;
	}

	private TaskBreakdownResponse mapTaskBreakdownResponse(
        ProjectScheduleTaskBreakdown breakdown) {

    TaskBreakdownResponse response = new TaskBreakdownResponse();

    response.setId(breakdown.getId());
    response.setActivityName(breakdown.getActivityName());
    response.setDuration(breakdown.getDuration());
    response.setEstimatedHours(breakdown.getEstimatedHours());
    response.setPlannedHours(breakdown.getPlannedHours());
    response.setActualHours(breakdown.getActualHours());

    response.setPlannedResourceCount(
        breakdown.getPlannedResourceCount()
    );

    response.setActualResourceCount(
        breakdown.getActualResourceCount()
    );

    response.setActualHoursPerDay(
        breakdown.getActualHoursPerDay()
    );
    response.setPlannedStartDate(breakdown.getPlannedStartDate());
    response.setPlannedEndDate(breakdown.getPlannedEndDate());
    response.setActualEndDate(breakdown.getActualEndDate());
    response.setActualStartDate(breakdown.getActualStartDate());

    response.setStatus(
            breakdown.getStatus() != null
                    ? breakdown.getStatus()
                    : "Not Started");

    response.setProgress(breakdown.getProgress());

    response.setSequence(breakdown.getSequence());

    response.setPredecessor(breakdown.getPredecessor());

    response.setActualDuration(
    	    (long) calculateWorkingDays(
    	        breakdown.getActualStartDate(),
    	        breakdown.getActualEndDate()
    	    )
    	);

    return response;
}

	public ProjectScheduleResponse recalculateProjectSchedule(

			Long opportunityId,

			RecalculateProjectScheduleRequest request) {

		return projectScheduleCalculator.recalculate(request);

	}

	private LocalDate calculateProjectEndDate(
        LocalDate startDate,
        int durationDays) {

    LocalDate currentDate =
            moveToNextWorkingDay(startDate);

    int completedWorkingDays = 1;

    while (completedWorkingDays < durationDays) {

        currentDate = currentDate.plusDays(1);

        if (!isWeekend(currentDate)) {
            completedWorkingDays++;
        }
    }

    System.out.println("end date :: " + currentDate);

    return currentDate;
}

	private boolean isWorkingDay(LocalDate date, int workingDaysPerWeek) {

		DayOfWeek day = date.getDayOfWeek();

		if (workingDaysPerWeek == 5) {
			return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY;
		}

		return true;
	}

	private LocalDate moveToNextWorkingDay(LocalDate date) {

	    LocalDate currentDate = date;

	    while (isWeekend(currentDate)) {
	        currentDate = currentDate.plusDays(1);
	    }

	    return currentDate;
	}

	private boolean isWeekend(LocalDate date) {

	    DayOfWeek day = date.getDayOfWeek();

	    return day == DayOfWeek.SATURDAY
	            || day == DayOfWeek.SUNDAY;
	}
	private Set<Integer> determineAffectedPsrVersions(SaveProjectScheduleRequest request,
			ProjectSchedule existingSchedule) {

		Set<Integer> affectedVersions = new HashSet<>();

		/*
		 * ============================================================ OLD SCHEDULE
		 * ============================================================
		 *
		 * If a schedule already exists, collect the PSR periods represented by the OLD
		 * schedule.
		 *
		 * This is required when an activity is moved from one PSR period to another or
		 * removed from a period.
		 */
		if (existingSchedule != null && existingSchedule.getProjectStartDate() != null
				&& existingSchedule.getProjectEndDate() != null) {

			List<PsrPeriod> oldPeriods = psrPeriodCalculator.calculatePeriods(existingSchedule.getProjectStartDate(),
					existingSchedule.getProjectEndDate());

			/*
			 * Mark periods containing existing schedule activities.
			 */
			if (existingSchedule.getTasks() != null) {

				for (ProjectScheduleTask task : existingSchedule.getTasks()) {

					/*
					 * Task-level dates.
					 */
					addAffectedPeriodForDate(affectedVersions, oldPeriods, task.getPlannedStartDate());

					addAffectedPeriodForDate(affectedVersions, oldPeriods, task.getActualStartDate());

					/*
					 * Breakdown-level dates.
					 *
					 * We only inspect the already-existing in-memory breakdown collection here. We
					 * are NOT replacing it.
					 */
					if (task.getTaskBreakdowns() != null) {

						for (ProjectScheduleTaskBreakdown breakdown : task.getTaskBreakdowns()) {

							addAffectedPeriodForDates(affectedVersions, oldPeriods, breakdown.getPlannedStartDate(),
									breakdown.getPlannedEndDate(), breakdown.getActualStartDate(),
									breakdown.getActualEndDate());
						}
					}
				}
			}
		}

		/*
		 * ============================================================ NEW SCHEDULE
		 * ============================================================
		 *
		 * Now calculate the periods represented by the NEW request.
		 */
		List<PsrPeriod> newPeriods = psrPeriodCalculator.calculatePeriods(request.getProjectStartDate(),
				request.getProjectEndDate());

		/*
		 * If there are no tasks, the schedule-period change itself still needs
		 * synchronization.
		 *
		 * Mark all new periods.
		 */
		if (request.getTasks() == null) {

			for (PsrPeriod period : newPeriods) {

				affectedVersions.add(period.version());
			}

			return affectedVersions;
		}

		/*
		 * ============================================================ TASKS +
		 * BREAKDOWNS FROM NEW REQUEST
		 * ============================================================
		 */
		for (SaveProjectScheduleTaskRequest taskRequest : request.getTasks()) {

			/*
			 * -------------------------------------------------------- TASK-LEVEL DATES
			 * --------------------------------------------------------
			 */
			addAffectedPeriodForDate(affectedVersions, newPeriods, taskRequest.getPlannedStartDate());

			addAffectedPeriodForDate(affectedVersions, newPeriods, taskRequest.getActualStartDate());

			/*
			 * -------------------------------------------------------- BREAKDOWN-LEVEL
			 * DATES --------------------------------------------------------
			 */
			if (taskRequest.getTaskBreakdowns() == null) {
				continue;
			}

			for (SaveTaskBreakdownRequest breakdownRequest : taskRequest.getTaskBreakdowns()) {

				addAffectedPeriodForDates(affectedVersions, newPeriods, breakdownRequest.getPlannedStartDate(),
						breakdownRequest.getPlannedEndDate(), breakdownRequest.getActualStartDate(),
						breakdownRequest.getActualEndDate());
			}
		}

		// On initial save or if no specific task period was detected, ensure period 1 is included
		if (existingSchedule == null || affectedVersions.isEmpty()) {
			if (!newPeriods.isEmpty()) {
				affectedVersions.add(1);
			}
		}

		return affectedVersions;
	}

	private void addAffectedPeriodForDate(Set<Integer> affectedVersions, List<PsrPeriod> periods, LocalDate date) {

		if (date == null) {
			return;
		}

		PsrPeriod period = psrPeriodCalculator.findPeriodForDate(periods, date);

		if (period != null) {

			affectedVersions.add(period.version());
		}
	}

	private void addAffectedPeriodForDates(Set<Integer> affectedVersions, List<PsrPeriod> periods,
			LocalDate plannedStart, LocalDate plannedEnd, LocalDate actualStart, LocalDate actualEnd) {

		/*
		 * Prefer planned dates.
		 */
		LocalDate start = plannedStart != null ? plannedStart : actualStart;

		LocalDate end = plannedEnd != null ? plannedEnd : actualEnd;

		/*
		 * If only one date exists, that single date determines the PSR period.
		 */
		if (start == null && end == null) {
			return;
		}

		if (start == null) {
			start = end;
		}

		if (end == null) {
			end = start;
		}

		/*
		 * An activity can span multiple PSR periods.
		 *
		 * Mark every period it overlaps.
		 */
		for (PsrPeriod period : periods) {

			if (!end.isBefore(period.startDate()) && !start.isAfter(period.endDate())) {

				affectedVersions.add(period.version());
			}
		}
	}

	private boolean datesOverlap(LocalDate activityStart, LocalDate activityEnd, LocalDate periodStart,
			LocalDate periodEnd) {

		LocalDate start = activityStart != null ? activityStart : activityEnd;

		LocalDate end = activityEnd != null ? activityEnd : activityStart;

		if (start == null || end == null) {
			return false;
		}

		return !end.isBefore(periodStart) && !start.isAfter(periodEnd);
	}

	private List<String> deleteExistingPsrAndMomRecords(Long opportunityId) {

	    List<String> filePathsToBackup = new ArrayList<>();

	    List<ProjectStatusReport> existingPsrs =
	            projectStatusReportRepository.findByOpportunityId(opportunityId);

	    for (ProjectStatusReport psr : existingPsrs) {
	        String relativePath = psr.getFilePath();
	        if (relativePath == null || relativePath.isBlank()) {
	            relativePath = psr.getFileLocation();
	        }
	        if (relativePath != null && !relativePath.isBlank()) {
	            filePathsToBackup.add(relativePath);
	        }
	    }

	    List<Mom> existingMoms =
	            momRepository.findByOpportunityIdOrderByMeetingSequenceAsc(opportunityId);

	    for (Mom mom : existingMoms) {
	        String relativePath = mom.getFilePath();
	        if (relativePath != null && !relativePath.isBlank()) {
	            filePathsToBackup.add(relativePath);
	        }
	    }

	    projectStatusReportRepository.deleteAll(existingPsrs);
	    momRepository.deleteAll(existingMoms);

	    log.info(
	            "Deleted {} PSR records and {} MOM records for opportunity {}",
	            existingPsrs.size(),
	            existingMoms.size(),
	            opportunityId
	    );

	    return filePathsToBackup;
	}

	private String buildFinalScheduleFileName(String opportunityName) {
	    String safeName = opportunityName == null ? "" : opportunityName
	            .replaceAll("[\\\\/:*?\"<>|]", "_")
	            .replaceAll("\\s+", "_")
	            .trim();
	    if (safeName.isBlank()) {
	        safeName = "Work_Schedule";
	    }
	    return safeName + "_Project_Schedule.xlsx";
	}

	private void savePendingScheduleExcel(Long opportunityId, String opportunityName, byte[] excelBytes)
	        throws IOException {
	    if (GeneratedDocumentCapture.active()) {
	        GeneratedDocumentCapture.capture(opportunityId,
	                SCHEDULE_FOLDER + "/" + PENDING_SCHEDULE_FILENAME, excelBytes);
	        return;
	    }
	    documentStorageService.getDocumentFolder(opportunityId, SCHEDULE_FOLDER);
	    String finalFileName = buildFinalScheduleFileName(opportunityName);

	    Path finalPath = documentStorageService.resolveStoredFilePath(
	            opportunityId, SCHEDULE_FOLDER + "/" + finalFileName);
	    Path tempPath = documentStorageService.resolveStoredFilePath(
	            opportunityId, SCHEDULE_FOLDER + "/" + TEMP_SCHEDULE_FILENAME);
	    Path pendingPath = documentStorageService.resolveStoredFilePath(
	            opportunityId, SCHEDULE_FOLDER + "/" + PENDING_SCHEDULE_FILENAME);

	    // Protect original saved Excel by moving it to temp ONLY if temp does not already exist.
	    if (Files.exists(finalPath) && !Files.exists(tempPath)) {
	        moveFileWithReplace(finalPath, tempPath);
	    }

	    writeBytesAtomically(pendingPath, excelBytes);
	}

	private void promotePendingScheduleExcel(Long opportunityId, String opportunityName, byte[] excelBytes,
			boolean generatedSchedulePending, ScheduleExcelPromotion promotion) throws IOException {
		documentStorageService.getDocumentFolder(opportunityId, SCHEDULE_FOLDER);
		String finalFileName = buildFinalScheduleFileName(opportunityName);
		promotion.finalPath = documentStorageService.resolveStoredFilePath(
				opportunityId, SCHEDULE_FOLDER + "/" + finalFileName);
		promotion.tempPath = documentStorageService.resolveStoredFilePath(
				opportunityId, SCHEDULE_FOLDER + "/" + TEMP_SCHEDULE_FILENAME);
		promotion.pendingPath = documentStorageService.resolveStoredFilePath(
				opportunityId, SCHEDULE_FOLDER + "/" + PENDING_SCHEDULE_FILENAME);
		if (GeneratedDocumentCapture.active()) {
			promotion.hadPending = generatedSchedulePending;
			promotion.hadFinal = false;
			promotion.relativePath = SCHEDULE_FOLDER + "/" + finalFileName;
			GeneratedDocumentCapture.capture(opportunityId, promotion.relativePath, excelBytes);
			promotion.fileHash = documentStorageService.getFileChecksum(opportunityId, promotion.relativePath);
			promotion.fileLastModified = documentStorageService.getLastModified(opportunityId, promotion.relativePath);
			promotion.promoted = true;
			return;
		}
		promotion.hadFinal = Files.exists(promotion.finalPath);
		 promotion.hadPending = Files.exists(promotion.pendingPath);

		// Copy before replacement. Moving an open workbook can fail on Windows,
		// and must never remove the only current final file.
		if (Files.exists(promotion.finalPath)) {
			promotion.finalBackup = copyScheduleFileToBackup(opportunityId, promotion.finalPath);
		}
		if (Files.exists(promotion.tempPath)) {
			promotion.tempBackup = copyScheduleFileToBackup(opportunityId, promotion.tempPath);
		}

		try {
			writeBytesAtomically(promotion.finalPath, excelBytes);
		} catch (IOException ex) {
			throw new IOException("Failed to replace Project Schedule Excel at " + promotion.finalPath, ex);
		}
		promotion.promoted = true;
		promotion.relativePath = documentStorageService.toOpportunityRelativePath(opportunityId, promotion.finalPath);
		promotion.fileHash = documentStorageService.getFileChecksum(opportunityId, promotion.relativePath);
		promotion.fileLastModified = documentStorageService.getLastModified(opportunityId, promotion.relativePath);
	}

	private Path copyScheduleFileToBackup(Long opportunityId, Path source) throws IOException {
		Path backupFolder = documentStorageService.getDocumentFolder(opportunityId, "Backup");
		String fileName = source.getFileName().toString();
		int extensionIndex = fileName.lastIndexOf('.');
		String baseName = extensionIndex > 0 ? fileName.substring(0, extensionIndex) : fileName;
		String extension = extensionIndex > 0 ? fileName.substring(extensionIndex) : "";
		Path backup = backupFolder.resolve(baseName + "_backup_" + System.currentTimeMillis()
				+ "_" + UUID.randomUUID().toString().substring(0, 8) + extension);
		try {
			return Files.copy(source, backup, StandardCopyOption.COPY_ATTRIBUTES);
		} catch (IOException ex) {
			throw new IOException("Failed to copy Project Schedule backup from " + source + " to " + backup, ex);
		}
	}

	private void restoreScheduleExcelAfterFailure(ScheduleExcelPromotion promotion, Exception failure) {
		if (!promotion.promoted || promotion.finalPath == null) return;
		try {
			if (promotion.hadFinal && promotion.finalBackup != null && Files.exists(promotion.finalBackup)) {
				Files.copy(promotion.finalBackup, promotion.finalPath, StandardCopyOption.REPLACE_EXISTING);
			} else {
				Files.deleteIfExists(promotion.finalPath);
			}
			promotion.promoted = false;
		} catch (IOException restoreEx) {
			failure.addSuppressed(restoreEx);
			log.error("Failed restoring Project Schedule Excel {} after save failure", promotion.finalPath, restoreEx);
		}
	}

	private void cleanupScheduleExcelPromotion(ScheduleExcelPromotion promotion, Long opportunityId) {
		try {
			if (promotion.tempPath != null) Files.deleteIfExists(promotion.tempPath);
			if (promotion.pendingPath != null) Files.deleteIfExists(promotion.pendingPath);
		} catch (IOException ex) {
			log.warn("Schedule {} saved but a pending/temp Excel file could not be removed: {}", opportunityId, ex.getMessage());
		}
	}

	private static final class ScheduleExcelPromotion {
		private Path finalPath;
		private Path tempPath;
		private Path pendingPath;
		private Path finalBackup;
		private Path tempBackup;
		private boolean hadFinal;
		private boolean hadPending;
		private boolean promoted;
		private String relativePath;
		private String fileHash;
		private java.time.LocalDateTime fileLastModified;
	}

	private void writeBytesAtomically(Path destination, byte[] content) throws IOException {
	    if (content == null || content.length == 0) {
	        throw new IOException("Generated schedule Excel is empty");
	    }
	    Path tmp = Files.createTempFile(destination.getParent(), "schedule-", ".tmp");
	    try {
	        Files.write(tmp, content);
	        moveFileWithReplace(tmp, destination);
	    } finally {
	        Files.deleteIfExists(tmp);
	    }
	}

	private void moveFileWithReplace(Path source, Path destination) throws IOException {
	    try {
	        Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
	    } catch (AtomicMoveNotSupportedException ex) {
	        Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
	    }
	}
	
	private void deleteExistingProjectMetrics(Long opportunityId) {

    ProjectMetrics metrics = projectMetricsRepository
            .findByOpportunityId(opportunityId)
            .orElse(null);

    if (metrics == null) {
        return;
    }

    Long projectMetricsId = metrics.getId();

    // Delete child sprint rows first.
    int deletedRows = projectMetricsSprintRepository
            .deleteByProjectMetricsId(projectMetricsId);

    log.info(
            "Deleted {} ProjectMetricsSprint rows for ProjectMetrics ID {}",
            deletedRows,
            projectMetricsId
    );

    projectMetricsSprintRepository.flush();

    // Delete parent metrics only after child rows are deleted.
    projectMetricsRepository.deleteByOpportunityId(opportunityId);

    projectMetricsRepository.flush();
}

	

private SaveProjectScheduleRequest convertToSaveProjectScheduleRequest(
        ProjectScheduleResponse response) {

    SaveProjectScheduleRequest request =
            new SaveProjectScheduleRequest();

    request.setProjectStartDate(response.getProjectStartDate());
    request.setProjectEndDate(response.getProjectEndDate());

    request.setTeamSize(response.getTeamSize());
    request.setWorkingDaysPerWeek(response.getWorkingDaysPerWeek());
    request.setWorkingHoursPerDay(response.getWorkingHoursPerDays());
    request.setBufferPercentage(response.getBufferPercentage());

    request.setDurationDays(response.getDurationDays());
    request.setDuration(response.getDurationDays());

    request.setTotalTasks(response.getTotalTasks());
    request.setCompletedTasks(response.getCompletedTasks());
    request.setCriticalTasks(response.getCriticalTasks());
    request.setEstimatedHours(response.getEstimatedHours());

    List<SaveProjectScheduleTaskRequest> taskRequests =
            new ArrayList<>();

    if (response.getTasks() != null) {

        for (ProjectScheduleTaskResponse task : response.getTasks()) {

            SaveProjectScheduleTaskRequest taskRequest =
                    new SaveProjectScheduleTaskRequest();

            taskRequest.setId(task.getId());
            taskRequest.setSequence(task.getSequence());
            taskRequest.setSprintNumber(task.getSprintNumber());
            taskRequest.setTaskName(task.getTaskName());
            taskRequest.setDuration(task.getDuration());
            taskRequest.setPlannedResourceCount(task.getPlannedResourceCount());
            taskRequest.setActualResourceCount(task.getActualResourceCount());
            taskRequest.setPlannedHours(task.getPlannedHours());
            taskRequest.setActualHours(task.getActualHours());

            taskRequest.setPlannedStartDate(task.getPlannedStartDate());
            taskRequest.setPlannedEndDate(task.getPlannedEndDate());

            taskRequest.setActualStartDate(task.getActualStartDate());
            taskRequest.setActualEndDate(task.getActualEndDate());

            taskRequest.setPredecessor(task.getPredecessor());
            taskRequest.setStatus(task.getStatus());

            List<SaveTaskBreakdownRequest> breakdownRequests =
                    new ArrayList<>();

            if (task.getTaskBreakdowns() != null) {

                for (TaskBreakdownResponse breakdown :
                        task.getTaskBreakdowns()) {

                    SaveTaskBreakdownRequest breakdownRequest =
                            new SaveTaskBreakdownRequest();

                    breakdownRequest.setId(breakdown.getId());
                    breakdownRequest.setActivityName(
                            breakdown.getActivityName());
                    
                    breakdownRequest.setEstimatedHours(
                    	    breakdown.getEstimatedHours()
                    	);
                    breakdownRequest.setPlannedHours(breakdown.getPlannedHours());
                    breakdownRequest.setActualHours(breakdown.getActualHours());
                    
                    	breakdownRequest.setPlannedResourceCount(
                    	    breakdown.getPlannedResourceCount()
                    	);

                    	breakdownRequest.setActualResourceCount(
                    	    breakdown.getActualResourceCount()
                    	);

                    	breakdownRequest.setActualHoursPerDay(
                    	    breakdown.getActualHoursPerDay()
                    	);

                    breakdownRequest.setDuration(
                            breakdown.getDuration());

                    breakdownRequest.setPlannedStartDate(
                            breakdown.getPlannedStartDate());

                    breakdownRequest.setPlannedEndDate(
                            breakdown.getPlannedEndDate());

                    breakdownRequest.setActualStartDate(
                            breakdown.getActualStartDate());

                    breakdownRequest.setActualEndDate(
                            breakdown.getActualEndDate());

                    breakdownRequest.setStatus(
                            breakdown.getStatus());

                    breakdownRequest.setProgress(
                            breakdown.getProgress());

                    breakdownRequest.setSequence(
                            breakdown.getSequence());

                    breakdownRequest.setPredecessor(
                            breakdown.getPredecessor());

                    breakdownRequests.add(breakdownRequest);
                }
            }

            taskRequest.setTaskBreakdowns(breakdownRequests);

            taskRequests.add(taskRequest);
        }
    }

    request.setTasks(taskRequests);

    return request;
}

	private void syncTasksFromExcel(ProjectSchedule schedule, List<SaveProjectScheduleTaskRequest> parsedTasks) {
		if (schedule.getTasks() == null || parsedTasks == null) return;
		Map<String, ProjectScheduleTask> taskByName = schedule.getTasks().stream()
				.collect(Collectors.toMap(t -> t.getTaskName().trim().toLowerCase(), t -> t, (a, b) -> a));

		for (SaveProjectScheduleTaskRequest pt : parsedTasks) {
			if (pt.getTaskName() == null) continue;
			ProjectScheduleTask existing = taskByName.get(pt.getTaskName().trim().toLowerCase());
			if (existing != null) {
				if (pt.getPlannedStartDate() != null) existing.setPlannedStartDate(pt.getPlannedStartDate());
				if (pt.getPlannedEndDate() != null) existing.setPlannedEndDate(pt.getPlannedEndDate());
				if (pt.getDuration() != null) existing.setDuration(pt.getDuration());
				if (pt.getActualStartDate() != null) existing.setActualStartDate(pt.getActualStartDate());
				if (pt.getActualEndDate() != null) existing.setActualEndDate(pt.getActualEndDate());
				if (pt.getStatus() != null) existing.setStatus(pt.getStatus());

				if (pt.getTaskBreakdowns() != null && existing.getTaskBreakdowns() != null) {
					Map<String, ProjectScheduleTaskBreakdown> breakdownByName = existing.getTaskBreakdowns().stream()
							.collect(Collectors.toMap(b -> b.getActivityName().trim().toLowerCase(), b -> b, (a, b) -> a));
					for (SaveTaskBreakdownRequest pb : pt.getTaskBreakdowns()) {
						if (pb.getActivityName() == null) continue;
						ProjectScheduleTaskBreakdown existingBd = breakdownByName.get(pb.getActivityName().trim().toLowerCase());
						if (existingBd != null) {
							LocalDate plannedStart = pb.getPlannedStartDate() != null
							        ? pb.getPlannedStartDate()
							        : existingBd.getPlannedStartDate();

							LocalDate plannedEnd = pb.getPlannedEndDate() != null
							        ? pb.getPlannedEndDate()
							        : existingBd.getPlannedEndDate();

							if (pb.getPlannedStartDate() != null) {
							    existingBd.setPlannedStartDate(pb.getPlannedStartDate());
							}

							if (pb.getPlannedEndDate() != null) {
							    existingBd.setPlannedEndDate(pb.getPlannedEndDate());
							}

							existingBd.setDuration(
							        calculateWorkingDays(plannedStart, plannedEnd)
							);
							if (pb.getActualStartDate() != null) existingBd.setActualStartDate(pb.getActualStartDate());
							if (pb.getActualEndDate() != null) existingBd.setActualEndDate(pb.getActualEndDate());
							if (pb.getStatus() != null) existingBd.setStatus(pb.getStatus());
						}
					}
				}
			}
		}
	}

	private void saveOrMergeBreakdowns(ProjectScheduleTask savedTask, List<SaveTaskBreakdownRequest> breakdownRequests) {
		if (breakdownRequests == null) return;

		List<ProjectScheduleTaskBreakdown> existingBreakdowns = savedTask.getTaskBreakdowns();
		if (existingBreakdowns == null) {
			existingBreakdowns = new ArrayList<>();
			savedTask.setTaskBreakdowns(existingBreakdowns);
		}

		Map<Long, ProjectScheduleTaskBreakdown> existingBreakdownMap = existingBreakdowns.stream()
				.filter(b -> b.getId() != null)
				.collect(Collectors.toMap(ProjectScheduleTaskBreakdown::getId, b -> b, (a, b) -> a));

		Map<String, ProjectScheduleTaskBreakdown> existingByName = existingBreakdowns.stream()
				.filter(b -> b.getActivityName() != null && !b.getActivityName().isBlank())
				.collect(Collectors.toMap(b -> b.getActivityName().trim().toLowerCase(), b -> b, (a, b) -> a));

		List<Long> requestBreakdownIds = new ArrayList<>();

		for (SaveTaskBreakdownRequest breakdownRequest : breakdownRequests) {
			if (breakdownRequest.getActivityName() == null || breakdownRequest.getActivityName().isBlank()) continue;

			String cleanName = breakdownRequest.getActivityName().trim();
			ProjectScheduleTaskBreakdown breakdown = null;

			if (breakdownRequest.getId() != null) {
				breakdown = existingBreakdownMap.get(breakdownRequest.getId());
			}

			if (breakdown == null) {
				breakdown = existingByName.get(cleanName.toLowerCase());
			}

			if (breakdown == null) {
				breakdown = new ProjectScheduleTaskBreakdown();
				breakdown.setProjectScheduleTask(savedTask);
				existingBreakdowns.add(breakdown);
			}

			breakdown.setActivityName(cleanName);
			
			if (breakdownRequest.getPlannedHours() != null) {
			    breakdown.setPlannedHours(breakdownRequest.getPlannedHours());
			}

			if (breakdownRequest.getActualHours() != null) {
			    breakdown.setActualHours(breakdownRequest.getActualHours());
			}
			
			// Preserve original estimated effort.
			if (breakdownRequest.getEstimatedHours() != null) {
			    breakdown.setEstimatedHours(
			        breakdownRequest.getEstimatedHours()
			    );
			}

			// Planned allocation is Gemini's original recommendation.
			// Only initialize it when it doesn't already exist.
			if (breakdownRequest.getPlannedResourceCount() != null) {
			    breakdown.setPlannedResourceCount(
			        breakdownRequest.getPlannedResourceCount()
			    );
			}

			// Actual allocation is user-editable.
			if (breakdownRequest.getActualResourceCount() != null) {
			    breakdown.setActualResourceCount(
			        breakdownRequest.getActualResourceCount()
			    );
			}

			// Actual working capacity is user-editable.
			if (breakdownRequest.getActualHoursPerDay() != null) {
			    breakdown.setActualHoursPerDay(
			        breakdownRequest.getActualHoursPerDay()
			    );
			}
			
			breakdown.setDuration(
				    calculateWorkingDays(
				        breakdownRequest.getPlannedStartDate(),
				        breakdownRequest.getPlannedEndDate()
				    )
				);
			breakdown.setPlannedStartDate(breakdownRequest.getPlannedStartDate());
			breakdown.setPlannedEndDate(breakdownRequest.getPlannedEndDate());
			breakdown.setStatus(breakdownRequest.getStatus());
			breakdown.setProgress(breakdownRequest.getProgress());
			breakdown.setSequence(breakdownRequest.getSequence());
			breakdown.setPredecessor(breakdownRequest.getPredecessor());
			breakdown.setActualStartDate(
					breakdownRequest.getActualStartDate() != null ? breakdownRequest.getActualStartDate()
							: breakdownRequest.getPlannedStartDate());
			breakdown.setActualEndDate(
					breakdownRequest.getActualEndDate() != null ? breakdownRequest.getActualEndDate()
							: breakdownRequest.getPlannedEndDate());

			ProjectScheduleTaskBreakdown savedBd = projectScheduleTaskBreakdownRepository.save(breakdown);
			if (savedBd.getId() != null) {
				requestBreakdownIds.add(savedBd.getId());
				existingBreakdownMap.put(savedBd.getId(), savedBd);
				existingByName.put(cleanName.toLowerCase(), savedBd);
			}
		}

		existingBreakdowns.removeIf(
				breakdown -> breakdown.getId() != null && !requestBreakdownIds.contains(breakdown.getId()));

		projectScheduleTaskRepository.save(savedTask);
	}


private int calculateWorkingDays(
        LocalDate startDate,
        LocalDate endDate) {

    if (startDate == null
            || endDate == null
            || endDate.isBefore(startDate)) {
        return 0;
    }

    int workingDays = 0;

    LocalDate date = startDate;

    while (!date.isAfter(endDate)) {

        DayOfWeek day = date.getDayOfWeek();

        if (day != DayOfWeek.SATURDAY
                && day != DayOfWeek.SUNDAY) {
            workingDays++;
        }

        date = date.plusDays(1);
    }

    return workingDays;
}

private LocalDate addWorkingDays(LocalDate startDate, int workingDays) {
    LocalDate date = moveToNextWorkingDay(startDate);
    int completedDays = 1;

    while (completedDays < workingDays) {
        date = date.plusDays(1);

        if (!isWeekend(date)) {
            completedDays++;
        }
    }

    return date;
}

private void normalizeGeneratedDates(ProjectScheduleResponse response) {

    if (response.getTasks() == null) {
        return;
    }

    LocalDate previousEndDate = null;

    for (ProjectScheduleTaskResponse task : response.getTasks()) {

        List<TaskBreakdownResponse> breakdowns =
                task.getTaskBreakdowns();

        if (breakdowns != null && !breakdowns.isEmpty()) {

            LocalDate firstStart = null;
            LocalDate lastEnd = null;

            for (TaskBreakdownResponse breakdown : breakdowns) {

                LocalDate originalStart = breakdown.getPlannedStartDate();
                LocalDate originalEnd = breakdown.getPlannedEndDate();

                if (originalStart == null || originalEnd == null) {
                    continue;
                }

                int workingDays =
                        breakdown.getDuration() != null
                                && breakdown.getDuration() > 0
                                ? breakdown.getDuration()
                                : calculateWorkingDays(
                                        originalStart, originalEnd
                                );

                if (workingDays <= 0) {
                    workingDays = 1;
                }

                LocalDate startDate;

                if (previousEndDate != null) {
                    startDate = moveToNextWorkingDay(
                            previousEndDate.plusDays(1)
                    );
                } else {
                    startDate = moveToNextWorkingDay(originalStart);
                }

                LocalDate endDate =
                        addWorkingDays(startDate, workingDays);

                breakdown.setPlannedStartDate(startDate);
                breakdown.setPlannedEndDate(endDate);
                breakdown.setDuration(workingDays);

                if (firstStart == null) {
                    firstStart = startDate;
                }

                lastEnd = endDate;
                previousEndDate = endDate;
            }

            if (firstStart != null && lastEnd != null) {
                task.setPlannedStartDate(firstStart);
                task.setPlannedEndDate(lastEnd);
                task.setDuration(
                        calculateWorkingDays(firstStart, lastEnd)
                );
            }

        } else {

            LocalDate originalStart = task.getPlannedStartDate();
            LocalDate originalEnd = task.getPlannedEndDate();

            if (originalStart == null || originalEnd == null) {
                continue;
            }

            int workingDays =
                    task.getDuration() != null && task.getDuration() > 0
                            ? task.getDuration()
                            : calculateWorkingDays(
                                    originalStart, originalEnd
                            );

            if (workingDays <= 0) {
                workingDays = 1;
            }

            LocalDate startDate;

            if (previousEndDate != null) {
                startDate = moveToNextWorkingDay(
                        previousEndDate.plusDays(1)
                );
            } else {
                startDate = moveToNextWorkingDay(originalStart);
            }

            LocalDate endDate =
                    addWorkingDays(startDate, workingDays);

            task.setPlannedStartDate(startDate);
            task.setPlannedEndDate(endDate);
            task.setDuration(workingDays);

            previousEndDate = endDate;
        }
    }
}

}
