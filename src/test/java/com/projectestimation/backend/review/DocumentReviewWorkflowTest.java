package com.projectestimation.backend.review;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectestimation.backend.common.ai.gateway.AiGateway;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.model.ProjectTeam;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.opportunity.repository.ProjectTeamRepository;
import com.projectestimation.backend.review.ai.GeminiReviewOrchestrator;
import com.projectestimation.backend.review.dto.DocumentReviewStatusDto;
import com.projectestimation.backend.review.model.DocumentReview;
import com.projectestimation.backend.review.model.DocumentReviewType;
import com.projectestimation.backend.review.model.ReviewStatus;
import com.projectestimation.backend.review.repository.DocumentReviewRepository;
import com.projectestimation.backend.review.service.DocumentReviewService;
import com.projectestimation.backend.review.service.ReviewDataSheetGenerator;
import com.projectestimation.backend.review.service.ReviewNoteGenerator;
import com.projectestimation.backend.sdd.dto.SddDto;
import com.projectestimation.backend.sdd.model.Sdd;
import com.projectestimation.backend.sdd.repository.SddRepository;
import com.projectestimation.backend.srs.dto.SrsDto;
import com.projectestimation.backend.srs.model.Srs;
import com.projectestimation.backend.srs.repository.SrsRepository;

class DocumentReviewWorkflowTest {

    @TempDir
    Path tempStorageRoot;

    private ObjectMapper objectMapper;
    private DocumentReviewRepository reviewRepository;
    private OpportunityRepository opportunityRepository;
    private ProjectTeamRepository projectTeamRepository;
    private SrsRepository srsRepository;
    private SddRepository sddRepository;
    private AiGateway aiGateway;
    private OpportunityDocumentStorageService storageService;
    private DocumentReviewService reviewService;

    private final Map<String, DocumentReview> reviewStore = new HashMap<>();
    private long idSeq = 1L;
    private Opportunity opp;

    @BeforeEach
    void setUp() throws Exception {
        reviewStore.clear();
        idSeq = 1L;
        objectMapper = new ObjectMapper().findAndRegisterModules();
        reviewRepository = mock(DocumentReviewRepository.class);
        opportunityRepository = mock(OpportunityRepository.class);
        projectTeamRepository = mock(ProjectTeamRepository.class);
        srsRepository = mock(SrsRepository.class);
        sddRepository = mock(SddRepository.class);
        aiGateway = mock(AiGateway.class);

        storageService = new OpportunityDocumentStorageService(opportunityRepository, tempStorageRoot.toString());

        opp = new Opportunity();
        opp.setId(85L);
        opp.setOpportunityName("Opportunity 47");
        opp.setClientName("Acme Corp");

        ProjectTeam team = new ProjectTeam();
        team.setProjectManager("Alice Manager");
        team.setTeamLead("Bob Lead");

        when(opportunityRepository.findById(85L)).thenReturn(Optional.of(opp));
        when(projectTeamRepository.findByOpportunityId(85L)).thenReturn(Optional.of(team));

        SrsDto srsDto = new SrsDto(
                null, null, null, null, null,
                List.of(), null, null, List.of()
        );
        Srs srs = Srs.builder().id(1L).opportunity(opp).srsData(objectMapper.writeValueAsString(srsDto)).build();
        when(srsRepository.findByOpportunityId(85L)).thenReturn(Optional.of(srs));

        SddDto sddDto = new SddDto(
                null, null, List.of(), null, null,
                List.of(), "Architectural Overview", null, null, null, List.of()
        );
        Sdd sdd = Sdd.builder().id(2L).opportunity(opp).sddData(objectMapper.writeValueAsString(sddDto)).build();
        when(sddRepository.findByOpportunityId(85L)).thenReturn(Optional.of(sdd));

        when(reviewRepository.findByOpportunityIdAndDocumentType(any(), any()))
                .thenAnswer(inv -> Optional.ofNullable(reviewStore.get(key(inv.getArgument(0), inv.getArgument(1)))));
        when(reviewRepository.findById(any()))
                .thenAnswer(inv -> {
                    Long id = inv.getArgument(0);
                    return reviewStore.values().stream().filter(r -> id.equals(r.getId())).findFirst();
                });
        when(reviewRepository.save(any(DocumentReview.class)))
                .thenAnswer(inv -> {
                    DocumentReview r = inv.getArgument(0);
                    if (r.getId() == null) r.setId(idSeq++);
                    reviewStore.put(key(r.getOpportunity().getId(), r.getDocumentType()), r);
                    return r;
                });

        reviewService = new DocumentReviewService(
                reviewRepository,
                opportunityRepository,
                projectTeamRepository,
                new ReviewNoteGenerator(),
                new ReviewDataSheetGenerator(),
                new GeminiReviewOrchestrator(aiGateway, objectMapper),
                storageService,
                srsRepository,
                sddRepository,
                null,
                null,
                objectMapper
        );
    }

    private String key(Long oppId, DocumentReviewType type) {
        return oppId + "_" + type.name();
    }

    @Test
    void testSrsAndSddCycle1ImmediatePlusOneDayDateAndCycle2DefectPreservation() throws Exception {
        LocalDateTime genTime = LocalDateTime.of(2026, 12, 2, 10, 0);
        LocalDate expectedReviewDate = LocalDate.of(2026, 12, 3);

        // 1. SRS Cycle 1 immediate
        when(aiGateway.generateJsonContent(anyString(), anyInt())).thenReturn("""
                {
                  "findings": [
                    {"id": 1, "referenceSection": "3.1", "defect": "SRS missing input validation", "recommendation": "Add validation rules", "severity": "Major", "statusAtReview1": "Open"},
                    {"id": 2, "referenceSection": "5.2", "defect": "SRS timeout unspecified", "recommendation": "Define 30s timeout", "severity": "Minor", "statusAtReview1": "Open"}
                  ],
                  "summary": "SRS Cycle 1 complete",
                  "approved": false
                }
                """);

        DocumentReview srsReview = reviewService.initiateCycle1Immediately(opp, DocumentReviewType.SRS, genTime);
        assertEquals(ReviewStatus.COMPLETED, srsReview.getCycle1Status());
        assertEquals(ReviewStatus.COMPLETED, srsReview.getDataSheetStatus());
        assertEquals(ReviewStatus.PENDING, srsReview.getCycle2Status());
        assertEquals(expectedReviewDate, srsReview.getReviewDocumentDate());
        assertNull(srsReview.getFailureReason());
        assertTrue(Files.exists(storageService.resolveStoredFilePath(85L, srsReview.getCycle1FilePath())));
        assertTrue(Files.exists(storageService.resolveStoredFilePath(85L, srsReview.getDataSheetFilePath())));

        // Verify Review Date in SRS Defect Sheet = 03/12/2026 (one calendar day after 02/12/2026)
        byte[] srsSheet1 = reviewService.downloadDataSheet(85L, DocumentReviewType.SRS);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(srsSheet1))) {
            XSSFSheet sheet = wb.getSheetAt(0);
            DataFormatter fmt = new DataFormatter();
            assertTrue(fmt.formatCellValue(sheet.getRow(15).getCell(8)).contains("03/12/2026"));
            assertEquals("SRS missing input validation", fmt.formatCellValue(sheet.getRow(16).getCell(5)));
            assertEquals("SRS timeout unspecified", fmt.formatCellValue(sheet.getRow(17).getCell(5)));
        }

        // 2. SRS Cycle 2 updates defect sheet preserving Cycle 1 findings + adding new finding
        when(aiGateway.generateJsonContent(anyString(), anyInt())).thenReturn("""
                {
                  "findings": [
                    {"id": 1, "referenceSection": "3.1", "defect": "SRS missing input validation", "recommendation": "Add validation rules", "severity": "Major", "statusAtReview1": "Open", "statusAtReview2": "Closed"},
                    {"id": 3, "referenceSection": "6.1", "defect": "SRS audit log retention missing", "recommendation": "Specify 180 days", "severity": "Minor", "statusAtReview1": "N/A", "statusAtReview2": "Open"}
                  ],
                  "summary": "1 resolved, 1 continuing, 1 new",
                  "approved": false
                }
                """);

        reviewService.processDueCycle2(srsReview.getId());
        assertEquals(ReviewStatus.COMPLETED, srsReview.getCycle2Status());
        assertTrue(Files.exists(storageService.resolveStoredFilePath(85L, srsReview.getCycle2FilePath())));

        byte[] srsSheet2 = reviewService.downloadDataSheet(85L, DocumentReviewType.SRS);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(srsSheet2))) {
            XSSFSheet sheet = wb.getSheetAt(0);
            DataFormatter fmt = new DataFormatter();
            // Finding 1 resolved
            assertEquals("SRS missing input validation", fmt.formatCellValue(sheet.getRow(16).getCell(5)));
            assertEquals("Open", fmt.formatCellValue(sheet.getRow(16).getCell(8)));
            assertEquals("Closed", fmt.formatCellValue(sheet.getRow(16).getCell(9)));
            // Finding 2 preserved even though Gemini omitted it -> marked Still Open
            assertEquals("SRS timeout unspecified", fmt.formatCellValue(sheet.getRow(17).getCell(5)));
            assertEquals("Open", fmt.formatCellValue(sheet.getRow(17).getCell(8)));
            assertEquals("Still Open", fmt.formatCellValue(sheet.getRow(17).getCell(9)));
            // Finding 3 newly added
            assertEquals("SRS audit log retention missing", fmt.formatCellValue(sheet.getRow(18).getCell(5)));
            assertEquals("Open", fmt.formatCellValue(sheet.getRow(18).getCell(9)));
        }

        // 3. SDD Cycle 1 & Cycle 2 operate independently (no SRS findings mixed in)
        when(aiGateway.generateJsonContent(anyString(), anyInt())).thenReturn("""
                {
                  "findings": [
                    {"id": 1, "referenceSection": "4.0", "defect": "SDD missing DB index on opp_id", "recommendation": "Add unique index", "severity": "Major", "statusAtReview1": "Open"}
                  ],
                  "summary": "SDD Cycle 1 complete",
                  "approved": false
                }
                """);
        DocumentReview sddReview = reviewService.initiateCycle1Immediately(opp, DocumentReviewType.SDD, genTime);
        assertEquals(ReviewStatus.COMPLETED, sddReview.getCycle1Status());
        assertEquals(expectedReviewDate, sddReview.getReviewDocumentDate());

        byte[] sddSheet = reviewService.downloadDataSheet(85L, DocumentReviewType.SDD);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(sddSheet))) {
            XSSFSheet sheet = wb.getSheetAt(0);
            DataFormatter fmt = new DataFormatter();
            assertEquals("SDD missing DB index on opp_id", fmt.formatCellValue(sheet.getRow(16).getCell(5)));
            assertNull(sheet.getRow(17)); // No SRS findings in SDD sheet
        }

        // Duplicate generation reuses same DB record
        DocumentReview reinit = reviewService.initiateCycle1Immediately(opp, DocumentReviewType.SDD, genTime);
        assertEquals(sddReview.getId(), reinit.getId());
    }

    @Test
    void testCycle2BlockedUntilCycle1CompletesAndGeminiFailureIsRetryable() {
        LocalDateTime genTime = LocalDateTime.of(2026, 12, 2, 10, 0);

        // Gemini fails during Cycle 1
        when(aiGateway.generateJsonContent(anyString(), anyInt()))
                .thenThrow(new RuntimeException("Gemini 503 unavailable"));

        DocumentReview failed = reviewService.initiateCycle1Immediately(opp, DocumentReviewType.SRS, genTime);
        assertEquals(ReviewStatus.FAILED, failed.getCycle1Status());
        assertEquals(ReviewStatus.FAILED, failed.getDataSheetStatus());
        assertNotNull(failed.getFailureReason());
        assertTrue(failed.getFailureReason().contains("503"));

        DocumentReviewStatusDto statusDto = reviewService.getReviewStatus(85L, DocumentReviewType.SRS);
        assertEquals(ReviewStatus.FAILED, statusDto.getCycle1Status());
        assertEquals(failed.getFailureReason(), statusDto.getFailureReason());

        // Cycle 2 must NOT execute while Cycle 1 is FAILED
        reviewService.processDueCycle2(failed.getId());
        assertEquals(ReviewStatus.PENDING, failed.getCycle2Status());

        // Retry succeeds when Gemini recovers
        org.mockito.Mockito.doReturn("""
                {
                  "findings": [
                    {"id": 1, "referenceSection": "2.1", "defect": "Retry finding", "recommendation": "Fix it", "severity": "Minor", "statusAtReview1": "Open"}
                  ],
                  "summary": "Recovered",
                  "approved": false
                }
                """).when(aiGateway).generateJsonContent(anyString(), anyInt());
        reviewService.processDueCycle1(failed.getId());
        assertEquals(ReviewStatus.COMPLETED, failed.getCycle1Status());
        assertEquals(ReviewStatus.COMPLETED, failed.getDataSheetStatus());
        assertNull(failed.getFailureReason());
    }
}
