package com.projectestimation.backend.qpm.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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
    private static final DateTimeFormatter FILE_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS");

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

        if (startSprint == null || endSprint == null
                || startSprint < 1 || endSprint < startSprint) {
            throw new BadRequestException("Invalid sprint range.");
        }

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

            List<SprintMetricsResponse> allSprints = extractedMetrics != null && extractedMetrics.getSprints() != null
                    ? extractedMetrics.getSprints()
                    : List.of();

            List<SprintMetricsResponse> selectedSprints = allSprints.stream()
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

        // 7. Assign unique sequence, document name, and unique filename (never overwriting earlier QPMs)
        Integer currentMaxSeq = qpmDocumentRepository.findMaxDocumentSequenceByOpportunityId(opportunityId);
        int nextSequence = (currentMaxSeq != null ? currentMaxSeq : 0) + 1;
        String documentName = String.format("QPM %03d", nextSequence);
        String targetFileName = buildUniqueQpmFileName(opportunityId, nextSequence);

        Path savedAbsolutePath;
        String savedRelativePath;
        String savedHash;
        LocalDateTime savedLastModified;
        try {
            savedAbsolutePath = documentStorageService.saveFile(
                    opportunityId, QPM_FOLDER, targetFileName, workbookBytes);
            savedRelativePath = documentStorageService.toOpportunityRelativePath(opportunityId, savedAbsolutePath);
            savedHash = documentStorageService.getFileChecksum(opportunityId, savedRelativePath);
            savedLastModified = documentStorageService.getLastModified(opportunityId, savedRelativePath);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to save physical QPM workbook to storage", ex);
        }

        // 8. Persist new QpmDocument record ONLY after physical workbook is successfully saved;
        //    clean up the physical file if DB persistence fails to avoid orphaned files.
        LocalDateTime now = LocalDateTime.now();
        QpmDocument document = QpmDocument.builder()
                .opportunity(opportunity)
                .documentSequence(nextSequence)
                .documentName(documentName)
                .startSprint(startSprint)
                .endSprint(endSprint)
                .status(QpmStatus.GENERATED)
                .fileName(targetFileName)
                .filePath(savedRelativePath)
                .fileHash(savedHash)
                .fileLastModified(savedLastModified)
                .sourceMetricsFilePath(sourceRelativePath)
                .sourceMetricsFileHash(sourceHash)
                .sprintCount(stats.getSprintCount())
                .dataSufficiencyStatus(stats.getDataSufficiencyStatus())
                .errorMessage(null)
                .generatedAt(now)
                .build();

        QpmDocument savedDoc;
        try {
            savedDoc = qpmDocumentRepository.save(document);
        } catch (RuntimeException dbEx) {
            try {
                Files.deleteIfExists(savedAbsolutePath);
            } catch (IOException cleanupEx) {
                log.warn("Failed to clean up orphaned QPM file {} after DB save failure: {}",
                        savedRelativePath, cleanupEx.getMessage());
            }
            throw dbEx;
        }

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

        return toResponse(savedDoc, opportunity.getOpportunityName(),
                stats.getMonteCarlo().getY1Summary().getObjectiveProbability(),
                stats.getMonteCarlo().getY2Summary().getObjectiveProbability(),
                stats.getMonteCarlo().getY3Summary().getObjectiveProbability(),
                stats.getMonteCarlo().getJointAchievementProbability(),
                warnings);
    }

    public List<QpmGenerationResponse> listQpms(Long opportunityId) {
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));

        List<QpmDocument> docs = qpmDocumentRepository
                .findByOpportunityIdOrderByGeneratedAtDescIdDesc(opportunityId);

        return docs.stream()
                .map(doc -> toResponse(doc, opportunity.getOpportunityName()))
                .toList();
    }

    public QpmGenerationResponse getQpmById(Long opportunityId, Long qpmId) {
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));

        QpmDocument doc = qpmDocumentRepository.findByIdAndOpportunityId(qpmId, opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "QPM document " + qpmId + " not found for opportunity " + opportunityId));

        return toResponse(doc, opportunity.getOpportunityName());
    }

    public QpmGenerationResponse getQpmStatus(Long opportunityId) {
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));

        QpmDocument doc = qpmDocumentRepository
                .findTopByOpportunityIdOrderByGeneratedAtDescIdDesc(opportunityId)
                .orElse(null);

        if (doc == null) {
            return QpmGenerationResponse.builder()
                    .opportunityId(opportunityId)
                    .opportunityName(opportunity.getOpportunityName())
                    .status(QpmStatus.PENDING)
                    .build();
        }

        return toResponse(doc, opportunity.getOpportunityName());
    }

    public byte[] downloadQpmById(Long opportunityId, Long qpmId) throws IOException {
        if (!opportunityRepository.existsById(opportunityId)) {
            throw new ResourceNotFoundException("Opportunity not found: " + opportunityId);
        }

        QpmDocument doc = qpmDocumentRepository.findByIdAndOpportunityId(qpmId, opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "QPM document " + qpmId + " not found for opportunity " + opportunityId));

        String relativePath = doc.getFilePath();
        if (relativePath == null || relativePath.isBlank()
                || !documentStorageService.exists(opportunityId, relativePath)) {
            throw new ResourceNotFoundException(
                    "QPM workbook file not found for QPM " + qpmId + " of opportunity " + opportunityId);
        }

        return documentStorageService.readFile(opportunityId, relativePath);
    }

    public String getQpmDownloadFileName(Long opportunityId, Long qpmId) {
        return qpmDocumentRepository.findByIdAndOpportunityId(qpmId, opportunityId)
                .map(QpmDocument::getFileName)
                .filter(name -> name != null && !name.isBlank())
                .orElse("QPM_" + opportunityId + "_" + qpmId + ".xlsx");
    }

    public byte[] downloadQpm(Long opportunityId) throws IOException {
        if (!opportunityRepository.existsById(opportunityId)) {
            throw new ResourceNotFoundException("Opportunity not found: " + opportunityId);
        }

        QpmDocument doc = qpmDocumentRepository
                .findTopByOpportunityIdAndStatusOrderByGeneratedAtDescIdDesc(opportunityId, QpmStatus.GENERATED)
                .or(() -> qpmDocumentRepository.findTopByOpportunityIdOrderByGeneratedAtDescIdDesc(opportunityId))
                .orElse(null);

        String relativePath = (doc != null && doc.getFilePath() != null && !doc.getFilePath().isBlank())
                ? doc.getFilePath()
                : QPM_FOLDER + "/" + getQpmFileName(opportunityId);

        if (!documentStorageService.exists(opportunityId, relativePath)) {
            throw new ResourceNotFoundException("QPM workbook not found for opportunity: " + opportunityId);
        }

        return documentStorageService.readFile(opportunityId, relativePath);
    }

    public String getQpmFileName(Long opportunityId) {
        return qpmDocumentRepository
                .findTopByOpportunityIdAndStatusOrderByGeneratedAtDescIdDesc(opportunityId, QpmStatus.GENERATED)
                .map(QpmDocument::getFileName)
                .filter(name -> name != null && !name.isBlank())
                .orElse("QPM_" + opportunityId + ".xlsx");
    }

    private String buildUniqueQpmFileName(Long opportunityId, int sequence) {
        String timestamp = LocalDateTime.now().format(FILE_TIMESTAMP);
        String candidate = String.format("QPM_%d_%03d_%s.xlsx", opportunityId, sequence, timestamp);
        if (documentStorageService.exists(opportunityId, QPM_FOLDER + "/" + candidate)) {
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            candidate = String.format("QPM_%d_%03d_%s_%s.xlsx", opportunityId, sequence, timestamp, suffix);
        }
        return candidate;
    }

    private QpmGenerationResponse toResponse(QpmDocument doc, String opportunityName) {
        return toResponse(doc, opportunityName, null, null, null, null, null);
    }

    private QpmGenerationResponse toResponse(
            QpmDocument doc,
            String opportunityName,
            Double y1Prob,
            Double y2Prob,
            Double y3Prob,
            Double jointProb,
            List<String> warnings) {

        Long oppId = doc.getOpportunity().getId();
        QpmStatus effectiveStatus = doc.getStatus();
        if (effectiveStatus == QpmStatus.GENERATED
                && (doc.getFilePath() == null || !documentStorageService.exists(oppId, doc.getFilePath()))) {
            effectiveStatus = QpmStatus.FAILED;
        }

        return QpmGenerationResponse.builder()
                .id(doc.getId())
                .opportunityId(oppId)
                .opportunityName(opportunityName)
                .documentSequence(doc.getDocumentSequence())
                .documentName(doc.getDocumentName())
                .startSprint(doc.getStartSprint())
                .endSprint(doc.getEndSprint())
                .status(effectiveStatus)
                .fileName(doc.getFileName())
                .filePath(doc.getFilePath())
                .fileHash(doc.getFileHash())
                .fileLastModified(doc.getFileLastModified())
                .sourceMetricsFilePath(doc.getSourceMetricsFilePath())
                .sprintCount(doc.getSprintCount())
                .dataSufficiencyStatus(doc.getDataSufficiencyStatus())
                .y1AchievementProbability(y1Prob)
                .y2AchievementProbability(y2Prob)
                .y3AchievementProbability(y3Prob)
                .jointAchievementProbability(jointProb)
                .warnings(warnings)
                .errorMessage(doc.getErrorMessage())
                .generatedAt(doc.getGeneratedAt())
                .build();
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
}
