package com.projectestimation.backend.qpm.service;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.projectestimation.backend.common.exception.AiGenerationFailedException;
import com.projectestimation.backend.common.exception.BadRequestException;
import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.projectmetrics.dto.ProjectMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.SprintMetricsResponse;
import com.projectestimation.backend.projectmetrics.model.ProjectMetrics;
import com.projectestimation.backend.projectmetrics.repository.ProjectMetricsRepository;
import com.projectestimation.backend.projectmetrics.service.ProjectMetricsExcelParser;
import com.projectestimation.backend.qpm.ai.GeminiQpmOrchestrator;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult;
import com.projectestimation.backend.qpm.dto.QpmGenerationResponse;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary;
import com.projectestimation.backend.qpm.model.QpmDocument;
import com.projectestimation.backend.qpm.model.QpmStatus;
import com.projectestimation.backend.qpm.repository.QpmDocumentRepository;

@Service
public class QpmService {

    private static final Logger log = LoggerFactory.getLogger(QpmService.class);
    public static final String QPM_FOLDER = "Quality/QPM";

    private final OpportunityRepository opportunityRepository;
    private final ProjectMetricsRepository projectMetricsRepository;
    private final OpportunityDocumentStorageService documentStorageService;
    private final ProjectMetricsExcelParser projectMetricsExcelParser;
    private final GeminiQpmOrchestrator geminiQpmOrchestrator;
    private final QpmStatisticalEngine statisticalEngine;
    private final QpmExcelGenerator excelGenerator;
    private final QpmDocumentRepository qpmDocumentRepository;

    public QpmService(
            OpportunityRepository opportunityRepository,
            ProjectMetricsRepository projectMetricsRepository,
            OpportunityDocumentStorageService documentStorageService,
            ProjectMetricsExcelParser projectMetricsExcelParser,
            GeminiQpmOrchestrator geminiQpmOrchestrator,
            QpmStatisticalEngine statisticalEngine,
            QpmExcelGenerator excelGenerator,
            QpmDocumentRepository qpmDocumentRepository) {
        this.opportunityRepository = opportunityRepository;
        this.projectMetricsRepository = projectMetricsRepository;
        this.documentStorageService = documentStorageService;
        this.projectMetricsExcelParser = projectMetricsExcelParser;
        this.geminiQpmOrchestrator = geminiQpmOrchestrator;
        this.statisticalEngine = statisticalEngine;
        this.excelGenerator = excelGenerator;
        this.qpmDocumentRepository = qpmDocumentRepository;
    }

    public QpmGenerationResponse generateQpm(
            Long opportunityId,
            Integer startSprint,
            Integer endSprint) {
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));

        QpmDocument document = qpmDocumentRepository.findByOpportunityId(opportunityId)
                .orElseGet(() -> QpmDocument.builder()
                        .opportunity(opportunity)
                        .status(QpmStatus.PENDING)
                        .build());

        if (startSprint == null || endSprint == null
                || startSprint < 1 || endSprint < startSprint) {
            throw new BadRequestException("Invalid sprint range.");
        }
        
        try {
            // 1. Locate physical Summary Metrics Excel file
            String sourceRelativePath = resolveSummaryMetricsRelativePath(opportunity);
            if (!documentStorageService.exists(opportunityId, sourceRelativePath)) {
                throw new ResourceNotFoundException(
                        "Summary Metrics Excel file not found for opportunity " + opportunityId
                                + " at " + sourceRelativePath);
            }

            // 2. Read physical Summary Metrics workbook without modifying it
            byte[] sourceBytes;
            String sourceHash;
            try {
                sourceBytes = documentStorageService.readFile(opportunityId, sourceRelativePath);
                sourceHash = documentStorageService.getFileChecksum(opportunityId, sourceRelativePath);
            } catch (IOException ex) {
                throw new IllegalStateException(
                        "Failed to read physical Summary Metrics Excel file: " + sourceRelativePath, ex);
            }

            // 3. Parse and validate extracted metrics
            ProjectMetricsResponse extractedMetrics;
            try {
                extractedMetrics = projectMetricsExcelParser.parse(sourceBytes);
                
                System.err.println("========== QPM DEBUG START ==========");
                System.err.println("Opportunity ID: " + opportunityId);
                System.err.println("Extracted metrics is null: " + (extractedMetrics == null));

                if (extractedMetrics != null) {
                    System.err.println("Sprint list is null: " + (extractedMetrics.getSprints() == null));

                    if (extractedMetrics.getSprints() != null) {
                        extractedMetrics.getSprints().forEach(s ->
                                System.err.println(
                                        "Task: " + s.getTaskName()
                                        + " | Sprint Number: " + s.getSprintNumber()
                                )
                        );
                    }
                }

                System.err.println("========== QPM DEBUG END ==========");
                
                
                log.warn("QPM parsed sprint records: {}",
                        extractedMetrics.getSprints() == null
                                ? "SPRINT LIST IS NULL"
                                : extractedMetrics.getSprints().stream()
                                        .map(s -> "taskName=" + s.getTaskName()
                                                + ", sprintNumber=" + s.getSprintNumber())
                                        .toList());
                
             // Select only sprint records within the requested inclusive range
                
                log.info("QPM parsed sprint records: {}",
                        extractedMetrics.getSprints().stream()
                                .map(s -> "taskName=" + s.getTaskName()
                                        + ", sprintNumber=" + s.getSprintNumber())
                                .toList());
                
                List<SprintMetricsResponse> selectedSprints = extractedMetrics.getSprints()
                        .stream()
                        .filter(sprint -> sprint.getSprintNumber() != null)
                        .filter(sprint -> sprint.getSprintNumber() >= startSprint
                                && sprint.getSprintNumber() <= endSprint)
                        .toList();

                if (selectedSprints.isEmpty()) {
                    throw new BadRequestException(
                            "No sprint records found between Sprint "
                                    + startSprint + " and Sprint " + endSprint);
                }

                if (selectedSprints.size() != (endSprint - startSprint + 1)) {
                    throw new BadRequestException(
                            "The requested sprint range contains missing sprint records. "
                                    + "Requested: " + startSprint + "-" + endSprint);
                }

                extractedMetrics.setSprints(selectedSprints);
            } catch (IOException ex) {
                throw new BadRequestException(
                        "Summary Metrics Excel file could not be parsed for opportunity " + opportunityId
                                + ": " + ex.getMessage());
            }

            if (extractedMetrics == null
                    || (extractedMetrics.getSummary() == null
                    && (extractedMetrics.getSprints() == null || extractedMetrics.getSprints().isEmpty()))) {
                throw new BadRequestException(
                        "Summary Metrics Excel file contains no valid summary or sprint metrics for opportunity "
                                + opportunityId);
            }

            // 4. Invoke Gemini quantitative analysis (strictly extracted data + QPM instructions, no reference workbook)
            QpmAnalysisResult geminiAnalysis =
                    geminiQpmOrchestrator.analyze(
                            opportunity, extractedMetrics, startSprint, endSprint);

            // 5. Execute Java statistical engine (OLS regression, ANOVA, PPB-LMR, 5,000-trial Monte Carlo)
            QpmStatisticalSummary stats = statisticalEngine.compute(opportunityId, extractedMetrics, geminiAnalysis);

            // 6. Generate QPM Excel workbook using Apache POI
            byte[] workbookBytes;
            try {
                workbookBytes = excelGenerator.generateWorkbook(
                        opportunity, extractedMetrics, geminiAnalysis, stats, sourceRelativePath);
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to generate QPM Excel workbook", ex);
            }

            // 7. Save physically under Quality/QPM/QPM_{opportunityId}.xlsx (backing up any existing file)
            String targetFileName = getQpmFileName(opportunityId);
            String savedRelativePath;
            String savedHash;
            LocalDateTime savedLastModified;
            try {
                savedRelativePath = documentStorageService.replaceFile(
                        opportunityId, QPM_FOLDER, targetFileName, workbookBytes);
                savedHash = documentStorageService.getFileChecksum(opportunityId, savedRelativePath);
                savedLastModified = documentStorageService.getLastModified(opportunityId, savedRelativePath);
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to save physical QPM workbook to storage", ex);
            }

            // 8. Persist metadata ONLY after physical workbook is successfully saved
            LocalDateTime now = LocalDateTime.now();
            document.setStatus(QpmStatus.GENERATED);
            document.setFileName(targetFileName);
            document.setFilePath(savedRelativePath);
            document.setFileHash(savedHash);
            document.setFileLastModified(savedLastModified);
            document.setSourceMetricsFilePath(sourceRelativePath);
            document.setSourceMetricsFileHash(sourceHash);
            document.setSprintCount(stats.getSprintCount());
            document.setDataSufficiencyStatus(stats.getDataSufficiencyStatus());
            document.setErrorMessage(null);
            document.setGeneratedAt(now);

            QpmDocument savedDoc = qpmDocumentRepository.save(document);

            List<String> warnings = new ArrayList<>();
            if (!"SUFFICIENT".equals(stats.getDataSufficiencyStatus())) {
                warnings.add(stats.getSufficiencyMessage());
            }
            if (geminiAnalysis.getDataAssessment() != null
                    && geminiAnalysis.getDataAssessment().getMissingMetrics() != null
                    && !geminiAnalysis.getDataAssessment().getMissingMetrics().isEmpty()) {
                warnings.add("Missing/incomplete metrics noted: "
                        + String.join(", ", geminiAnalysis.getDataAssessment().getMissingMetrics()));
            }

            return QpmGenerationResponse.builder()
                    .opportunityId(opportunityId)
                    .opportunityName(opportunity.getOpportunityName())
                    .status(savedDoc.getStatus())
                    .fileName(savedDoc.getFileName())
                    .filePath(savedDoc.getFilePath())
                    .fileHash(savedDoc.getFileHash())
                    .fileLastModified(savedDoc.getFileLastModified())
                    .sourceMetricsFilePath(savedDoc.getSourceMetricsFilePath())
                    .sprintCount(savedDoc.getSprintCount())
                    .dataSufficiencyStatus(savedDoc.getDataSufficiencyStatus())
                    .y1AchievementProbability(stats.getMonteCarlo().getY1Summary().getObjectiveProbability())
                    .y2AchievementProbability(stats.getMonteCarlo().getY2Summary().getObjectiveProbability())
                    .y3AchievementProbability(stats.getMonteCarlo().getY3Summary().getObjectiveProbability())
                    .jointAchievementProbability(stats.getMonteCarlo().getJointAchievementProbability())
                    .warnings(warnings)
                    .generatedAt(savedDoc.getGeneratedAt())
                    .build();

        } catch (ResourceNotFoundException | BadRequestException | AiGenerationFailedException ex) {
            recordFailureIfPersisted(document, ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            recordFailureIfPersisted(document, ex.getMessage());
            throw ex;
        }
    }

    public QpmGenerationResponse getQpmStatus(Long opportunityId) {
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));

        QpmDocument doc = qpmDocumentRepository.findByOpportunityId(opportunityId).orElse(null);
        if (doc == null) {
            return QpmGenerationResponse.builder()
                    .opportunityId(opportunityId)
                    .opportunityName(opportunity.getOpportunityName())
                    .status(QpmStatus.PENDING)
                    .build();
        }

        QpmStatus effectiveStatus = doc.getStatus();
        if (effectiveStatus == QpmStatus.GENERATED
                && (doc.getFilePath() == null || !documentStorageService.exists(opportunityId, doc.getFilePath()))) {
            effectiveStatus = QpmStatus.FAILED;
        }

        return QpmGenerationResponse.builder()
                .opportunityId(opportunityId)
                .opportunityName(opportunity.getOpportunityName())
                .status(effectiveStatus)
                .fileName(doc.getFileName())
                .filePath(doc.getFilePath())
                .fileHash(doc.getFileHash())
                .fileLastModified(doc.getFileLastModified())
                .sourceMetricsFilePath(doc.getSourceMetricsFilePath())
                .sprintCount(doc.getSprintCount())
                .dataSufficiencyStatus(doc.getDataSufficiencyStatus())
                .errorMessage(doc.getErrorMessage())
                .generatedAt(doc.getGeneratedAt())
                .build();
    }

    public byte[] downloadQpm(Long opportunityId) throws IOException {
        if (!opportunityRepository.existsById(opportunityId)) {
            throw new ResourceNotFoundException("Opportunity not found: " + opportunityId);
        }

        QpmDocument doc = qpmDocumentRepository.findByOpportunityId(opportunityId).orElse(null);
        String relativePath = (doc != null && doc.getFilePath() != null && !doc.getFilePath().isBlank())
                ? doc.getFilePath()
                : QPM_FOLDER + "/" + getQpmFileName(opportunityId);

        if (!documentStorageService.exists(opportunityId, relativePath)) {
            throw new ResourceNotFoundException("QPM workbook not found for opportunity: " + opportunityId);
        }

        return documentStorageService.readFile(opportunityId, relativePath);
    }

    public String getQpmFileName(Long opportunityId) {
        return "QPM_" + opportunityId + ".xlsx";
    }

    private String resolveSummaryMetricsRelativePath(Opportunity opportunity) {
        ProjectMetrics metricsEntity = projectMetricsRepository.findByOpportunityId(opportunity.getId()).orElse(null);
        if (metricsEntity != null && metricsEntity.getFilePath() != null && !metricsEntity.getFilePath().isBlank()) {
            if (documentStorageService.exists(opportunity.getId(), metricsEntity.getFilePath())) {
                return metricsEntity.getFilePath();
            }
        }
        String safeOpportunityName = opportunity.getOpportunityName()
                .trim()
                .replaceAll("[\\\\/:*?\"<>|]", "_");
        return "Quality/" + safeOpportunityName + "_Project_metrics.xlsx";
    }

    private void recordFailureIfPersisted(QpmDocument document, String message) {
        try {
            if (document.getStatus() != QpmStatus.GENERATED) {
                document.setStatus(QpmStatus.FAILED);
            }
            document.setErrorMessage(message != null ? message : "QPM generation failed");
            qpmDocumentRepository.save(document);
        } catch (Exception loggingEx) {
            log.warn("Could not persist QPM failure status for opportunity: {}", loggingEx.getMessage());
        }
    }
}
