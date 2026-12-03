package com.projectestimation.backend.qpm.service;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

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
import com.projectestimation.backend.projectmetrics.service.ProjectMetricsExcelParser;
import com.projectestimation.backend.qpm.ai.GeminiQpmOrchestrator;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult;
import com.projectestimation.backend.qpm.dto.QpmGenerationResponse;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary;
import com.projectestimation.backend.qpm.model.QpmStatus;

/**
 * Independent QPM1 workflow.
 *
 * Source: latest .xlsx file in the opportunity's OPM1 folder.
 * Output: QPM1/QPM1_{opportunityId}.xlsx.
 *
 * This service deliberately does not read or write QpmDocument, so it cannot
 * overwrite the existing QPM metadata record.
 */
@Service
public class Qpm1Service {

    private static final Logger log = LoggerFactory.getLogger(Qpm1Service.class);

    public static final String QPM1_SOURCE_FOLDER = "Quality/OPM1";
    public static final String QPM1_OUTPUT_FOLDER = "Quality/QPM1";

    private final OpportunityRepository opportunityRepository;
    private final OpportunityDocumentStorageService documentStorageService;
    private final ProjectMetricsExcelParser projectMetricsExcelParser;
    private final GeminiQpmOrchestrator geminiQpmOrchestrator;
    private final QpmStatisticalEngine statisticalEngine;
    private final QpmExcelGenerator excelGenerator;

    public Qpm1Service(
            OpportunityRepository opportunityRepository,
            OpportunityDocumentStorageService documentStorageService,
            ProjectMetricsExcelParser projectMetricsExcelParser,
            GeminiQpmOrchestrator geminiQpmOrchestrator,
            QpmStatisticalEngine statisticalEngine,
            QpmExcelGenerator excelGenerator) {
        this.opportunityRepository = opportunityRepository;
        this.documentStorageService = documentStorageService;
        this.projectMetricsExcelParser = projectMetricsExcelParser;
        this.geminiQpmOrchestrator = geminiQpmOrchestrator;
        this.statisticalEngine = statisticalEngine;
        this.excelGenerator = excelGenerator;
    }

    public QpmGenerationResponse generateQpm1(
            Long opportunityId,
            Integer startSprint,
            Integer endSprint) {

        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Opportunity not found: " + opportunityId));

        validateSprintRange(startSprint, endSprint);

        try {
            // 1. Locate the latest Excel workbook in OPM1.
            String sourceRelativePath = resolveQpm1SourcePath(opportunityId);

            // 2. Read the physical workbook without modifying it.
            byte[] sourceBytes = documentStorageService.readFile(
                    opportunityId, sourceRelativePath);
            String sourceHash = documentStorageService.getFileChecksum(
                    opportunityId, sourceRelativePath);

            // 3. Parse the same Summary Project Metrics format as the original QPM.
            ProjectMetricsResponse extractedMetrics;
            try {
                extractedMetrics = projectMetricsExcelParser.parse(sourceBytes);
            } catch (IOException ex) {
                throw new BadRequestException(
                        "OPM1 Project Metrics workbook could not be parsed for opportunity "
                                + opportunityId + ": " + ex.getMessage());
            }

            if (extractedMetrics == null || extractedMetrics.getSprints() == null) {
                throw new BadRequestException(
                        "OPM1 Project Metrics workbook contains no sprint metrics for opportunity "
                                + opportunityId);
            }

            List<SprintMetricsResponse> selectedSprints = extractedMetrics.getSprints()
                    .stream()
                    .filter(sprint -> sprint.getSprintNumber() != null)
                    .filter(sprint -> sprint.getSprintNumber() >= startSprint
                            && sprint.getSprintNumber() <= endSprint)
                    .toList();

            if (selectedSprints.isEmpty()) {
                throw new BadRequestException(
                        "No sprint records found in OPM1 between Sprint "
                                + startSprint + " and Sprint " + endSprint);
            }

            if (selectedSprints.size() != endSprint - startSprint + 1) {
                throw new BadRequestException(
                        "The requested OPM1 sprint range contains missing sprint records. "
                                + "Requested: " + startSprint + "-" + endSprint);
            }

            extractedMetrics.setSprints(selectedSprints);

            if (extractedMetrics.getSummary() == null && selectedSprints.isEmpty()) {
                throw new BadRequestException(
                        "OPM1 workbook contains no valid summary or selected sprint metrics.");
            }

            log.info("QPM1 source workbook: {}; selected sprint count: {}",
                    sourceRelativePath, selectedSprints.size());

            // 4. Reuse the existing Gemini QPM analysis implementation.
            QpmAnalysisResult geminiAnalysis = geminiQpmOrchestrator.analyze(
                    opportunity, extractedMetrics, startSprint, endSprint);

            // 5. Reuse the existing statistical engine.
            QpmStatisticalSummary stats = statisticalEngine.compute(
                    opportunityId, extractedMetrics, geminiAnalysis);

            // 6. Reuse the existing Excel generator.
            byte[] workbookBytes;
            try {
                workbookBytes = excelGenerator.generateWorkbook(
                        opportunity,
                        extractedMetrics,
                        geminiAnalysis,
                        stats,
                        sourceRelativePath);
            } catch (IOException ex) {
                throw new IllegalStateException(
                        "Failed to generate QPM1 Excel workbook", ex);
            }

            // 7. Save only under QPM1. Existing QPM output is not touched.
            String targetFileName = getQpm1FileName(opportunityId);
            String savedRelativePath = documentStorageService.replaceFile(
                    opportunityId,
                    QPM1_OUTPUT_FOLDER,
                    targetFileName,
                    workbookBytes);

            String savedHash = documentStorageService.getFileChecksum(
                    opportunityId, savedRelativePath);
            LocalDateTime savedLastModified = documentStorageService.getLastModified(
                    opportunityId, savedRelativePath);

            List<String> warnings = buildWarnings(stats, geminiAnalysis);

            return QpmGenerationResponse.builder()
                    .opportunityId(opportunityId)
                    .opportunityName(opportunity.getOpportunityName())
                    .status(QpmStatus.GENERATED)
                    .fileName(targetFileName)
                    .filePath(savedRelativePath)
                    .fileHash(savedHash)
                    .fileLastModified(savedLastModified)
                    .sourceMetricsFilePath(sourceRelativePath)
                    .sprintCount(stats.getSprintCount())
                    .dataSufficiencyStatus(stats.getDataSufficiencyStatus())
                    .y1AchievementProbability(stats.getMonteCarlo()
                            .getY1Summary().getObjectiveProbability())
                    .y2AchievementProbability(stats.getMonteCarlo()
                            .getY2Summary().getObjectiveProbability())
                    .y3AchievementProbability(stats.getMonteCarlo()
                            .getY3Summary().getObjectiveProbability())
                    .jointAchievementProbability(stats.getMonteCarlo()
                            .getJointAchievementProbability())
                    .warnings(warnings)
                    .generatedAt(savedLastModified)
                    .build();

        } catch (ResourceNotFoundException | BadRequestException | AiGenerationFailedException ex) {
            throw ex;
        } catch (IOException ex) {
            log.error("I/O failure during QPM1 generation for opportunity {}: {}",
                    opportunityId, ex.getMessage(), ex);
            throw new IllegalStateException(
                    "Failed to read or save the QPM1 workbook: " + ex.getMessage(), ex);
        }
    }

    public QpmGenerationResponse getQpm1Status(Long opportunityId) {
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Opportunity not found: " + opportunityId));

        String relativePath = QPM1_OUTPUT_FOLDER + "/" + getQpm1FileName(opportunityId);
        if (!documentStorageService.exists(opportunityId, relativePath)) {
            return QpmGenerationResponse.builder()
                    .opportunityId(opportunityId)
                    .opportunityName(opportunity.getOpportunityName())
                    .status(QpmStatus.PENDING)
                    .build();
        }

        try {
            return QpmGenerationResponse.builder()
                    .opportunityId(opportunityId)
                    .opportunityName(opportunity.getOpportunityName())
                    .status(QpmStatus.GENERATED)
                    .fileName(getQpm1FileName(opportunityId))
                    .filePath(relativePath)
                    .fileHash(documentStorageService.getFileChecksum(opportunityId, relativePath))
                    .fileLastModified(documentStorageService.getLastModified(opportunityId, relativePath))
                    .generatedAt(documentStorageService.getLastModified(opportunityId, relativePath))
                    .build();
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "Failed to read QPM1 workbook metadata", ex);
        }
    }

    public byte[] downloadQpm1(Long opportunityId) throws IOException {
        if (!opportunityRepository.existsById(opportunityId)) {
            throw new ResourceNotFoundException("Opportunity not found: " + opportunityId);
        }

        String relativePath = QPM1_OUTPUT_FOLDER + "/" + getQpm1FileName(opportunityId);
        if (!documentStorageService.exists(opportunityId, relativePath)) {
            throw new ResourceNotFoundException(
                    "QPM1 workbook not found for opportunity: " + opportunityId);
        }

        return documentStorageService.readFile(opportunityId, relativePath);
    }

    public String getQpm1FileName(Long opportunityId) {
        return "QPM1_" + opportunityId + ".xlsx";
    }

    private String resolveQpm1SourcePath(Long opportunityId) throws IOException {
        Optional<Path> latestWorkbook = documentStorageService.findLatestFile(
                opportunityId, QPM1_SOURCE_FOLDER, ".xlsx");

        Path sourcePath = latestWorkbook.orElseThrow(() ->
                new ResourceNotFoundException(
                        "No .xlsx Project Metrics workbook found in OPM1 for opportunity "
                                + opportunityId));

        return documentStorageService.toOpportunityRelativePath(
                opportunityId, sourcePath);
    }

    private void validateSprintRange(Integer startSprint, Integer endSprint) {
        if (startSprint == null || endSprint == null
                || startSprint < 1 || endSprint < startSprint) {
            throw new BadRequestException("Invalid sprint range.");
        }
    }

    private List<String> buildWarnings(
            QpmStatisticalSummary stats,
            QpmAnalysisResult geminiAnalysis) {

        List<String> warnings = new ArrayList<>();

        if (!"SUFFICIENT".equals(stats.getDataSufficiencyStatus())) {
            warnings.add(stats.getSufficiencyMessage());
        }

        if (geminiAnalysis.getDataAssessment() != null
                && geminiAnalysis.getDataAssessment().getMissingMetrics() != null
                && !geminiAnalysis.getDataAssessment().getMissingMetrics().isEmpty()) {
            warnings.add("Missing/incomplete metrics noted: "
                    + String.join(", ",
                            geminiAnalysis.getDataAssessment().getMissingMetrics()));
        }

        return warnings;
    }
}
