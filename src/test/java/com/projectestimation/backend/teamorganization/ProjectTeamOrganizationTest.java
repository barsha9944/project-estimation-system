package com.projectestimation.backend.teamorganization;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.poi.hssf.usermodel.HSSFSheet;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.projectestimation.backend.common.exception.BadRequestException;
import com.projectestimation.backend.common.exception.GlobalExceptionHandler;
import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.common.sync.DocumentChangeEvent;
import com.projectestimation.backend.common.sync.DocumentSyncService;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.model.ProjectTeam;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.opportunity.repository.ProjectTeamRepository;
import com.projectestimation.backend.projectschedule.model.ProjectSchedule;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleRepository;
import com.projectestimation.backend.teamorganization.controller.ProjectTeamOrganizationController;
import com.projectestimation.backend.teamorganization.dto.ProjectTeamOrganizationResponse;
import com.projectestimation.backend.teamorganization.entity.ProjectTeamOrganization;
import com.projectestimation.backend.teamorganization.excel.ProjectTeamOrganizationExcelService;
import com.projectestimation.backend.teamorganization.repository.ProjectTeamOrganizationRepository;
import com.projectestimation.backend.teamorganization.service.ProjectTeamOrganizationService;

class ProjectTeamOrganizationTest {

    @TempDir
    Path tempStorageRoot;

    private OpportunityRepository opportunityRepository;
    private ProjectTeamRepository projectTeamRepository;
    private ProjectScheduleRepository projectScheduleRepository;
    private ProjectTeamOrganizationRepository teamOrganizationRepository;
    private OpportunityDocumentStorageService storageService;
    private DocumentSyncService documentSyncService;
    private ProjectTeamOrganizationExcelService excelService;
    private ProjectTeamOrganizationService service;
    private MockMvc mockMvc;

    private final Map<Long, ProjectTeamOrganization> inMemoryDb = new HashMap<>();
    private Opportunity opp;
    private ProjectTeam team;
    private ProjectSchedule schedule;

    @BeforeEach
    void setUp() {
        inMemoryDb.clear();
        opportunityRepository = mock(OpportunityRepository.class);
        projectTeamRepository = mock(ProjectTeamRepository.class);
        projectScheduleRepository = mock(ProjectScheduleRepository.class);
        teamOrganizationRepository = mock(ProjectTeamOrganizationRepository.class);
        storageService = new OpportunityDocumentStorageService(opportunityRepository, tempStorageRoot.toString());
        documentSyncService = mock(DocumentSyncService.class);
        excelService = spy(new ProjectTeamOrganizationExcelService());

        when(teamOrganizationRepository.findByOpportunityId(any()))
                .thenAnswer(inv -> Optional.ofNullable(inMemoryDb.get(inv.getArgument(0, Long.class))));
        when(teamOrganizationRepository.existsByOpportunityId(any()))
                .thenAnswer(inv -> inMemoryDb.containsKey(inv.getArgument(0, Long.class)));
        when(teamOrganizationRepository.save(any(ProjectTeamOrganization.class)))
                .thenAnswer(inv -> {
                    ProjectTeamOrganization e = inv.getArgument(0);
                    if (e.getId() == null) {
                        e.setId(1L);
                        e.onCreate();
                    } else {
                        e.onUpdate();
                    }
                    inMemoryDb.put(e.getOpportunityId(), e);
                    return e;
                });

        service = new ProjectTeamOrganizationService(
                opportunityRepository,
                projectTeamRepository,
                projectScheduleRepository,
                teamOrganizationRepository,
                excelService,
                storageService,
                documentSyncService
        );
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ProjectTeamOrganizationController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        opp = new Opportunity();
        opp.setId(85L);
        opp.setOpportunityName("Opportunity 47");
        opp.setClientName("Acme Client");

        team = new ProjectTeam();
        team.setId(10L);
        team.setOpportunity(opp);
        team.setProjectManager("Alice Manager");
        team.setTeamLead("Bob Lead");
        team.setDevelopers(List.of("Charlie Dev", "Dana Dev"));
        team.setDatabaseDevelopers("Eve DBA");
        team.setTester("Frank Tester");
        team.setAdmin("Admin User");
        team.setHr("HR User");

        schedule = new ProjectSchedule();
        schedule.setId(20L);
        schedule.setOpportunity(opp);
        schedule.setProjectStartDate(LocalDate.of(2026, 8, 16));
        schedule.setProjectEndDate(LocalDate.of(2026, 12, 31));

        when(opportunityRepository.findById(85L)).thenReturn(Optional.of(opp));
        when(projectTeamRepository.findByOpportunityId(85L)).thenReturn(Optional.of(team));
        when(projectScheduleRepository.findByOpportunityId(85L)).thenReturn(Optional.of(schedule));
    }

    @Test
    void testGeneratesPhaseOneOnlySavesDbAndPhysicalFileAndDownloadDoesNotRegenerate() throws Exception {
        ProjectTeamOrganizationResponse response = service.generatePhaseOne(85L);

        assertEquals(1L, response.getId());
        assertEquals(85L, response.getOpportunityId());
        assertEquals("Phase-I", response.getPhase());
        assertEquals("Opportunity_47_Project_Team_Organization.xls", response.getFileName());
        assertEquals("Baseline/PMP/Opportunity_47_Project_Team_Organization.xls", response.getFilePath());
        assertEquals("application/vnd.ms-excel", response.getFileType());
        assertNotNull(response.getCreatedAt());
        assertNotNull(response.getUpdatedAt());
        assertTrue(storageService.exists(85L, response.getFilePath()));
        assertTrue(teamOrganizationRepository.existsByOpportunityId(85L));

        // Reset interactions so we can prove download does NOT regenerate or mutate DB
        clearInvocations(excelService, teamOrganizationRepository);

        byte[] downloaded = service.downloadPhaseOne(85L);
        assertTrue(downloaded.length > 0);
        verify(excelService, never()).generatePhaseOneWorkbook(any(), any(), any());
        verify(teamOrganizationRepository, never()).save(any());

        DataFormatter fmt = new DataFormatter();
        try (HSSFWorkbook wb = new HSSFWorkbook(new ByteArrayInputStream(downloaded))) {
            assertEquals(1, wb.getNumberOfSheets());
            HSSFSheet sheet = wb.getSheetAt(0);
            assertEquals("Phase-I", sheet.getSheetName());

            assertTrue(fmt.formatCellValue(sheet.getRow(3).getCell(0)).contains("Opportunity 47"));
            assertTrue(fmt.formatCellValue(sheet.getRow(5).getCell(0)).contains("Acme Client"));

            // Development & Testing Team (6 rows -> shift +2)
            assertEquals("Alice Manager", fmt.formatCellValue(sheet.getRow(9).getCell(1)));
            assertEquals("Project Management", fmt.formatCellValue(sheet.getRow(9).getCell(5)));
            assertEquals("16/08/26", fmt.formatCellValue(sheet.getRow(9).getCell(3)));
            assertEquals("31/12/26", fmt.formatCellValue(sheet.getRow(9).getCell(4)));
            assertEquals("Bob Lead", fmt.formatCellValue(sheet.getRow(10).getCell(1)));
            assertEquals("Charlie Dev", fmt.formatCellValue(sheet.getRow(11).getCell(1)));
            assertEquals("Dana Dev", fmt.formatCellValue(sheet.getRow(12).getCell(1)));
            assertEquals("Eve DBA", fmt.formatCellValue(sheet.getRow(13).getCell(1)));
            assertEquals("Frank Tester", fmt.formatCellValue(sheet.getRow(14).getCell(1)));
            assertEquals("System and integration testing", fmt.formatCellValue(sheet.getRow(14).getCell(5)));

            // REQM Team
            assertEquals("Bob Lead", fmt.formatCellValue(sheet.getRow(19).getCell(1)));
            assertEquals("Project Management", fmt.formatCellValue(sheet.getRow(19).getCell(5)));
            assertEquals("Bob Lead", fmt.formatCellValue(sheet.getRow(20).getCell(1)));
            assertEquals("MRC", fmt.formatCellValue(sheet.getRow(20).getCell(5)));

            // DAR Team
            assertEquals("Alice Manager", fmt.formatCellValue(sheet.getRow(25).getCell(1)));
            assertEquals("DAR Decision", fmt.formatCellValue(sheet.getRow(25).getCell(3)));
            assertEquals("Alice Manager", fmt.formatCellValue(sheet.getRow(26).getCell(1)));
            assertEquals("Technical Evaluation", fmt.formatCellValue(sheet.getRow(26).getCell(3)));

            // Audit/Review Team
            assertEquals("Ujjwal Sinha", fmt.formatCellValue(sheet.getRow(33).getCell(1)));
            assertEquals("Review", fmt.formatCellValue(sheet.getRow(33).getCell(5)));
            assertEquals("Snehasish Roy", fmt.formatCellValue(sheet.getRow(34).getCell(1)));
            assertEquals("Audit", fmt.formatCellValue(sheet.getRow(34).getCell(5)));

            // Beas Infra-support Team
            assertEquals("Debabrata Roy", fmt.formatCellValue(sheet.getRow(39).getCell(1)));
            assertEquals("System Admin", fmt.formatCellValue(sheet.getRow(39).getCell(3)));

            assertTrue(sheet.getNumMergedRegions() >= 12);
        }
    }

    @Test
    void testRegeneratingUpdatesExistingDbRecordBacksUpOldFileAndEmitsSseEvent() throws Exception {
        ProjectTeamOrganizationResponse first = service.generatePhaseOne(85L);
        assertNotNull(first.getFileHash());
        assertEquals(64, first.getFileHash().length());
        assertNotNull(first.getFileLastModified());
        assertEquals(first.getFileHash(), inMemoryDb.get(85L).getFileHash());
        assertEquals(first.getFileLastModified(), inMemoryDb.get(85L).getFileLastModified());

        team.setTester("Grace Tester");
        ProjectTeamOrganizationResponse second = service.generatePhaseOne(85L);

        assertEquals(first.getId(), second.getId());
        assertEquals(1, inMemoryDb.size());
        assertEquals("Grace Tester", second.getTester());
        assertNotEquals(first.getFileHash(), second.getFileHash());
        verify(teamOrganizationRepository, times(2)).save(any());

        // Verify previous file moved into root Backup/ folder (and NOT inside Baseline/PMP)
        Path backupDir = storageService.getDocumentFolder(85L, "Backup");
        try (var stream = Files.list(backupDir)) {
            assertTrue(stream.anyMatch(p -> p.getFileName().toString()
                    .startsWith("Opportunity_47_Project_Team_Organization_backup_")),
                    "Regeneration must move previous XLS into root Backup/");
        }
        Path pmpDir = storageService.getDocumentFolder(85L, "Baseline/PMP");
        try (var stream = Files.list(pmpDir)) {
            assertEquals(1, stream.filter(p -> p.getFileName().toString().endsWith(".xls")).count(),
                    "Baseline/PMP must contain only the current XLS");
        }

        ArgumentCaptor<DocumentChangeEvent> captor = ArgumentCaptor.forClass(DocumentChangeEvent.class);
        verify(documentSyncService, times(2)).publishEvent(captor.capture());
        assertEquals("PROJECT_TEAM_ORGANIZATION", captor.getValue().documentType());
        assertEquals("GENERATED", captor.getValue().changeType());
        assertEquals(second.getFileHash(), captor.getValue().fileHash());
    }

    @Test
    void testDocumentSyncDetectsExternalModificationOnceWithoutRegenerating() throws Exception {
        ProjectTeamOrganizationResponse initial = service.generatePhaseOne(85L);
        String originalHash = initial.getFileHash();

        // Simulate external modification to the .xls file on disk
        Path storedPath = storageService.resolveStoredFilePath(85L, initial.getFilePath());
        byte[] originalBytes = Files.readAllBytes(storedPath);
        byte[] modifiedBytes;
        try (HSSFWorkbook wb = new HSSFWorkbook(new ByteArrayInputStream(originalBytes));
             var out = new java.io.ByteArrayOutputStream()) {
            wb.getSheetAt(0).getRow(3).getCell(0).setCellValue("Externally Edited Project Name");
            wb.write(out);
            modifiedBytes = out.toByteArray();
        }
        Files.write(storedPath, modifiedBytes);

        DocumentSyncService realSyncService = new DocumentSyncService(
                storageService,
                mock(), mock(), mock(), mock(), mock(), mock(),
                mock(), mock(), mock(), mock(), mock(), mock(),
                mock(), mock(), mock(), mock(), mock(), mock(),
                mock(), mock(), mock(), mock(), mock(), mock(),
                mock(), mock(),
                teamOrganizationRepository
        );

        clearInvocations(excelService);
        List<DocumentChangeEvent> events = realSyncService.checkForExternalChanges(85L);
        assertEquals(1, events.size());
        DocumentChangeEvent evt = events.get(0);
        assertEquals(85L, evt.opportunityId());
        assertEquals("PROJECT_TEAM_ORGANIZATION", evt.documentType());
        assertEquals("EXTERNAL_MODIFIED", evt.changeType());
        assertNotEquals(originalHash, evt.fileHash());
        assertEquals(evt.fileHash(), inMemoryDb.get(85L).getFileHash());
        verify(excelService, never()).generatePhaseOneWorkbook(any(), any(), any());
        assertArrayEquals(modifiedBytes, Files.readAllBytes(storedPath));

        // Second scan without further edits must NOT re-emit the event
        List<DocumentChangeEvent> secondScan = realSyncService.checkForExternalChanges(85L);
        assertTrue(secondScan.isEmpty());
    }

    @Test
    void testMissingDatesThrowsBadRequestAndEmptyDevelopersHandledSafely() throws Exception {
        schedule.setProjectStartDate(null);
        assertThrows(BadRequestException.class, () -> service.generatePhaseOne(85L));

        schedule.setProjectStartDate(LocalDate.of(2026, 8, 16));
        team.setDevelopers(List.of());
        team.setDatabaseDevelopers(null);

        service.generatePhaseOne(85L);
        try (HSSFWorkbook wb = new HSSFWorkbook(new ByteArrayInputStream(service.downloadPhaseOne(85L)))) {
            assertEquals(1, wb.getNumberOfSheets());
            HSSFSheet sheet = wb.getSheetAt(0);
            DataFormatter fmt = new DataFormatter();
            assertEquals("Alice Manager", fmt.formatCellValue(sheet.getRow(9).getCell(1)));
            assertEquals("Bob Lead", fmt.formatCellValue(sheet.getRow(10).getCell(1)));
            assertEquals("Frank Tester", fmt.formatCellValue(sheet.getRow(11).getCell(1)));
            assertEquals("", fmt.formatCellValue(sheet.getRow(12).getCell(1)));
        }
    }

    @Test
    void testDownloadReturns404WhenDbRecordMissingOrPhysicalFileMissing() throws Exception {
        // 1. No DB record -> 404
        mockMvc.perform(get("/api/v1/opportunities/85/team-organization/download"))
                .andExpect(status().isNotFound());

        // 2. POST generates & saves DB + file
        mockMvc.perform(post("/api/v1/opportunities/85/team-organization/generate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(1))
                .andExpect(jsonPath("$.data.opportunityId").value(85))
                .andExpect(jsonPath("$.data.phase").value("Phase-I"))
                .andExpect(jsonPath("$.data.fileType").value("application/vnd.ms-excel"));

        // 3. GET retrieves existing file without regenerating
        clearInvocations(excelService);
        mockMvc.perform(get("/api/v1/opportunities/85/team-organization/download"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/vnd.ms-excel"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"Opportunity_47_Project_Team_Organization.xls\""));
        verify(excelService, never()).generatePhaseOneWorkbook(any(), any(), any());

        // 4. Delete physical file -> GET returns 404 and does NOT regenerate
        Path stored = storageService.resolveStoredFilePath(85L, inMemoryDb.get(85L).getFilePath());
        Files.deleteIfExists(stored);
        assertThrows(ResourceNotFoundException.class, () -> service.downloadPhaseOneFile(85L));
        mockMvc.perform(get("/api/v1/opportunities/85/team-organization/download"))
                .andExpect(status().isNotFound());
        verify(excelService, never()).generatePhaseOneWorkbook(any(), any(), any());
    }
}
