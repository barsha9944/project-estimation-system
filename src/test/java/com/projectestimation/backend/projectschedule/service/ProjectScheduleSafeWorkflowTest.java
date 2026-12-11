package com.projectestimation.backend.projectschedule.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import com.projectestimation.backend.auth.model.User;
import com.projectestimation.backend.common.exception.ProjectScheduleFailedException;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.estimation.model.EstimationAnalysis;
import com.projectestimation.backend.estimation.repository.EstimationActorRepository;
import com.projectestimation.backend.estimation.repository.EstimationAnalysisRepository;
import com.projectestimation.backend.estimation.repository.EstimationUseCaseRepository;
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
import com.projectestimation.backend.projectschedule.dto.SaveProjectScheduleRequest;
import com.projectestimation.backend.projectschedule.dto.SaveProjectScheduleTaskRequest;
import com.projectestimation.backend.projectschedule.excel.ProjectScheduleExcelExporter;
import com.projectestimation.backend.projectschedule.excel.ProjectScheduleExcelParser;
import com.projectestimation.backend.projectschedule.model.ProjectSchedule;
import com.projectestimation.backend.projectschedule.model.ProjectScheduleTask;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleRepository;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleTaskBreakdownRepository;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleTaskRepository;
import com.projectestimation.backend.proposal.repository.ProposalRepository;
import com.projectestimation.backend.psr.model.ProjectStatusReport;
import com.projectestimation.backend.psr.repository.ProjectStatusReportRepository;
import com.projectestimation.backend.mom.service.MomService;
import com.projectestimation.backend.psr.service.PsrPeriod;
import com.projectestimation.backend.psr.service.PsrPeriodCalculator;
import com.projectestimation.backend.psr.service.PsrService;

@ExtendWith(MockitoExtension.class)
class ProjectScheduleSafeWorkflowTest {

    @TempDir
    Path tempStorageRoot;

    @Mock private OpportunityRepository opportunityRepository;
    @Mock private EstimationAnalysisRepository estimationAnalysisRepository;
    @Mock private EstimationActorRepository estimationActorRepository;
    @Mock private EstimationUseCaseRepository estimationUseCaseRepository;
    @Mock private ProposalRepository proposalRepository;
    @Mock private GeminiProjectScheduleOrchestrator orchestrator;
    @Mock private ProjectScheduleRepository projectScheduleRepository;
    @Mock private ProjectScheduleTaskRepository projectScheduleTaskRepository;
    @Mock private ProjectScheduleExcelExporter projectScheduleExcelExporter;
    @Mock private ProjectScheduleCalculator projectScheduleCalculator;
    @Mock private ProjectMetricsRepository projectMetricsRepository;
    @Mock private ProjectMetricsSprintRepository projectMetricsSprintRepository;
    @Mock private ProjectStatusReportRepository projectStatusReportRepository;
    @Mock private ProjectScheduleTaskBreakdownRepository projectScheduleTaskBreakdownRepository;
    @Mock private MomRepository momRepository;
    @Mock private PsrService psrService;
    @Mock private PsrPeriodCalculator psrPeriodCalculator;
    @Mock private ProjectScheduleExcelParser projectScheduleExcelParser;
    @Mock private ApplicationEventPublisher applicationEventPublisher;

    private OpportunityDocumentStorageService storageService;
    private ProjectScheduleService service;
    private Opportunity opportunity;
    private EstimationAnalysis analysis;

    @BeforeEach
    void setUp() {
        storageService = new OpportunityDocumentStorageService(opportunityRepository, tempStorageRoot.toString());

        PlatformTransactionManager noOpTxManager = new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(org.springframework.transaction.TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }
            @Override
            public void commit(TransactionStatus status) {}
            @Override
            public void rollback(TransactionStatus status) {}
        };
        TransactionTemplate transactionTemplate = new TransactionTemplate(noOpTxManager);

        service = new ProjectScheduleService(
                opportunityRepository,
                estimationAnalysisRepository,
                estimationActorRepository,
                estimationUseCaseRepository,
                proposalRepository,
                orchestrator,
                projectScheduleRepository,
                projectScheduleTaskRepository,
                projectScheduleExcelExporter,
                projectScheduleCalculator,
                projectMetricsRepository,
                projectMetricsSprintRepository,
                projectStatusReportRepository,
                projectScheduleTaskBreakdownRepository,
                momRepository,
                psrService,
                psrPeriodCalculator,
                storageService,
                projectScheduleExcelParser,
                applicationEventPublisher,
                transactionTemplate
        );

        opportunity = Opportunity.builder()
                .id(77L)
                .opportunityName("SafeScheduleOpp")
                .clientName("TestClient")
                .build();

        analysis = new EstimationAnalysis();
        analysis.setId(55L);
    }

    @Test
    void firstScheduleGenerationForNewOpportunityDoesNotCreatePsrs() throws Exception {
        when(opportunityRepository.findById(77L)).thenReturn(Optional.of(opportunity));
        when(estimationAnalysisRepository.findByOpportunityId(77L)).thenReturn(Optional.of(analysis));
        when(estimationActorRepository.findByEstimationAnalysisId(55L)).thenReturn(List.of());
        when(estimationUseCaseRepository.findByEstimationAnalysisId(55L)).thenReturn(List.of());

        ProjectScheduleResponse aiSchedule = new ProjectScheduleResponse();
        ProjectScheduleTaskResponse task = new ProjectScheduleTaskResponse();
        task.setTaskName("First task");
        task.setPlannedStartDate(LocalDate.of(2026, 12, 1));
        task.setPlannedEndDate(LocalDate.of(2026, 12, 4));
        aiSchedule.setTasks(List.of(task));

        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), any(), any()))
                .thenReturn(new AiProjectScheduleResult(aiSchedule));
        when(projectScheduleExcelExporter.export(any(), eq(77L)))
                .thenReturn("PENDING_FIRST_SCHEDULE".getBytes());

        GenerateProjectScheduleRequest request = new GenerateProjectScheduleRequest();
        request.setProjectStartDate(LocalDate.of(2026, 12, 1));
        request.setProjectEndDate(LocalDate.of(2026, 12, 10));
        request.setTeamSize(BigDecimal.valueOf(3));
        request.setWorkingDaysPerWeek(5);
        request.setWorkingHoursPerDay(8);
        request.setBufferPercentage(10);
        request.setEstimatedHours(80.0);

        service.generateProjectSchedule(77L, request, new User());

        // The first schedule for a new opportunity must not inspect or persist PSRs.
        verifyNoInteractions(projectStatusReportRepository, psrService);
        verify(projectScheduleRepository, never()).findByOpportunityId(77L);
        assertTrue(storageService.exists(77L, "Baseline/PMP/project_schedule_pending.xlsx"));
    }
    @Test
    void generateShouldPreserveDbAndProtectExistingExcelAcrossRepeatedCalls() throws Exception {
        when(opportunityRepository.findById(77L)).thenReturn(Optional.of(opportunity));
        when(estimationAnalysisRepository.findByOpportunityId(77L)).thenReturn(Optional.of(analysis));
        when(estimationActorRepository.findByEstimationAnalysisId(55L)).thenReturn(List.of());
        when(estimationUseCaseRepository.findByEstimationAnalysisId(55L)).thenReturn(List.of());

        // Existing saved Excel file
        byte[] originalExcel = "ORIGINAL_EXCEL_BYTES".getBytes();
        storageService.replaceFile(77L, "Baseline/PMP", "SafeScheduleOpp_Project_Schedule.xlsx", originalExcel);

        ProjectScheduleResponse aiSchedule = new ProjectScheduleResponse();
        ProjectScheduleTaskResponse t1 = new ProjectScheduleTaskResponse();
        t1.setTaskName("Sprint 1");
        t1.setPlannedStartDate(LocalDate.of(2026, 12, 1));
        t1.setPlannedEndDate(LocalDate.of(2026, 12, 4));
        aiSchedule.setTasks(List.of(t1));

        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), any(), any()))
                .thenReturn(new AiProjectScheduleResult(aiSchedule));
        when(projectScheduleExcelExporter.export(any(), eq(77L)))
                .thenReturn("PENDING_V1".getBytes())
                .thenReturn("PENDING_V2".getBytes());

        GenerateProjectScheduleRequest req = new GenerateProjectScheduleRequest();
        req.setProjectStartDate(LocalDate.of(2026, 12, 1));
        req.setProjectEndDate(LocalDate.of(2026, 12, 10));
        req.setTeamSize(BigDecimal.valueOf(3));
        req.setWorkingDaysPerWeek(5);
        req.setWorkingHoursPerDay(8);
        req.setBufferPercentage(10);
        req.setEstimatedHours(80.0);

        // First Generate
        service.generateProjectSchedule(77L, req, new User());

        // Second Generate (repeated without Save)
        service.generateProjectSchedule(77L, req, new User());

        // Verify NO DB deletions happened during Generate
        verify(projectMetricsRepository, never()).deleteByOpportunityId(any());
        verify(projectMetricsSprintRepository, never()).deleteByProjectMetricsId(any());
        verify(projectStatusReportRepository, never()).deleteAll(any());
        verify(momRepository, never()).deleteAll(any());
        verify(projectScheduleRepository, never()).save(any());

        // Verify original saved file is preserved in temp, and pending has V2
        assertFalse(storageService.exists(77L, "Baseline/PMP/SafeScheduleOpp_Project_Schedule.xlsx"));
        assertArrayEquals(originalExcel, storageService.readFile(77L, "Baseline/PMP/project_schedule_temp.xlsx"));
        assertArrayEquals("PENDING_V2".getBytes(), storageService.readFile(77L, "Baseline/PMP/project_schedule_pending.xlsx"));

        // Now Discard -> original restored, pending deleted, no DB modifications
        service.discardGeneratedSchedule(77L);
        assertFalse(storageService.exists(77L, "Baseline/PMP/project_schedule_pending.xlsx"));
        assertFalse(storageService.exists(77L, "Baseline/PMP/project_schedule_temp.xlsx"));
        assertArrayEquals(originalExcel, storageService.readFile(77L, "Baseline/PMP/SafeScheduleOpp_Project_Schedule.xlsx"));
    }

    @Test
    void firstScheduleSavePublishesEventWithoutGeneratingPsrs() throws Exception {
        when(opportunityRepository.findById(77L)).thenReturn(Optional.of(opportunity));
        when(estimationAnalysisRepository.findByOpportunityId(77L)).thenReturn(Optional.of(analysis));
        when(projectScheduleRepository.findByOpportunityId(77L)).thenReturn(Optional.empty());
        when(projectScheduleRepository.save(any(ProjectSchedule.class))).thenAnswer(inv -> inv.getArgument(0));
        when(projectScheduleTaskRepository.save(any(ProjectScheduleTask.class))).thenAnswer(inv -> inv.getArgument(0));
        when(projectScheduleExcelExporter.export(any(), eq(77L))).thenReturn("SAVED_SCHEDULE".getBytes());
        storageService.replaceFile(77L, "Baseline/PMP", "project_schedule_pending.xlsx", "PENDING_SCHEDULE".getBytes());

        SaveProjectScheduleRequest request = new SaveProjectScheduleRequest();
        request.setProjectStartDate(LocalDate.of(2026, 12, 1));
        request.setProjectEndDate(LocalDate.of(2026, 12, 10));
        request.setTeamSize(BigDecimal.valueOf(3));
        request.setWorkingDaysPerWeek(5);
        request.setWorkingHoursPerDay(8);
        request.setBufferPercentage(10);
        request.setDurationDays(8);
        request.setTotalTasks(1);
        request.setCompletedTasks(0);
        request.setCriticalTasks(0);
        request.setEstimatedHours(80.0);

        SaveProjectScheduleTaskRequest task = new SaveProjectScheduleTaskRequest();
        task.setTaskName("First task");
        task.setSequence(1);
        task.setPlannedStartDate(LocalDate.of(2026, 12, 1));
        task.setPlannedEndDate(LocalDate.of(2026, 12, 4));
        request.setTasks(List.of(task));

        // First save for a new opportunity succeeds and publishes the after-commit event.
        service.saveProjectSchedule(77L, request, new User());
        ArgumentCaptor<ProjectScheduleSavedEvent> eventCaptor =
                ArgumentCaptor.forClass(ProjectScheduleSavedEvent.class);
        verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
        assertEquals(77L, eventCaptor.getValue().opportunityId());
        assertFalse(eventCaptor.getValue().regenerateMoms());

        // Execute the listener as the transactional after-commit framework would.
        MomService listenerMomService = mock(MomService.class);
        new ProjectScheduleSavedEventListener(listenerMomService).handle(eventCaptor.getValue());

        verify(psrService, never()).synchronizePsrs(eq(77L), anySet());
        verify(projectStatusReportRepository, never()).save(any(ProjectStatusReport.class));
        verify(listenerMomService, never()).generateAllMoms(anyLong(), any());
        verify(projectScheduleRepository, atLeastOnce()).save(any(ProjectSchedule.class));
        assertTrue(storageService.exists(77L, "Baseline/PMP/SafeScheduleOpp_Project_Schedule.xlsx"));
    }
    @Test
    void saveShouldPreserveParentIdReplaceChildrenAndSupportSecondSave() throws Exception {
        when(opportunityRepository.findById(77L)).thenReturn(Optional.of(opportunity));
        when(estimationAnalysisRepository.findByOpportunityId(77L)).thenReturn(Optional.of(analysis));

        ProjectSchedule existing = new ProjectSchedule();
        existing.setId(999L);
        existing.setOpportunity(opportunity);
        ProjectScheduleTask oldTask = new ProjectScheduleTask();
        oldTask.setId(111L);
        oldTask.setTaskName("Old Task");
        existing.setTasks(new ArrayList<>(List.of(oldTask)));

        when(projectScheduleRepository.findByOpportunityId(77L)).thenReturn(Optional.of(existing));
        when(projectScheduleRepository.save(any(ProjectSchedule.class))).thenAnswer(inv -> inv.getArgument(0));
        when(projectScheduleTaskRepository.save(any(ProjectScheduleTask.class))).thenAnswer(inv -> {
            ProjectScheduleTask t = inv.getArgument(0);
            t.setId(222L);
            return t;
        });

        ProjectMetrics pm = new ProjectMetrics();
        pm.setId(333L);
        when(projectMetricsRepository.findByOpportunityId(77L)).thenReturn(Optional.of(pm));
        when(projectStatusReportRepository.findByOpportunityId(77L)).thenReturn(List.of());
        when(momRepository.findByOpportunityIdOrderByMeetingSequenceAsc(77L)).thenReturn(List.of());
        when(psrPeriodCalculator.calculatePeriods(any(), any())).thenReturn(List.of(
                new PsrPeriod(1, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10))
        ));

        // Simulate temp + pending from prior Generate
        byte[] originalExcel = "ORIGINAL_EXCEL_BYTES".getBytes();
        storageService.replaceFile(77L, "Baseline/PMP", "project_schedule_temp.xlsx", originalExcel);
        storageService.replaceFile(77L, "Baseline/PMP", "project_schedule_pending.xlsx", "PENDING_BYTES".getBytes());

        when(projectScheduleExcelExporter.export(any(), eq(77L)))
                .thenReturn("FINAL_SAVED_BYTES".getBytes())
                .thenReturn("SECOND_SAVE_BYTES".getBytes());

        SaveProjectScheduleRequest saveReq = new SaveProjectScheduleRequest();
        saveReq.setProjectStartDate(LocalDate.of(2026, 12, 1));
        saveReq.setProjectEndDate(LocalDate.of(2026, 12, 10));
        saveReq.setTeamSize(BigDecimal.valueOf(3));
        saveReq.setWorkingDaysPerWeek(5);
        saveReq.setWorkingHoursPerDay(8);
        saveReq.setBufferPercentage(10);
        saveReq.setDurationDays(8);
        saveReq.setTotalTasks(1);
        saveReq.setCompletedTasks(0);
        saveReq.setCriticalTasks(0);
        saveReq.setEstimatedHours(80.0);

        SaveProjectScheduleTaskRequest taskReq = new SaveProjectScheduleTaskRequest();
        taskReq.setTaskName("New Task");
        taskReq.setSequence(1);
        taskReq.setPlannedStartDate(LocalDate.of(2026, 12, 1));
        taskReq.setPlannedEndDate(LocalDate.of(2026, 12, 4));
        saveReq.setTasks(List.of(taskReq));

        service.saveProjectSchedule(77L, saveReq, new User());
        // A later Save without another Generate must safely replace the existing final workbook.
        service.saveProjectSchedule(77L, saveReq, new User());

        // Parent ProjectSchedule ID preserved
        assertEquals(999L, existing.getId());
        // The first save replaces the staged schedule and clears old dependent data; the second is an update.
        verify(projectMetricsSprintRepository, times(1)).deleteByProjectMetricsId(333L);
        verify(projectMetricsRepository, times(1)).deleteByOpportunityId(77L);
        verify(projectStatusReportRepository, times(1)).deleteAll(any());
        verify(momRepository, times(1)).deleteAll(any());
        verify(applicationEventPublisher, times(2)).publishEvent(any(ProjectScheduleSavedEvent.class));

        // Temp is retained in Backup; staging files are removed after the second save.
        assertFalse(storageService.exists(77L, "Baseline/PMP/project_schedule_temp.xlsx"));
        assertFalse(storageService.exists(77L, "Baseline/PMP/project_schedule_pending.xlsx"));
        assertArrayEquals("SECOND_SAVE_BYTES".getBytes(),
                storageService.readFile(77L, "Baseline/PMP/SafeScheduleOpp_Project_Schedule.xlsx"));

        Path backupFolder = storageService.getDocumentFolder(77L, "Backup");
        List<String> backupNames;
        try (Stream<Path> backups = Files.list(backupFolder)) {
            backupNames = backups.map(p -> p.getFileName().toString()).toList();
        }
        assertEquals(1, backupNames.stream().filter(name -> name.startsWith("project_schedule_temp_backup_")).count());
        assertEquals(1, backupNames.stream().filter(name -> name.startsWith("SafeScheduleOpp_Project_Schedule_backup_")).count());
    }

    @Test
    void repeatedUpdatePreservesScheduleAndGeneratedDocuments() throws Exception {
        when(opportunityRepository.findById(77L)).thenReturn(Optional.of(opportunity));
        when(estimationAnalysisRepository.findByOpportunityId(77L)).thenReturn(Optional.of(analysis));
        ProjectSchedule existing = new ProjectSchedule();
        existing.setId(900L);
        existing.setOpportunity(opportunity);
        existing.setTasks(new ArrayList<>());
        when(projectScheduleRepository.findByOpportunityId(77L)).thenReturn(Optional.of(existing));
        when(projectScheduleRepository.save(any(ProjectSchedule.class))).thenAnswer(inv -> inv.getArgument(0));
        when(projectScheduleExcelExporter.export(any(), eq(77L)))
                .thenReturn("UPDATE_1".getBytes()).thenReturn("UPDATE_2".getBytes());
        storageService.replaceFile(77L, "Baseline/PMP", "SafeScheduleOpp_Project_Schedule.xlsx", "EXISTING".getBytes());

        SaveProjectScheduleRequest request = new SaveProjectScheduleRequest();
        request.setProjectStartDate(LocalDate.of(2026, 12, 1));
        request.setProjectEndDate(LocalDate.of(2026, 12, 10));
        request.setTasks(List.of());

        service.saveProjectSchedule(77L, request, new User());
        service.saveProjectSchedule(77L, request, new User());

        assertEquals(900L, existing.getId());
        verify(projectScheduleRepository, times(6)).save(existing);
        verify(projectMetricsRepository, never()).deleteByOpportunityId(77L);
        verify(projectMetricsSprintRepository, never()).deleteByProjectMetricsId(anyLong());
        verify(projectStatusReportRepository, never()).deleteAll(any());
        verify(momRepository, never()).deleteAll(any());
        verify(psrService, never()).synchronizePsrs(anyLong(), anySet());
        verify(applicationEventPublisher, times(2)).publishEvent(
                any(ProjectScheduleSavedEvent.class));
        assertArrayEquals("UPDATE_2".getBytes(),
                storageService.readFile(77L, "Baseline/PMP/SafeScheduleOpp_Project_Schedule.xlsx"));
    }
    @Test
    void saveFailureInDbShouldRestoreExcelAndKeepTempForRetry() throws Exception {
        when(opportunityRepository.findById(77L)).thenReturn(Optional.of(opportunity));
        when(estimationAnalysisRepository.findByOpportunityId(77L)).thenThrow(new RuntimeException("DB failure"));

        byte[] originalExcel = "ORIGINAL_EXCEL_BYTES".getBytes();
        storageService.replaceFile(77L, "Baseline/PMP", "project_schedule_temp.xlsx", originalExcel);

        when(projectScheduleExcelExporter.export(any(), eq(77L))).thenReturn("NEW_EXCEL".getBytes());

        SaveProjectScheduleRequest saveReq = new SaveProjectScheduleRequest();
        saveReq.setProjectStartDate(LocalDate.of(2026, 12, 1));
        saveReq.setProjectEndDate(LocalDate.of(2026, 12, 10));
        saveReq.setTasks(List.of());

        assertThrows(RuntimeException.class, () -> service.saveProjectSchedule(77L, saveReq, new User()));
        assertTrue(storageService.exists(77L, "Baseline/PMP/project_schedule_temp.xlsx"));
        assertFalse(storageService.exists(77L, "Baseline/PMP/SafeScheduleOpp_Project_Schedule.xlsx"));
        verify(applicationEventPublisher, never()).publishEvent(any(ProjectScheduleSavedEvent.class));
    }

    @Test
    void failedExcelPromotionLeavesDatabaseAndStagedFilesUntouched() throws Exception {
        when(opportunityRepository.findById(77L)).thenReturn(Optional.of(opportunity));

        byte[] originalExcel = "ORIGINAL_EXCEL_BYTES".getBytes();
        storageService.replaceFile(77L, "Baseline/PMP", "project_schedule_temp.xlsx", originalExcel);
        storageService.replaceFile(77L, "Baseline/PMP", "project_schedule_pending.xlsx", "PENDING_BYTES".getBytes());

        // Empty export forces the promotion write to fail before the DB transaction begins.
        when(projectScheduleExcelExporter.export(any(), eq(77L))).thenReturn(new byte[0]);

        SaveProjectScheduleRequest saveReq = new SaveProjectScheduleRequest();
        saveReq.setProjectStartDate(LocalDate.of(2026, 12, 1));
        saveReq.setProjectEndDate(LocalDate.of(2026, 12, 10));
        saveReq.setTasks(List.of());

        assertThrows(ProjectScheduleFailedException.class, () -> service.saveProjectSchedule(77L, saveReq, new User()));
        assertArrayEquals(originalExcel,
                storageService.readFile(77L, "Baseline/PMP/project_schedule_temp.xlsx"));
        assertTrue(storageService.exists(77L, "Baseline/PMP/project_schedule_pending.xlsx"));
        assertFalse(storageService.exists(77L, "Baseline/PMP/SafeScheduleOpp_Project_Schedule.xlsx"));
        verify(projectScheduleRepository, never()).save(any(ProjectSchedule.class));
        verify(projectStatusReportRepository, never()).deleteAll(any());
        verify(applicationEventPublisher, never()).publishEvent(any(ProjectScheduleSavedEvent.class));
    }
}
