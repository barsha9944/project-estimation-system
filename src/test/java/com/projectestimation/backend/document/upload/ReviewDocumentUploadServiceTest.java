package com.projectestimation.backend.document.upload;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.common.sync.DocumentChangeEvent;
import com.projectestimation.backend.common.sync.DocumentSyncService;
import com.projectestimation.backend.dar.model.Dar;
import com.projectestimation.backend.dar.repository.DarRepository;
import com.projectestimation.backend.dar.review.entity.DarReview;
import com.projectestimation.backend.dar.review.repository.DarReviewRepository;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.pmp.model.Pmp;
import com.projectestimation.backend.pmp.repository.PmpRepository;
import com.projectestimation.backend.pmp.review.entity.PmpReview;
import com.projectestimation.backend.pmp.review.entity.PmpReviewDocument;
import com.projectestimation.backend.pmp.review.repository.PmpReviewDocumentRepository;
import com.projectestimation.backend.pmp.review.repository.PmpReviewRepository;
import com.projectestimation.backend.review.model.DocumentReview;
import com.projectestimation.backend.review.model.DocumentReviewType;
import com.projectestimation.backend.review.model.DocumentReviewVersion;
import com.projectestimation.backend.review.repository.DocumentReviewRepository;
import com.projectestimation.backend.review.repository.DocumentReviewVersionRepository;
import com.projectestimation.backend.sdd.repository.SddRepository;
import com.projectestimation.backend.srs.model.Srs;
import com.projectestimation.backend.srs.repository.SrsRepository;

@ExtendWith(MockitoExtension.class)
class ReviewDocumentUploadServiceTest {

    @TempDir
    Path tempRoot;

    @Mock private OpportunityRepository opportunityRepository;
    @Mock private OpportunityDocumentStorageService documentStorageService;
    @Mock private DocumentSyncService documentSyncService;
    @Mock private SrsRepository srsRepository;
    @Mock private SddRepository sddRepository;
    @Mock private PmpRepository pmpRepository;
    @Mock private DarRepository darRepository;
    @Mock private DocumentReviewRepository documentReviewRepository;
    @Mock private DocumentReviewVersionRepository documentReviewVersionRepository;
    @Mock private PmpReviewRepository pmpReviewRepository;
    @Mock private PmpReviewDocumentRepository pmpReviewDocumentRepository;
    @Mock private DarReviewRepository darReviewRepository;

    private ReviewDocumentUploadService service;
    private Opportunity opportunity;
    private Path projectRoot;

    @BeforeEach
    void setUp() throws Exception {
        projectRoot = tempRoot.resolve("opp_21");
        Files.createDirectories(projectRoot);
        opportunity = Opportunity.builder()
                .id(21L)
                .opportunityName("Review Opp 21")
                .projectFolderPath(projectRoot.toString())
                .build();

        lenient().when(opportunityRepository.findById(21L)).thenReturn(Optional.of(opportunity));
        lenient().when(documentStorageService.resolveStoredFilePath(eq(21L), anyString()))
                .thenAnswer(inv -> projectRoot.resolve((String) inv.getArgument(1)).normalize());
        lenient().when(documentStorageService.backupExistingFile(eq(21L), any(Path.class)))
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

        service = new ReviewDocumentUploadService(
                opportunityRepository,
                documentStorageService,
                documentSyncService,
                srsRepository,
                sddRepository,
                pmpRepository,
                darRepository,
                documentReviewRepository,
                documentReviewVersionRepository,
                pmpReviewRepository,
                pmpReviewDocumentRepository,
                darReviewRepository
        );
    }

    private byte[] docx(String text) throws Exception {
        try (XWPFDocument d = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            d.createParagraph().createRun().setText(text);
            d.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void srsCycle1AndCycle2RetainIndependentHistoriesWithoutCrossCopying() throws Exception {
        Srs activeSrs = Srs.builder().id(50L).opportunity(opportunity).versionNumber(2).recordStatus("ACTIVE").build();
        when(srsRepository.findByOpportunityId(21L)).thenReturn(Optional.of(activeSrs));
        when(srsRepository.findById(50L)).thenReturn(Optional.of(activeSrs));

        List<DocumentReviewVersion> slotVersions = new ArrayList<>();
        AtomicLong seq = new AtomicLong(1);
        when(documentReviewVersionRepository.findAllActiveByOpportunityModuleAndType(eq(21L), eq("SRS"), anyString()))
                .thenAnswer(inv -> {
                    String rt = inv.getArgument(2);
                    return slotVersions.stream()
                            .filter(v -> "ACTIVE".equals(v.getRecordStatus()) && rt.equals(v.getReviewType()))
                            .toList();
                });
        when(documentReviewVersionRepository.findHistory(eq(21L), eq("SRS"), any()))
                .thenAnswer(inv -> {
                    String rt = inv.getArgument(2);
                    return slotVersions.stream()
                            .filter(v -> rt == null || rt.equals(v.getReviewType()))
                            .toList();
                });
        when(documentReviewVersionRepository.findActive(eq(21L), eq("SRS"), anyString()))
                .thenAnswer(inv -> {
                    String rt = inv.getArgument(2);
                    return slotVersions.stream()
                            .filter(v -> "ACTIVE".equals(v.getRecordStatus()) && rt.equals(v.getReviewType()))
                            .findFirst();
                });
        when(documentReviewVersionRepository.save(any(DocumentReviewVersion.class))).thenAnswer(inv -> {
            DocumentReviewVersion v = inv.getArgument(0);
            if (v.getId() == null) {
                v.setId(seq.getAndIncrement());
                slotVersions.add(0, v);
            }
            return v;
        });

        List<DocumentReview> docReviews = new ArrayList<>();
        when(documentReviewRepository.findByOpportunityIdAndDocumentType(21L, DocumentReviewType.SRS))
                .thenAnswer(inv -> docReviews.stream().filter(r -> "ACTIVE".equals(r.getRecordStatus())).findFirst());
        when(documentReviewRepository.save(any(DocumentReview.class))).thenAnswer(inv -> {
            DocumentReview r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(90L);
                docReviews.add(r);
            }
            return r;
        });

        byte[] c1v1 = docx("Cycle 1 v1");
        byte[] c2v1 = docx("Cycle 2 v1");
        byte[] c1v2 = docx("Cycle 1 v2");

        ReviewVersionHistoryDto r1 = service.uploadReview(21L, "SRS", "CYCLE1",
                new MockMultipartFile("file", "C1_v1.docx", OpportunityDocumentUploadService.DOCX_MIME_TYPE, c1v1));
        ReviewVersionHistoryDto r2 = service.uploadReview(21L, "SRS", "CYCLE2",
                new MockMultipartFile("file", "C2_v1.docx", OpportunityDocumentUploadService.DOCX_MIME_TYPE, c2v1));
        ReviewVersionHistoryDto r3 = service.uploadReview(21L, "SRS", "CYCLE1",
                new MockMultipartFile("file", "C1_v2.docx", OpportunityDocumentUploadService.DOCX_MIME_TYPE, c1v2));

        assertEquals(1, r1.versionNumber());
        assertEquals(1, r2.versionNumber());
        assertEquals(2, r3.versionNumber());
        assertEquals(50L, r3.documentRecordId());
        assertEquals(2, r3.documentVersion());

        List<ReviewVersionHistoryDto> c1History = service.getReviewHistory(21L, "SRS", "CYCLE1");
        List<ReviewVersionHistoryDto> c2History = service.getReviewHistory(21L, "SRS", "CYCLE2");
        assertEquals(2, c1History.size());
        assertEquals(1, c2History.size());
        assertTrue(c2History.get(0).active());
        assertFalse(c1History.stream().filter(h -> h.recordId().equals(r1.recordId())).findFirst().orElseThrow().active());
        assertTrue(c1History.stream().filter(h -> h.recordId().equals(r3.recordId())).findFirst().orElseThrow().active());

        assertArrayEquals(c1v2, service.loadReviewFile(21L, "SRS", "CYCLE1", null).bytes());
        assertArrayEquals(c2v1, service.loadReviewFile(21L, "SRS", "CYCLE2", null).bytes());
        verify(documentSyncService, times(3)).publishEvent(any(DocumentChangeEvent.class));
    }

    @Test
    void rejectsCrossOpportunityAndWrongModuleReviewAccess() throws Exception {
        DocumentReviewVersion foreignReview = DocumentReviewVersion.builder()
                .id(999L)
                .opportunityId(99L)
                .documentModule("SRS")
                .reviewType("CYCLE1")
                .filePath("Baseline/SRS/Review/secret.docx")
                .recordStatus("ACTIVE")
                .build();
        when(documentReviewVersionRepository.findById(999L)).thenReturn(Optional.of(foreignReview));

        assertThrows(ResourceNotFoundException.class,
                () -> service.loadReviewFile(21L, "SRS", "CYCLE1", 999L));

        DocumentReviewVersion wrongSlot = DocumentReviewVersion.builder()
                .id(998L)
                .opportunityId(21L)
                .documentModule("SRS")
                .reviewType("CYCLE2")
                .filePath("Baseline/SRS/Review/c2.docx")
                .recordStatus("ACTIVE")
                .build();
        when(documentReviewVersionRepository.findById(998L)).thenReturn(Optional.of(wrongSlot));

        assertThrows(ResourceNotFoundException.class,
                () -> service.loadReviewFile(21L, "SRS", "CYCLE1", 998L));
    }

    @Test
    void pmpReviewUploadDeactivatesPreviousAndPreservesHistory() throws Exception {
        Pmp activePmp = Pmp.builder().id(60L).opportunity(opportunity).versionNumber(1).recordStatus("ACTIVE").build();
        when(pmpRepository.findByOpportunityId(21L)).thenReturn(Optional.of(activePmp));
        lenient().when(pmpRepository.findById(60L)).thenReturn(Optional.of(activePmp));

        PmpReview review = new PmpReview();
        review.setOpportunityId(21L);
        review.setRecordStatus("ACTIVE");
        when(pmpReviewRepository.findByOpportunityId(21L)).thenReturn(Optional.of(review));

        List<PmpReviewDocument> docs = new ArrayList<>();
        PmpReviewDocument oldDoc = new PmpReviewDocument();
        oldDoc.setReview(review);
        oldDoc.setDocumentType("REVIEW_NOTE");
        oldDoc.setVersionNumber(1);
        oldDoc.setRecordStatus("ACTIVE");
        oldDoc.setFilePath("Baseline/PMP/Review/old_note.docx");
        docs.add(oldDoc);

        when(pmpReviewDocumentRepository.findByReviewId(review.getId())).thenAnswer(inv -> docs);
        when(pmpReviewDocumentRepository.save(any(PmpReviewDocument.class))).thenAnswer(inv -> {
            PmpReviewDocument d = inv.getArgument(0);
            if (!docs.contains(d)) {
                docs.add(d);
            }
            return d;
        });

        byte[] newNote = docx("PMP Review Note v2");
        ReviewVersionHistoryDto res = service.uploadReview(21L, "PMP", "REVIEW_NOTE",
                new MockMultipartFile("file", "PMP_Note_v2.docx", OpportunityDocumentUploadService.DOCX_MIME_TYPE, newNote));

        assertEquals(2, res.versionNumber());
        assertEquals(60L, res.documentRecordId());
        assertEquals("INACTIVE", oldDoc.getRecordStatus());
        assertArrayEquals(newNote, service.loadReviewFile(21L, "PMP", "REVIEW_NOTE", null).bytes());
    }

    @Test
    void darReviewUploadInsertsNewActiveReviewAndPreservesHistory() throws Exception {
        Dar activeDar = new Dar();
        activeDar.setOpportunityId(21L);
        activeDar.setVersionNumber(3);
        when(darRepository.findByOpportunityId(21L)).thenReturn(Optional.of(activeDar));

        List<DarReview> reviews = new ArrayList<>();
        DarReview prev = new DarReview();
        prev.setId(70L);
        prev.setOpportunityId(21L);
        prev.setRecordStatus("ACTIVE");
        prev.setVersionNumber(1);
        reviews.add(prev);

        when(darReviewRepository.findAllActiveByOpportunityId(21L))
                .thenAnswer(inv -> reviews.stream().filter(r -> "ACTIVE".equals(r.getRecordStatus())).toList());
        when(darReviewRepository.findHistoryByOpportunityId(21L)).thenAnswer(inv -> reviews);
        when(darReviewRepository.findByOpportunityId(21L))
                .thenAnswer(inv -> reviews.stream().filter(r -> "ACTIVE".equals(r.getRecordStatus())).findFirst());
        when(darReviewRepository.save(any(DarReview.class))).thenAnswer(inv -> {
            DarReview saved = inv.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(71L);
                reviews.add(0, saved);
            }
            return saved;
        });

        byte[] darBytes = docx("DAR Review v2");
        MockMultipartFile file = new MockMultipartFile(
                "file", "DAR_Review_v2.docx", OpportunityDocumentUploadService.DOCX_MIME_TYPE, darBytes);

        ReviewVersionHistoryDto res = service.uploadReview(21L, "DAR", "DAR_REVIEW", file);

        assertEquals(71L, res.recordId());
        assertEquals(2, res.versionNumber());
        assertEquals(3, res.documentVersion());
        assertEquals("INACTIVE", prev.getRecordStatus());
        assertArrayEquals(darBytes, service.loadReviewFile(21L, "DAR", "DAR_REVIEW", null).bytes());
    }
}
