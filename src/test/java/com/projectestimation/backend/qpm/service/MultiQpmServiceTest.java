package com.projectestimation.backend.qpm.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.projectmetrics.repository.ProjectMetricsRepository;
import com.projectestimation.backend.projectmetrics.service.ProjectMetricsExcelParser;
import com.projectestimation.backend.qpm.ai.GeminiQpmOrchestrator;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult.BaselineParameter;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult.BaselineRecommendations;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult.DataAssessment;
import com.projectestimation.backend.qpm.dto.QpmGenerationResponse;
import com.projectestimation.backend.qpm.model.QpmDocument;
import com.projectestimation.backend.qpm.model.QpmStatus;
import com.projectestimation.backend.qpm.repository.QpmDocumentRepository;

@ExtendWith(MockitoExtension.class)
class MultiQpmServiceTest {

    @TempDir
    Path tempStorageRoot;

    @Mock private OpportunityRepository opportunityRepository;
    @Mock private ProjectMetricsRepository projectMetricsRepository;
    @Mock private GeminiQpmOrchestrator geminiQpmOrchestrator;
    @Mock private QpmDocumentRepository qpmDocumentRepository;

    private OpportunityDocumentStorageService storageService;
    private QpmService qpmService;
    private Qpm1Service qpm1Service;

    private final Map<Long, QpmDocument> inMemoryStore = new ConcurrentHashMap<>();
    private final AtomicLong idSeq = new AtomicLong(1);

    private Opportunity opp83;
    private Opportunity opp84;

    @BeforeEach
    void setUp() {
        inMemoryStore.clear();
        idSeq.set(1);

        storageService = new OpportunityDocumentStorageService(opportunityRepository, tempStorageRoot.toString());
        ProjectMetricsExcelParser parser = new ProjectMetricsExcelParser();
        QpmStatisticalEngine statsEngine = new QpmStatisticalEngine();
        QpmExcelGenerator excelGenerator = new QpmExcelGenerator();

        qpmService = new QpmService(
                opportunityRepository,
                projectMetricsRepository,
                storageService,
                parser,
                geminiQpmOrchestrator,
                statsEngine,
                excelGenerator,
                qpmDocumentRepository
        );

        qpm1Service = new Qpm1Service(
                opportunityRepository,
                storageService,
                parser,
                geminiQpmOrchestrator,
                statsEngine,
                excelGenerator
        );

        opp83 = Opportunity.builder().id(83L).opportunityName("Opp_83").clientName("ClientA").build();
        opp84 = Opportunity.builder().id(84L).opportunityName("Opp_84").clientName("ClientB").build();

        lenient().when(opportunityRepository.findById(83L)).thenReturn(Optional.of(opp83));
        lenient().when(opportunityRepository.findById(84L)).thenReturn(Optional.of(opp84));
        lenient().when(opportunityRepository.existsById(83L)).thenReturn(true);
        lenient().when(opportunityRepository.existsById(84L)).thenReturn(true);
        lenient().when(projectMetricsRepository.findByOpportunityId(any())).thenReturn(Optional.empty());

        lenient().when(qpmDocumentRepository.save(any(QpmDocument.class))).thenAnswer(inv -> {
            QpmDocument doc = inv.getArgument(0);
            if (doc.getId() == null) {
                doc.setId(idSeq.getAndIncrement());
            }
            inMemoryStore.put(doc.getId(), doc);
            return doc;
        });

        lenient().when(qpmDocumentRepository.findMaxDocumentSequenceByOpportunityId(anyLong())).thenAnswer(inv -> {
            Long oppId = inv.getArgument(0);
            return inMemoryStore.values().stream()
                    .filter(d -> d.getOpportunity().getId().equals(oppId))
                    .map(QpmDocument::getDocumentSequence)
                    .filter(s -> s != null)
                    .max(Integer::compareTo)
                    .orElse(0);
        });

        lenient().when(qpmDocumentRepository.findByOpportunityIdOrderByGeneratedAtDescIdDesc(anyLong())).thenAnswer(inv -> {
            Long oppId = inv.getArgument(0);
            return inMemoryStore.values().stream()
                    .filter(d -> d.getOpportunity().getId().equals(oppId))
                    .sorted(Comparator.comparing(QpmDocument::getGeneratedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                            .thenComparing(QpmDocument::getId, Comparator.reverseOrder()))
                    .toList();
        });

        lenient().when(qpmDocumentRepository.findByIdAndOpportunityId(anyLong(), anyLong())).thenAnswer(inv -> {
            Long qpmId = inv.getArgument(0);
            Long oppId = inv.getArgument(1);
            QpmDocument doc = inMemoryStore.get(qpmId);
            if (doc != null && doc.getOpportunity().getId().equals(oppId)) {
                return Optional.of(doc);
            }
            return Optional.empty();
        });

        lenient().when(geminiQpmOrchestrator.analyze(any(), any(), anyInt(), anyInt())).thenReturn(buildGeminiStub());
    }

    @Test
    void shouldGenerateMultipleIndependentQpmsListNewestFirstAndRetrieveById() throws Exception {
        byte[] metricsBytes = createSampleSummaryMetricsWorkbook("Opp_83");
        storageService.replaceFile(83L, "Quality", "Opp_83_Project_metrics.xlsx", metricsBytes);

        QpmGenerationResponse first = qpmService.generateQpm(83L, 1, 2);
        Thread.sleep(15);
        QpmGenerationResponse second = qpmService.generateQpm(83L, 1, 3);

        // Distinct DB IDs, sequences, document names, and filenames
        assertNotNull(first.getId());
        assertNotNull(second.getId());
        assertNotEquals(first.getId(), second.getId());
        assertEquals(1, first.getDocumentSequence());
        assertEquals(2, second.getDocumentSequence());
        assertEquals("QPM 001", first.getDocumentName());
        assertEquals("QPM 002", second.getDocumentName());
        assertNotEquals(first.getFileName(), second.getFileName());
        assertEquals(QpmStatus.GENERATED, first.getStatus());
        assertEquals(QpmStatus.GENERATED, second.getStatus());

        // Both physical files exist and were not overwritten
        assertTrue(storageService.exists(83L, first.getFilePath()));
        assertTrue(storageService.exists(83L, second.getFilePath()));

        // Listing returns newest first
        List<QpmGenerationResponse> list83 = qpmService.listQpms(83L);
        assertEquals(2, list83.size());
        assertEquals(second.getId(), list83.get(0).getId());
        assertEquals(first.getId(), list83.get(1).getId());

        // Opportunity with no QPMs returns empty list
        List<QpmGenerationResponse> list84 = qpmService.listQpms(84L);
        assertTrue(list84.isEmpty());

        // Older QPM (QPM 001) can still be retrieved & downloaded by its own ID
        QpmGenerationResponse fetchedFirst = qpmService.getQpmById(83L, first.getId());
        assertEquals("QPM 001", fetchedFirst.getDocumentName());
        assertEquals(first.getFileName(), fetchedFirst.getFileName());

        byte[] firstBytes = qpmService.downloadQpmById(83L, first.getId());
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(firstBytes))) {
            assertEquals(4, wb.getNumberOfSheets());
        }

        // Opportunity-level isolation & invalid ID handling
        assertThrows(ResourceNotFoundException.class, () -> qpmService.getQpmById(84L, first.getId()));
        assertThrows(ResourceNotFoundException.class, () -> qpmService.downloadQpmById(84L, first.getId()));
        assertThrows(ResourceNotFoundException.class, () -> qpmService.getQpmById(83L, 99999L));
    }

    @Test
    void qpm1ShouldRemainIntactAndIndependent() throws Exception {
        byte[] opm1Bytes = createSampleSummaryMetricsWorkbook("Opp_83");
        storageService.replaceFile(83L, "Quality/OPM1", "Opp_83_OPM1.xlsx", opm1Bytes);

        QpmGenerationResponse qpm1Resp = qpm1Service.generateQpm1(83L, 1, 3);
        assertEquals(QpmStatus.GENERATED, qpm1Resp.getStatus());
        assertEquals("Quality/QPM1/QPM1_83.xlsx", qpm1Resp.getFilePath());
        assertTrue(storageService.exists(83L, "Quality/QPM1/QPM1_83.xlsx"));
        verify(qpmDocumentRepository, never()).save(any());
    }

    private byte[] createSampleSummaryMetricsWorkbook(String project) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Summary Project Metrics");
            for (int r = 0; r < 3; r++) {
                sheet.createRow(r);
            }
            writeMetricsRow(sheet.createRow(3), project, "Sprint 1", 50, 50, 0, 250, 248, -0.8, 15, 15, 0.0, 0.30, 0.15);
            writeMetricsRow(sheet.createRow(4), project, "Sprint 2", 50, 52, 4, 250, 260, 4.0, 15, 16, 6.67, 0.45, 0.25);
            writeMetricsRow(sheet.createRow(5), project, "Sprint 3", 50, 51, 2, 250, 253, 1.2, 15, 15, 0.0, 0.40, 0.20);
            writeMetricsRow(sheet.createRow(6), project, "Total", 150, 153, 2, 750, 761, 1.47, 45, 46, 2.22, 0.38, 0.20);

            wb.write(out);
            return out.toByteArray();
        }
    }

    private void writeMetricsRow(
            Row row, String project, String task,
            double origSize, double actSize, double sizeVar,
            double planEff, double actEff, double effVar,
            int planDur, int actDur, double schedVar,
            double preDef, double postDef) {
        row.createCell(0).setCellValue(project);
        row.createCell(1).setCellValue(task);
        row.createCell(2).setCellValue(origSize);
        row.createCell(3).setCellValue(actSize);
        row.createCell(4).setCellValue(sizeVar);
        row.createCell(5).setCellValue(planEff);
        row.createCell(6).setCellValue(planEff);
        row.createCell(7).setCellValue(actEff);
        row.createCell(8).setCellValue(actEff);
        row.createCell(9).setCellValue(effVar);
        row.createCell(10).setCellValue(planDur);
        row.createCell(11).setCellValue(actDur);
        row.createCell(12).setCellValue(schedVar);
        row.createCell(13).setCellValue(actEff > 0 ? actSize / actEff : 0.0);
        row.createCell(14).setCellValue(85.0);
        row.createCell(15).setCellValue(90.0);
        row.createCell(81).setCellValue(preDef);
        row.createCell(82).setCellValue(2);
        row.createCell(83).setCellValue(postDef);
        row.createCell(84).setCellValue(preDef + postDef);
        row.createCell(88).setCellValue(88.0);
    }

    private QpmAnalysisResult buildGeminiStub() {
        return QpmAnalysisResult.builder()
                .dataAssessment(DataAssessment.builder()
                        .completenessStatus("SUFFICIENT")
                        .observationsCount(3)
                        .modelingSuitabilityNotes("3 sprints available")
                        .build())
                .baselineRecommendations(BaselineRecommendations.builder()
                        .y1Quality(BaselineParameter.builder().distributionType("NORMAL").assumedMean(0.20).assumedStdDev(0.05).build())
                        .y2Schedule(BaselineParameter.builder().distributionType("NORMAL").assumedMean(2.22).assumedStdDev(3.85).build())
                        .y3Effort(BaselineParameter.builder().distributionType("NORMAL").assumedMean(1.47).assumedStdDev(2.41).build())
                        .build())
                .simulationAssumptions(List.of("Calibrated from 3 sprint observations."))
                .performancePredictions(List.of("High probability of meeting Y1 quality objective."))
                .build();
    }
}
