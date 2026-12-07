package com.projectestimation.backend.review.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.model.ProjectTeam;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.opportunity.repository.ProjectTeamRepository;
import com.projectestimation.backend.review.ai.GeminiReviewOrchestrator;
import com.projectestimation.backend.review.dto.DocumentReviewStatusDto;
import com.projectestimation.backend.review.dto.ReviewFindingDto;
import com.projectestimation.backend.review.dto.ReviewFindingsResponseDto;
import com.projectestimation.backend.review.model.DocumentReview;
import com.projectestimation.backend.review.model.DocumentReviewType;
import com.projectestimation.backend.review.model.ReviewStatus;
import com.projectestimation.backend.review.repository.DocumentReviewRepository;
import com.projectestimation.backend.sdd.dto.SddDto;
import com.projectestimation.backend.sdd.model.Sdd;
import com.projectestimation.backend.sdd.repository.SddRepository;
import com.projectestimation.backend.sdd.service.SddService;
import com.projectestimation.backend.srs.dto.SrsDto;
import com.projectestimation.backend.srs.model.Srs;
import com.projectestimation.backend.srs.repository.SrsRepository;
import com.projectestimation.backend.srs.service.SrsService;

@Service
public class DocumentReviewService {

    private static final Logger log = LogManager.getLogger(DocumentReviewService.class);
    private static final List<ReviewStatus> RETRYABLE_STATUSES = List.of(ReviewStatus.PENDING, ReviewStatus.FAILED);

    private final DocumentReviewRepository documentReviewRepository;
    private final OpportunityRepository opportunityRepository;
    private final ProjectTeamRepository projectTeamRepository;
    private final ReviewNoteGenerator reviewNoteGenerator;
    private final ReviewDataSheetGenerator reviewDataSheetGenerator;
    private final GeminiReviewOrchestrator geminiReviewOrchestrator;
    private final OpportunityDocumentStorageService documentStorageService;
    private final SrsRepository srsRepository;
    private final SddRepository sddRepository;
    private final SrsService srsService;
    private final SddService sddService;
    private final ObjectMapper objectMapper;

    public DocumentReviewService(
            DocumentReviewRepository documentReviewRepository,
            OpportunityRepository opportunityRepository,
            ProjectTeamRepository projectTeamRepository,
            ReviewNoteGenerator reviewNoteGenerator,
            ReviewDataSheetGenerator reviewDataSheetGenerator,
            GeminiReviewOrchestrator geminiReviewOrchestrator,
            OpportunityDocumentStorageService documentStorageService,
            SrsRepository srsRepository,
            SddRepository sddRepository,
            @Lazy SrsService srsService,
            @Lazy SddService sddService,
            ObjectMapper objectMapper
    ) {
        this.documentReviewRepository = documentReviewRepository;
        this.opportunityRepository = opportunityRepository;
        this.projectTeamRepository = projectTeamRepository;
        this.reviewNoteGenerator = reviewNoteGenerator;
        this.reviewDataSheetGenerator = reviewDataSheetGenerator;
        this.geminiReviewOrchestrator = geminiReviewOrchestrator;
        this.documentStorageService = documentStorageService;
        this.srsRepository = srsRepository;
        this.sddRepository = sddRepository;
        this.srsService = srsService;
        this.sddService = sddService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public DocumentReview initializeOrUpdateSchedule(
            Opportunity opportunity,
            DocumentReviewType documentType,
            LocalDateTime generationTimestamp
    ) {
        if (opportunity == null) {
            throw new IllegalArgumentException("Opportunity cannot be null when scheduling review");
        }

        LocalDateTime genTime = (generationTimestamp != null) ? generationTimestamp : LocalDateTime.now();
        LocalDate reviewDate = genTime.toLocalDate().plusDays(1);

        DocumentReview review = documentReviewRepository
                .findByOpportunityIdAndDocumentType(opportunity.getId(), documentType)
                .orElseGet(() -> DocumentReview.builder()
                        .opportunity(opportunity)
                        .documentType(documentType)
                        .build());

        review.setOriginalGeneratedAt(genTime);
        review.setReviewDocumentDate(reviewDate);
        review.setFailureReason(null);

        // Cycle 1 is scheduled immediately on original generation
        review.setCycle1ScheduledAt(genTime);
        review.setCycle1Status(ReviewStatus.PENDING);
        review.setCycle1GeneratedAt(null);
        review.setCycle1FilePath(null);

        // Cycle 2 preserves existing schedule timing and waits for Cycle 1 COMPLETED
        review.setCycle2ScheduledAt(genTime);
        review.setCycle2Status(ReviewStatus.PENDING);
        review.setCycle2GeneratedAt(null);
        review.setCycle2FilePath(null);

        // Shared Review Data Sheet
        review.setDataSheetScheduledAt(genTime);
        review.setDataSheetStatus(ReviewStatus.PENDING);
        review.setDataSheetGeneratedAt(null);
        review.setDataSheetFilePath(null);

        review.setFindingsData(null);

        log.info("Initialized {} review lifecycle for opportunity {} ({}) with genTime={}, reviewDate={}, Cycle1={}, Cycle2={}",
                documentType, opportunity.getId(), opportunity.getOpportunityName(),
                genTime, reviewDate, review.getCycle1ScheduledAt(), review.getCycle2ScheduledAt());

        return documentReviewRepository.save(review);
    }

    @Transactional
    public DocumentReview initiateCycle1Immediately(
            Opportunity opportunity,
            DocumentReviewType documentType,
            LocalDateTime generationTimestamp
    ) {
        DocumentReview review = initializeOrUpdateSchedule(opportunity, documentType, generationTimestamp);
        processDueCycle1(review.getId());
        return documentReviewRepository.findById(review.getId()).orElse(review);
    }

    public List<DocumentReview> findDueCycle1Reviews(LocalDateTime now) {
        return documentReviewRepository
                .findByCycle1StatusInAndCycle1ScheduledAtLessThanEqual(RETRYABLE_STATUSES, now);
    }

    public List<DocumentReview> findDueCycle2Reviews(LocalDateTime now) {
        return documentReviewRepository
                .findByCycle1StatusAndCycle2StatusInAndCycle2ScheduledAtLessThanEqual(
                        ReviewStatus.COMPLETED,
                        RETRYABLE_STATUSES,
                        now
                );
    }

    @Transactional
    public void processDueCycle1(Long reviewId) {
        DocumentReview review = documentReviewRepository.findById(reviewId).orElse(null);
        if (review == null) {
            log.warn("Cycle 1 skipped: DocumentReview not found for id={}", reviewId);
            return;
        }

        if (review.getCycle1Status() == ReviewStatus.COMPLETED
                && review.getDataSheetStatus() == ReviewStatus.COMPLETED) {
            log.info("Cycle 1 review already completed for oppId={}, docType={}, reviewId={}",
                    review.getOpportunity().getId(), review.getDocumentType(), review.getId());
            return;
        }

        Opportunity opportunity = review.getOpportunity();
        DocumentReviewType docType = review.getDocumentType();
        String oppName = opportunity.getOpportunityName();
        String sanitizedOpp = sanitizeFileName(oppName);

        log.info("Processing Cycle 1 review with Gemini: oppId={}, docType={}, cycle=1, stage=START",
                opportunity.getId(), docType);

        Optional<ProjectTeam> teamOpt = projectTeamRepository.findByOpportunityId(opportunity.getId());
        String teamLead = teamOpt.map(ProjectTeam::getTeamLead).orElse("Team Lead");
        String projectManager = teamOpt.map(ProjectTeam::getProjectManager).orElse("Manas Chattopadhay");

        String docPrefix = (docType == DocumentReviewType.SDD) ? "sdd" : "srs";
        String mainDocName = sanitizedOpp + "_" + docPrefix + ".docx";
        String review1FileName = sanitizedOpp + "_" + docPrefix + "_review1.docx";
        String dataSheetFileName = sanitizedOpp + "_" + docPrefix + "_review_data_sheet.xlsx";

        LocalDateTime reviewDateTime = resolveReviewDateTime(review);

        try {
            // 1. Read actual generated document and invoke Gemini
            ReviewFindingsResponseDto findingsResponse;
            if (docType == DocumentReviewType.SRS) {
                SrsDto srsDto = loadLatestSrsDto(opportunity.getId());
                findingsResponse = geminiReviewOrchestrator.reviewSrsCycle1(srsDto, oppName);
            } else {
                SddDto sddDto = loadLatestSddDto(opportunity.getId());
                findingsResponse = geminiReviewOrchestrator.reviewSddCycle1(sddDto, oppName);
            }

            List<ReviewFindingDto> findings = (findingsResponse != null && findingsResponse.findings() != null)
                    ? findingsResponse.findings()
                    : new ArrayList<>();

            // 2. Generate and save Defect Tracking Sheet XLSX (date = documentGenerationDate + 1 day)
            byte[] dataSheetBytes = reviewDataSheetGenerator.generateReviewDataSheet(
                    docType,
                    oppName,
                    projectManager,
                    teamLead,
                    review.getOriginalGeneratedAt(),
                    reviewDateTime,
                    reviewDateTime,
                    mainDocName,
                    "1.0",
                    findings
            );
            String dataSheetPath = saveFile(opportunity.getId(), dataSheetFileName, dataSheetBytes);

            // 3. Generate and save Review Note 1 DOCX (date = documentGenerationDate + 1 day)
            byte[] note1Bytes = reviewNoteGenerator.generateReviewNote(
                    docType,
                    1,
                    oppName,
                    teamLead,
                    review.getOriginalGeneratedAt(),
                    reviewDateTime,
                    reviewDateTime,
                    dataSheetFileName,
                    mainDocName,
                    "1.0",
                    false
            );
            String note1Path = saveFile(opportunity.getId(), review1FileName, note1Bytes);

            // 4. Mark COMPLETED only after both documents are generated & persisted
            review.setFindingsData(objectMapper.writeValueAsString(findings));
            review.setReviewDocumentDate(reviewDateTime.toLocalDate());
            review.setFailureReason(null);

            review.setDataSheetStatus(ReviewStatus.COMPLETED);
            review.setDataSheetGeneratedAt(LocalDateTime.now());
            review.setDataSheetFilePath(dataSheetPath);

            review.setCycle1Status(ReviewStatus.COMPLETED);
            review.setCycle1GeneratedAt(LocalDateTime.now());
            review.setCycle1FilePath(note1Path);

            documentReviewRepository.save(review);
            log.info("Cycle 1 review COMPLETED: oppId={}, docType={}, cycle=1, findingsCount={}, notePath={}, sheetPath={}",
                    opportunity.getId(), docType, findings.size(), note1Path, dataSheetPath);

        } catch (Exception e) {
            log.error("Cycle 1 review FAILED: oppId={}, docType={}, cycle=1, status=FAILED, error={}",
                    opportunity.getId(), docType, e.getMessage(), e);
            review.setCycle1Status(ReviewStatus.FAILED);
            review.setDataSheetStatus(ReviewStatus.FAILED);
            review.setFailureReason(truncateReason(e.getMessage()));
            documentReviewRepository.save(review);
        }
    }

    @Transactional
    public void processDueCycle2(Long reviewId) {
        DocumentReview review = documentReviewRepository.findById(reviewId).orElse(null);
        if (review == null) {
            log.warn("Cycle 2 skipped: DocumentReview not found for id={}", reviewId);
            return;
        }

        Opportunity opportunity = review.getOpportunity();
        DocumentReviewType docType = review.getDocumentType();

        if (review.getCycle1Status() != ReviewStatus.COMPLETED) {
            log.warn("Cycle 2 skipped because Cycle 1 is not COMPLETED: oppId={}, docType={}, cycle1Status={}",
                    opportunity.getId(), docType, review.getCycle1Status());
            return;
        }

        if (review.getCycle2Status() == ReviewStatus.COMPLETED) {
            log.info("Cycle 2 review already completed for oppId={}, docType={}, reviewId={}",
                    opportunity.getId(), docType, review.getId());
            return;
        }
        
        if (review.getCycle1Status() != ReviewStatus.COMPLETED) {
            log.warn(
                    "Skipping Cycle 2 for review ID {} because Cycle 1 is not completed. Current Cycle 1 status: {}",
                    review.getId(),
                    review.getCycle1Status()
            );
            return;
        }

        if (review.getFindingsData() == null || review.getFindingsData().isBlank()) {
            log.error(
                    "Cannot process Cycle 2 for review ID {} because Cycle 1 findings are missing",
                    review.getId()
            );
            return;
        }

        String oppName = opportunity.getOpportunityName();
        String sanitizedOpp = sanitizeFileName(oppName);

        log.info("Processing Cycle 2 review with Gemini: oppId={}, docType={}, cycle=2, stage=START",
                opportunity.getId(), docType);

        Optional<ProjectTeam> teamOpt = projectTeamRepository.findByOpportunityId(opportunity.getId());
        String teamLead = teamOpt.map(ProjectTeam::getTeamLead).orElse("Team Lead");
        String projectManager = teamOpt.map(ProjectTeam::getProjectManager).orElse("Manas Chattopadhay");

        String docPrefix = (docType == DocumentReviewType.SDD) ? "sdd" : "srs";
        String mainDocName = sanitizedOpp + "_" + docPrefix + ".docx";
        String review2FileName = sanitizedOpp + "_" + docPrefix + "_review2.docx";
        String dataSheetFileName = sanitizedOpp + "_" + docPrefix + "_review_data_sheet.xlsx";

        LocalDateTime reviewDateTime = resolveReviewDateTime(review);

        try {
            // 1. Load Cycle 1 findings
            List<ReviewFindingDto> cycle1Findings = new ArrayList<>();
            if (review.getFindingsData() != null && !review.getFindingsData().isBlank()) {
                cycle1Findings = objectMapper.readValue(
                        review.getFindingsData(),
                        new TypeReference<List<ReviewFindingDto>>() {}
                );
            }

            // 2. Fetch latest actual document content and invoke Gemini Cycle 2 re-evaluation
            String docJson;
            if (docType == DocumentReviewType.SRS) {
                SrsDto srsDto = loadLatestSrsDto(opportunity.getId());
                docJson = objectMapper.writeValueAsString(srsDto);
            } else {
                SddDto sddDto = loadLatestSddDto(opportunity.getId());
                docJson = objectMapper.writeValueAsString(sddDto);
            }

            ReviewFindingsResponseDto cycle2Response = geminiReviewOrchestrator.reviewCycle2(
                    docType,
                    docJson,
                    cycle1Findings,
                    oppName
            );

            List<ReviewFindingDto> mergedFindings = mergeCycle2Findings(
                    cycle1Findings,
                    cycle2Response != null ? cycle2Response.findings() : List.of()
            );

            boolean isApproved = (cycle2Response != null && Boolean.TRUE.equals(cycle2Response.approved()));

            // 3. Update the SAME Defect Tracking Sheet XLSX preserving all existing defects
            byte[] updatedDataSheetBytes = reviewDataSheetGenerator.generateReviewDataSheet(
                    docType,
                    oppName,
                    projectManager,
                    teamLead,
                    review.getOriginalGeneratedAt(),
                    reviewDateTime,
                    reviewDateTime,
                    mainDocName,
                    "1.0",
                    mergedFindings
            );
            String dataSheetPath = saveFile(opportunity.getId(), dataSheetFileName, updatedDataSheetBytes);

            // 4. Generate and save Review Note 2 DOCX
            byte[] note2Bytes = reviewNoteGenerator.generateReviewNote(
                    docType,
                    2,
                    oppName,
                    teamLead,
                    review.getOriginalGeneratedAt(),
                    reviewDateTime,
                    reviewDateTime,
                    dataSheetFileName,
                    mainDocName,
                    "1.0",
                    isApproved
            );
            String note2Path = saveFile(opportunity.getId(), review2FileName, note2Bytes);

            review.setFindingsData(objectMapper.writeValueAsString(mergedFindings));
            review.setDataSheetStatus(ReviewStatus.COMPLETED);
            review.setDataSheetGeneratedAt(LocalDateTime.now());
            review.setDataSheetFilePath(dataSheetPath);

            review.setCycle2Status(ReviewStatus.COMPLETED);
            review.setCycle2GeneratedAt(LocalDateTime.now());
            review.setCycle2FilePath(note2Path);
            review.setFailureReason(null);

            documentReviewRepository.save(review);
            log.info("Cycle 2 review COMPLETED: oppId={}, docType={}, cycle=2, totalFindings={}, approved={}, note2Path={}",
                    opportunity.getId(), docType, mergedFindings.size(), isApproved, note2Path);

        } catch (Exception e) {
            log.error("Cycle 2 review FAILED: oppId={}, docType={}, cycle=2, status=FAILED, error={}",
                    opportunity.getId(), docType, e.getMessage(), e);
            review.setCycle2Status(ReviewStatus.FAILED);
            review.setFailureReason(truncateReason(e.getMessage()));
            documentReviewRepository.save(review);
        }
    }

    /**
     * Merges Cycle 2 findings into Cycle 1 findings so existing defects never disappear,
     * continuing/resolved defects retain their original identity and Cycle 1 status,
     * and any newly discovered Cycle 2 defects are appended with sequential IDs.
     */
    List<ReviewFindingDto> mergeCycle2Findings(
            List<ReviewFindingDto> cycle1Findings,
            List<ReviewFindingDto> cycle2Findings
    ) {
        List<ReviewFindingDto> base = cycle1Findings != null ? cycle1Findings : List.of();
        List<ReviewFindingDto> incoming = cycle2Findings != null ? cycle2Findings : List.of();

        Map<Integer, ReviewFindingDto> incomingById = new LinkedHashMap<>();
        Map<String, ReviewFindingDto> incomingByDefect = new LinkedHashMap<>();
        for (ReviewFindingDto f : incoming) {
            if (f.id() != null) {
                incomingById.putIfAbsent(f.id(), f);
            }
            if (f.defect() != null && !f.defect().isBlank()) {
                incomingByDefect.putIfAbsent(f.defect().trim().toLowerCase(), f);
            }
        }

        List<ReviewFindingDto> merged = new ArrayList<>();
        int maxId = 0;

        for (ReviewFindingDto c1 : base) {
            int id = c1.id() != null ? c1.id() : (merged.size() + 1);
            maxId = Math.max(maxId, id);

            ReviewFindingDto match = incomingById.remove(id);
            if (match == null && c1.defect() != null) {
                match = incomingByDefect.remove(c1.defect().trim().toLowerCase());
                if (match != null && match.id() != null) {
                    incomingById.remove(match.id());
                }
            }

            String status1 = (c1.statusAtReview1() != null && !c1.statusAtReview1().isBlank())
                    ? c1.statusAtReview1() : "Open";
            String status2 = (match != null && match.statusAtReview2() != null && !match.statusAtReview2().isBlank())
                    ? match.statusAtReview2() : "Still Open";

            merged.add(new ReviewFindingDto(
                    id,
                    c1.referenceSection(),
                    c1.defect(),
                    c1.recommendation(),
                    c1.severity(),
                    status1,
                    status2
            ));
        }

        for (ReviewFindingDto extra : incomingById.values()) {
            maxId++;
            String status1 = (extra.statusAtReview1() != null && !extra.statusAtReview1().isBlank())
                    ? extra.statusAtReview1() : "N/A";
            String status2 = (extra.statusAtReview2() != null && !extra.statusAtReview2().isBlank())
                    ? extra.statusAtReview2() : "Open";

            merged.add(new ReviewFindingDto(
                    maxId,
                    extra.referenceSection(),
                    extra.defect(),
                    extra.recommendation(),
                    extra.severity(),
                    status1,
                    status2
            ));
        }

        return merged;
    }

    public DocumentReviewStatusDto getReviewStatus(Long opportunityId, DocumentReviewType docType) {
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found with ID: " + opportunityId));

        DocumentReview review = documentReviewRepository
                .findByOpportunityIdAndDocumentType(opportunityId, docType)
                .orElse(null);

        if (review == null) {
            return null;
        }

        String sanitizedOpp = sanitizeFileName(opportunity.getOpportunityName());
        String docPrefix = (docType == DocumentReviewType.SDD) ? "sdd" : "srs";

        return DocumentReviewStatusDto.builder()
                .opportunityId(opportunityId)
                .opportunityName(opportunity.getOpportunityName())
                .documentType(docType)
                .originalGeneratedAt(review.getOriginalGeneratedAt())
                .cycle1ScheduledAt(review.getCycle1ScheduledAt())
                .cycle1GeneratedAt(review.getCycle1GeneratedAt())
                .cycle1Status(review.getCycle1Status())
                .cycle1Available(review.getCycle1Status() == ReviewStatus.COMPLETED)
                .cycle1FileName(sanitizedOpp + "_" + docPrefix + "_review1.docx")
                .cycle2ScheduledAt(review.getCycle2ScheduledAt())
                .cycle2GeneratedAt(review.getCycle2GeneratedAt())
                .cycle2Status(review.getCycle2Status())
                .cycle2Available(review.getCycle2Status() == ReviewStatus.COMPLETED)
                .cycle2FileName(sanitizedOpp + "_" + docPrefix + "_review2.docx")
                .dataSheetScheduledAt(review.getDataSheetScheduledAt())
                .dataSheetGeneratedAt(review.getDataSheetGeneratedAt())
                .dataSheetStatus(review.getDataSheetStatus())
                .dataSheetAvailable(review.getDataSheetStatus() == ReviewStatus.COMPLETED)
                .dataSheetFileName(sanitizedOpp + "_" + docPrefix + "_review_data_sheet.xlsx")
                .reviewDocumentDate(review.getReviewDocumentDate())
                .failureReason(review.getFailureReason())
                .build();
    }

    public byte[] downloadCycle1Note(Long opportunityId, DocumentReviewType docType) throws IOException {
        DocumentReview review = getCompletedReview(opportunityId, docType);
        if (review.getCycle1Status() != ReviewStatus.COMPLETED || review.getCycle1FilePath() == null) {
            throw new ResourceNotFoundException("Review Note Cycle 1 is not yet generated. Scheduled for: " + review.getCycle1ScheduledAt());
        }

        return readFileBytes(opportunityId, review.getCycle1FilePath());
    }

    public byte[] downloadCycle2Note(Long opportunityId, DocumentReviewType docType) throws IOException {
        DocumentReview review = getCompletedReview(opportunityId, docType);
        if (review.getCycle2Status() != ReviewStatus.COMPLETED || review.getCycle2FilePath() == null) {
            throw new ResourceNotFoundException("Review Note Cycle 2 is not yet generated. Scheduled for: " + review.getCycle2ScheduledAt());
        }

        return readFileBytes(opportunityId, review.getCycle2FilePath());
    }

    public byte[] downloadDataSheet(Long opportunityId, DocumentReviewType docType) throws IOException {
        DocumentReview review = getCompletedReview(opportunityId, docType);
        if (review.getDataSheetStatus() != ReviewStatus.COMPLETED || review.getDataSheetFilePath() == null) {
            throw new ResourceNotFoundException("Review Data Sheet is not yet generated. Scheduled for: " + review.getDataSheetScheduledAt());
        }

        return readFileBytes(opportunityId, review.getDataSheetFilePath());
    }

    public String getReview1FileName(Long opportunityId, DocumentReviewType docType) {
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found with ID: " + opportunityId));
        String docPrefix = (docType == DocumentReviewType.SDD) ? "sdd" : "srs";
        return sanitizeFileName(opportunity.getOpportunityName()) + "_" + docPrefix + "_review1.docx";
    }

    public String getReview2FileName(Long opportunityId, DocumentReviewType docType) {
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found with ID: " + opportunityId));
        String docPrefix = (docType == DocumentReviewType.SDD) ? "sdd" : "srs";
        return sanitizeFileName(opportunity.getOpportunityName()) + "_" + docPrefix + "_review2.docx";
    }

    public String getDataSheetFileName(Long opportunityId, DocumentReviewType docType) {
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found with ID: " + opportunityId));
        String docPrefix = (docType == DocumentReviewType.SDD) ? "sdd" : "srs";
        return sanitizeFileName(opportunity.getOpportunityName()) + "_" + docPrefix + "_review_data_sheet.xlsx";
    }

    private SrsDto loadLatestSrsDto(Long opportunityId) throws IOException {
        if (srsService != null) {
            SrsDto latest = srsService.getGeneratedSrs(opportunityId);
            if (latest != null) {
                return latest;
            }
        }
        Srs srs = srsRepository.findByOpportunityId(opportunityId)
                .orElseThrow(() -> new IllegalStateException("Generated SRS data not found for opportunity ID " + opportunityId));
        return objectMapper.readValue(srs.getSrsData(), SrsDto.class);
    }

    private SddDto loadLatestSddDto(Long opportunityId) throws IOException {
        if (sddService != null) {
            SddDto latest = sddService.getGeneratedSdd(opportunityId);
            if (latest != null) {
                return latest;
            }
        }
        Sdd sdd = sddRepository.findByOpportunityId(opportunityId)
                .orElseThrow(() -> new IllegalStateException("Generated SDD data not found for opportunity ID " + opportunityId));
        return objectMapper.readValue(sdd.getSddData(), SddDto.class);
    }

    private LocalDateTime resolveReviewDateTime(DocumentReview review) {
        LocalDateTime base = review.getOriginalGeneratedAt() != null
                ? review.getOriginalGeneratedAt()
                : LocalDateTime.now();
        LocalDate reviewDate = review.getReviewDocumentDate() != null
                ? review.getReviewDocumentDate()
                : base.toLocalDate().plusDays(1);
        return reviewDate.atTime(base.toLocalTime());
    }

    private String truncateReason(String message) {
        if (message == null || message.isBlank()) {
            return "Unknown review generation error";
        }
        return message.length() > 1950 ? message.substring(0, 1950) : message;
    }

    private DocumentReview getCompletedReview(Long opportunityId, DocumentReviewType docType) {
        return documentReviewRepository.findByOpportunityIdAndDocumentType(opportunityId, docType)
                .orElseThrow(() -> new ResourceNotFoundException(docType + " review schedule not found for opportunity ID: " + opportunityId));
    }

    private String saveFile(
            Long opportunityId,
            String fileName,
            byte[] content) throws IOException {

        return documentStorageService.replaceFile(
                opportunityId,
                "Quality/Review",
                fileName,
                content
        );
    }

    private byte[] readFileBytes(Long opportunityId, String filePathStr) throws IOException {
        Path path = documentStorageService.resolveStoredFilePath(opportunityId, filePathStr);
        if (!Files.exists(path)) {
            throw new ResourceNotFoundException("Generated review file could not be found on storage: " + filePathStr);
        }
        return Files.readAllBytes(path);
    }

    public static String sanitizeFileName(String input) {
        if (input == null || input.isBlank()) {
            return "Document";
        }
        return input.trim().replaceAll("[\\\\/:*?\"<>|]", "_");
    }
}
