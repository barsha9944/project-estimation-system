package com.projectestimation.backend.document.upload;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import com.projectestimation.backend.car.model.CarAnalysis;
import com.projectestimation.backend.car.repository.CarAnalysisRepository;
import com.projectestimation.backend.common.exception.BadRequestException;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.common.sync.DocumentChangeEvent;
import com.projectestimation.backend.common.sync.DocumentSyncService;
import com.projectestimation.backend.dar.repository.DarRepository;
import com.projectestimation.backend.dar.review.repository.DarReviewRepository;
import com.projectestimation.backend.estimation.repository.EstimationAnalysisRepository;
import com.projectestimation.backend.mom.model.Mom;
import com.projectestimation.backend.mom.repository.MomRepository;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.pmp.model.Pmp;
import com.projectestimation.backend.pmp.repository.PmpRepository;
import com.projectestimation.backend.pmp.review.entity.PmpReview;
import com.projectestimation.backend.pmp.review.repository.PmpReviewDocumentRepository;
import com.projectestimation.backend.pmp.review.repository.PmpReviewRepository;
import com.projectestimation.backend.projectmetrics.repository.ProjectMetricsRepository;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleRepository;
import com.projectestimation.backend.proposal.repository.ProposalRepository;
import com.projectestimation.backend.psr.repository.ProjectStatusReportRepository;
import com.projectestimation.backend.qpm.repository.QpmDocumentRepository;
import com.projectestimation.backend.review.repository.DocumentReviewRepository;
import com.projectestimation.backend.review.repository.DocumentReviewVersionRepository;
import com.projectestimation.backend.rtm.model.Rtm;
import com.projectestimation.backend.rtm.repository.RtmRepository;
import com.projectestimation.backend.sdd.repository.SddRepository;
import com.projectestimation.backend.srs.repository.SrsRepository;
import com.projectestimation.backend.teamorganization.repository.ProjectTeamOrganizationRepository;
import com.projectestimation.backend.testcase.repository.TestCaseRepository;

@ExtendWith(MockitoExtension.class)
class OpportunityDocumentUploadServiceTest {

    @TempDir
    Path tempRoot;

    @Mock private OpportunityRepository opportunityRepository;
    @Mock private OpportunityDocumentStorageService documentStorageService;
    @Mock private DocumentSyncService documentSyncService;
    @Mock private OpportunityDocumentSourceRepository documentSourceRepository;

    @Mock private SrsRepository srsRepository;
    @Mock private SddRepository sddRepository;
    @Mock private PmpRepository pmpRepository;
    @Mock private RtmRepository rtmRepository;
    @Mock private DarRepository darRepository;
    @Mock private ProjectScheduleRepository projectScheduleRepository;
    @Mock private ProjectMetricsRepository projectMetricsRepository;
    @Mock private EstimationAnalysisRepository estimationAnalysisRepository;
    @Mock private ProjectTeamOrganizationRepository projectTeamOrganizationRepository;
    @Mock private TestCaseRepository testCaseRepository;
    @Mock private DocumentReviewRepository documentReviewRepository;

    @Mock private MomRepository momRepository;
    @Mock private ProjectStatusReportRepository projectStatusReportRepository;
    @Mock private QpmDocumentRepository qpmDocumentRepository;
    @Mock private CarAnalysisRepository carAnalysisRepository;
    @Mock private ProposalRepository proposalRepository;
    @Mock private PmpReviewRepository pmpReviewRepository;
    @Mock private PmpReviewDocumentRepository pmpReviewDocumentRepository;
    @Mock private DarReviewRepository darReviewRepository;
    @Mock private DocumentReviewVersionRepository documentReviewVersionRepository;

    private OpportunityDocumentUploadService service;
    private Opportunity opportunity;
    private Path projectRoot;

    @BeforeEach
    void setUp() throws Exception {
        projectRoot = tempRoot.resolve("opp_14");
        Files.createDirectories(projectRoot);

        opportunity = Opportunity.builder()
                .id(14L)
                .opportunityName("Test Project 14")
                .clientName("Acme")
                .projectFolderPath(projectRoot.toString())
                .build();

        lenient().when(opportunityRepository.findById(14L)).thenReturn(Optional.of(opportunity));
        lenient().when(documentStorageService.resolveStoredFilePath(eq(14L), anyString()))
                .thenAnswer(inv -> projectRoot.resolve((String) inv.getArgument(1)).normalize());
        lenient().when(documentStorageService.backupExistingFile(eq(14L), any(Path.class)))
                .thenAnswer(inv -> {
                    Path existing = inv.getArgument(1);
                    if (Files.exists(existing)) {
                        Path backupDir = projectRoot.resolve("Backup");
                        Files.createDirectories(backupDir);
                        Path backupTarget = backupDir.resolve(existing.getFileName().toString() + ".bak");
                        Files.copy(existing, backupTarget);
                        return backupTarget;
                    }
                    return null;
                });

        service = new OpportunityDocumentUploadService(
                opportunityRepository,
                documentStorageService,
                documentSyncService,
                documentSourceRepository,
                srsRepository,
                sddRepository,
                pmpRepository,
                rtmRepository,
                darRepository,
                projectScheduleRepository,
                projectMetricsRepository,
                estimationAnalysisRepository,
                projectTeamOrganizationRepository,
                testCaseRepository,
                documentReviewRepository,
                momRepository,
                projectStatusReportRepository,
                qpmDocumentRepository,
                carAnalysisRepository,
                proposalRepository,
                pmpReviewRepository,
                pmpReviewDocumentRepository,
                darReviewRepository,
                documentReviewVersionRepository
        );
    }

    private byte[] createValidDocxBytes(String text) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.createParagraph().createRun().setText(text);
            doc.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void singleDocReplacementMarksPreviousInactiveAndInsertsNewActiveRecord() throws Exception {
        List<Pmp> allPmps = new ArrayList<>();
        AtomicReference<OpportunityDocumentSource> storedSource = new AtomicReference<>();

        Pmp existingGenerated = Pmp.builder()
                .id(101L)
                .opportunity(opportunity)
                .filePath("Baseline/PMP/Generated_PMP.docx")
                .fileHash("old-generated-hash")
                .recordStatus("ACTIVE")
                .versionNumber(1)
                .build();
        Path oldFile = projectRoot.resolve("Baseline/PMP/Generated_PMP.docx");
        Files.createDirectories(oldFile.getParent());
        Files.write(oldFile, createValidDocxBytes("Original Generated PMP"));
        allPmps.add(existingGenerated);

        PmpReview oldReview = new PmpReview();
        oldReview.setOpportunityId(14L);
        oldReview.setRecordStatus("ACTIVE");
        when(pmpReviewRepository.findAllActiveByOpportunityId(14L)).thenReturn(List.of(oldReview));

        when(pmpRepository.findAllActiveByOpportunityId(14L)).thenAnswer(inv ->
                allPmps.stream().filter(p -> "ACTIVE".equals(p.getRecordStatus())).toList());
        when(pmpRepository.findHistoryByOpportunityId(14L)).thenAnswer(inv -> allPmps);
        when(pmpRepository.findByOpportunityId(14L)).thenAnswer(inv ->
                allPmps.stream().filter(p -> "ACTIVE".equals(p.getRecordStatus())).findFirst());
        when(pmpRepository.save(any(Pmp.class))).thenAnswer(inv -> {
            Pmp saved = inv.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(102L);
                allPmps.add(saved);
            }
            return saved;
        });
        when(documentSourceRepository.findByOpportunityIdAndModuleName(14L, "PMP"))
                .thenAnswer(inv -> Optional.ofNullable(storedSource.get()));
        when(documentSourceRepository.save(any(OpportunityDocumentSource.class))).thenAnswer(inv -> {
            OpportunityDocumentSource s = inv.getArgument(0);
            storedSource.set(s);
            return s;
        });

        byte[] uploadedBytes = createValidDocxBytes("Uploaded Custom PMP v2");
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "Custom_PMP_v2.docx",
                OpportunityDocumentUploadService.DOCX_MIME_TYPE,
                uploadedBytes
        );

        DocumentUploadResponse response = service.uploadDocument(14L, "PMP", file);

        assertEquals("REPLACED_WITH_NEW_VERSION", response.operation());
        assertEquals(102L, response.recordId());
        assertEquals("INACTIVE", existingGenerated.getRecordStatus());
        assertEquals("INACTIVE", oldReview.getRecordStatus());
        assertEquals(2, allPmps.size());
        Pmp newActive = allPmps.get(1);
        assertEquals("ACTIVE", newActive.getRecordStatus());
        assertEquals(2, newActive.getVersionNumber());
        assertEquals("Baseline/PMP/Custom_PMP_v2.docx", newActive.getFilePath());
        assertTrue(Files.exists(projectRoot.resolve("Backup/Generated_PMP.docx.bak")));
        verify(documentSyncService, times(1)).publishEvent(any(DocumentChangeEvent.class));

        CurrentDocumentInfoDto currentInfo = service.getCurrentDocumentInfo(14L, "PMP");
        assertTrue(currentInfo.uploadedCurrent());
        assertTrue(currentInfo.hasFile());
        assertEquals(102L, currentInfo.recordId());
        assertEquals("Custom_PMP_v2.docx", currentInfo.fileName());

        OpportunityDocumentUploadService.DownloadableDocument downloaded =
                service.loadCurrentDocumentFile(14L, "PMP", null);
        assertArrayEquals(uploadedBytes, downloaded.bytes());

        // Simulate subsequent PMP generation creating a newer ACTIVE record
        Path regeneratedPath = projectRoot.resolve("Baseline/PMP/Generated_PMP_new.docx");
        Files.write(regeneratedPath, createValidDocxBytes("Regenerated PMP"));
        newActive.setRecordStatus("INACTIVE");
        Pmp regen = Pmp.builder()
                .id(103L)
                .opportunity(opportunity)
                .filePath("Baseline/PMP/Generated_PMP_new.docx")
                .fileHash("new-generated-hash")
                .recordStatus("ACTIVE")
                .versionNumber(3)
                .build();
        allPmps.add(regen);

        CurrentDocumentInfoDto afterRegenerate = service.getCurrentDocumentInfo(14L, "PMP");
        assertFalse(afterRegenerate.uploadedCurrent());
    }

    @Test
    void multiDocUploadInsertsNewRecordsAndPreservesPrevious() throws Exception {
        List<Mom> momList = new ArrayList<>();
        when(momRepository.findByOpportunityIdOrderByMeetingSequenceAsc(14L)).thenAnswer(inv -> momList);
        when(momRepository.save(any(Mom.class))).thenAnswer(inv -> {
            Mom m = inv.getArgument(0);
            if (m.getId() == null) {
                m.setId((long) (momList.size() + 1));
            }
            momList.add(m);
            return m;
        });
        when(documentSourceRepository.findByOpportunityIdAndModuleName(14L, "MOM")).thenReturn(Optional.empty());
        when(documentSourceRepository.save(any(OpportunityDocumentSource.class))).thenAnswer(inv -> inv.getArgument(0));

        MockMultipartFile mom1 = new MockMultipartFile(
                "file", "MOM_01.docx", OpportunityDocumentUploadService.DOCX_MIME_TYPE, createValidDocxBytes("MOM 1"));
        MockMultipartFile mom2 = new MockMultipartFile(
                "file", "MOM_02.docx", OpportunityDocumentUploadService.DOCX_MIME_TYPE, createValidDocxBytes("MOM 2"));

        DocumentUploadResponse r1 = service.uploadDocument(14L, "MOM", mom1);
        DocumentUploadResponse r2 = service.uploadDocument(14L, "MOM", mom2);

        assertEquals("INSERTED_NEW", r1.operation());
        assertEquals("INSERTED_NEW", r2.operation());
        assertEquals(2, momList.size());
        assertNotEquals(r1.recordId(), r2.recordId());
        assertTrue(Files.exists(projectRoot.resolve(r1.relativePath())));
        assertTrue(Files.exists(projectRoot.resolve(r2.relativePath())));
    }

    @Test
    void rejectsCorruptedDocxUnsupportedExtensionAndEmptyFile() {
        MockMultipartFile corruptedDocx = new MockMultipartFile(
                "file",
                "broken.docx",
                OpportunityDocumentUploadService.DOCX_MIME_TYPE,
                "not a real zip or docx".getBytes(StandardCharsets.UTF_8)
        );
        assertThrows(BadRequestException.class, () -> service.uploadDocument(14L, "SRS", corruptedDocx));

        MockMultipartFile wrongExtForMetrics = new MockMultipartFile(
                "file",
                "metrics.docx",
                OpportunityDocumentUploadService.DOCX_MIME_TYPE,
                "dummy".getBytes(StandardCharsets.UTF_8)
        );
        assertThrows(BadRequestException.class, () -> service.uploadDocument(14L, "PROJECT_METRICS", wrongExtForMetrics));

        MockMultipartFile emptyFile = new MockMultipartFile(
                "file",
                "empty.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                new byte[0]
        );
        assertThrows(BadRequestException.class, () -> service.uploadDocument(14L, "RTM", emptyFile));
    }

    @Test
    void multiDocCarUploadAndCurrentResolution() throws Exception {
        List<CarAnalysis> cars = new ArrayList<>();
        when(carAnalysisRepository.findByOpportunityIdOrderByCreatedAtDesc(14L)).thenAnswer(inv -> cars);
        when(carAnalysisRepository.save(any(CarAnalysis.class))).thenAnswer(inv -> {
            CarAnalysis c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId((long) (cars.size() + 50));
            }
            cars.add(0, c);
            return c;
        });
        AtomicReference<OpportunityDocumentSource> carSource = new AtomicReference<>();
        when(documentSourceRepository.findByOpportunityIdAndModuleName(14L, "CAR"))
                .thenAnswer(inv -> Optional.ofNullable(carSource.get()));
        when(documentSourceRepository.save(any(OpportunityDocumentSource.class))).thenAnswer(inv -> {
            carSource.set(inv.getArgument(0));
            return carSource.get();
        });

        byte[] carBytes = createValidDocxBytes("CAR Analysis Report");
        MockMultipartFile carFile = new MockMultipartFile(
                "file", "CAR_Report.docx", OpportunityDocumentUploadService.DOCX_MIME_TYPE, carBytes);

        DocumentUploadResponse res = service.uploadDocument(14L, "CAR", carFile);
        assertEquals("INSERTED_NEW", res.operation());

        CurrentDocumentInfoDto info = service.getCurrentDocumentInfo(14L, "CAR");
        assertTrue(info.uploadedCurrent());
        assertEquals("CAR_Report.docx", info.fileName());
        assertArrayEquals(carBytes, service.loadCurrentDocumentFile(14L, "CAR", null).bytes());
    }
}
