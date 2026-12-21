package com.projectestimation.backend.document.upload;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import com.projectestimation.backend.car.model.CarAnalysis;
import com.projectestimation.backend.car.repository.CarAnalysisRepository;
import com.projectestimation.backend.common.exception.BadRequestException;
import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.common.sync.DocumentChangeEvent;
import com.projectestimation.backend.common.sync.DocumentSyncService;
import com.projectestimation.backend.dar.model.Dar;
import com.projectestimation.backend.dar.repository.DarRepository;
import com.projectestimation.backend.dar.review.entity.DarReview;
import com.projectestimation.backend.dar.review.repository.DarReviewRepository;
import com.projectestimation.backend.estimation.model.EstimationAnalysis;
import com.projectestimation.backend.estimation.repository.EstimationAnalysisRepository;
import com.projectestimation.backend.mom.model.Mom;
import com.projectestimation.backend.mom.repository.MomRepository;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.pmp.model.Pmp;
import com.projectestimation.backend.pmp.repository.PmpRepository;
import com.projectestimation.backend.pmp.review.entity.PmpReview;
import com.projectestimation.backend.pmp.review.entity.PmpReviewDocument;
import com.projectestimation.backend.pmp.review.repository.PmpReviewDocumentRepository;
import com.projectestimation.backend.pmp.review.repository.PmpReviewRepository;
import com.projectestimation.backend.projectmetrics.model.ProjectMetrics;
import com.projectestimation.backend.projectmetrics.repository.ProjectMetricsRepository;
import com.projectestimation.backend.projectschedule.model.ProjectSchedule;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleRepository;
import com.projectestimation.backend.proposal.model.Proposal;
import com.projectestimation.backend.proposal.repository.ProposalRepository;
import com.projectestimation.backend.psr.model.ProjectStatusReport;
import com.projectestimation.backend.psr.repository.ProjectStatusReportRepository;
import com.projectestimation.backend.qpm.model.QpmDocument;
import com.projectestimation.backend.qpm.model.QpmStatus;
import com.projectestimation.backend.qpm.repository.QpmDocumentRepository;
import com.projectestimation.backend.review.model.DocumentReview;
import com.projectestimation.backend.review.model.DocumentReviewType;
import com.projectestimation.backend.review.model.DocumentReviewVersion;
import com.projectestimation.backend.review.model.ReviewStatus;
import com.projectestimation.backend.review.repository.DocumentReviewRepository;
import com.projectestimation.backend.review.repository.DocumentReviewVersionRepository;
import com.projectestimation.backend.rtm.model.Rtm;
import com.projectestimation.backend.rtm.repository.RtmRepository;
import com.projectestimation.backend.sdd.model.Sdd;
import com.projectestimation.backend.sdd.repository.SddRepository;
import com.projectestimation.backend.srs.model.Srs;
import com.projectestimation.backend.srs.repository.SrsRepository;
import com.projectestimation.backend.teamorganization.entity.ProjectTeamOrganization;
import com.projectestimation.backend.teamorganization.repository.ProjectTeamOrganizationRepository;
import com.projectestimation.backend.testcase.model.TestCase;
import com.projectestimation.backend.testcase.repository.TestCaseRepository;

@Service
public class OpportunityDocumentUploadService {

    private static final Logger log = LoggerFactory.getLogger(OpportunityDocumentUploadService.class);
    private static final long MAX_FILE_SIZE_BYTES = 15L * 1024L * 1024L;
    private static final DateTimeFormatter UNIQUE_TS = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS");
    public static final String DOCX_MIME_TYPE =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final Set<String> PROHIBITED_MIME_TYPES = Set.of(
            "application/x-msdownload",
            "application/x-executable",
            "application/x-sh",
            "application/x-bat",
            "text/javascript",
            "application/javascript"
    );

    public record DownloadableDocument(String fileName, MediaType mediaType, byte[] bytes) {}

    private final Map<String, ReentrantLock> uploadLocks = new ConcurrentHashMap<>();

    private final OpportunityRepository opportunityRepository;
    private final OpportunityDocumentStorageService documentStorageService;
    private final DocumentSyncService documentSyncService;
    private final OpportunityDocumentSourceRepository documentSourceRepository;

    private final SrsRepository srsRepository;
    private final SddRepository sddRepository;
    private final PmpRepository pmpRepository;
    private final RtmRepository rtmRepository;
    private final DarRepository darRepository;
    private final ProjectScheduleRepository projectScheduleRepository;
    private final ProjectMetricsRepository projectMetricsRepository;
    private final EstimationAnalysisRepository estimationAnalysisRepository;
    private final ProjectTeamOrganizationRepository projectTeamOrganizationRepository;
    private final TestCaseRepository testCaseRepository;
    private final DocumentReviewRepository documentReviewRepository;

    private final MomRepository momRepository;
    private final ProjectStatusReportRepository projectStatusReportRepository;
    private final QpmDocumentRepository qpmDocumentRepository;
    private final CarAnalysisRepository carAnalysisRepository;
    private final ProposalRepository proposalRepository;
    private final PmpReviewRepository pmpReviewRepository;
    private final PmpReviewDocumentRepository pmpReviewDocumentRepository;
    private final DarReviewRepository darReviewRepository;
    private final DocumentReviewVersionRepository documentReviewVersionRepository;

    @Autowired
    public OpportunityDocumentUploadService(
            OpportunityRepository opportunityRepository,
            OpportunityDocumentStorageService documentStorageService,
            DocumentSyncService documentSyncService,
            OpportunityDocumentSourceRepository documentSourceRepository,
            SrsRepository srsRepository,
            SddRepository sddRepository,
            PmpRepository pmpRepository,
            RtmRepository rtmRepository,
            DarRepository darRepository,
            ProjectScheduleRepository projectScheduleRepository,
            ProjectMetricsRepository projectMetricsRepository,
            EstimationAnalysisRepository estimationAnalysisRepository,
            ProjectTeamOrganizationRepository projectTeamOrganizationRepository,
            TestCaseRepository testCaseRepository,
            DocumentReviewRepository documentReviewRepository,
            MomRepository momRepository,
            ProjectStatusReportRepository projectStatusReportRepository,
            QpmDocumentRepository qpmDocumentRepository,
            CarAnalysisRepository carAnalysisRepository,
            ProposalRepository proposalRepository,
            PmpReviewRepository pmpReviewRepository,
            PmpReviewDocumentRepository pmpReviewDocumentRepository,
            DarReviewRepository darReviewRepository,
            DocumentReviewVersionRepository documentReviewVersionRepository) {
        this.opportunityRepository = opportunityRepository;
        this.documentStorageService = documentStorageService;
        this.documentSyncService = documentSyncService;
        this.documentSourceRepository = documentSourceRepository;
        this.srsRepository = srsRepository;
        this.sddRepository = sddRepository;
        this.pmpRepository = pmpRepository;
        this.rtmRepository = rtmRepository;
        this.darRepository = darRepository;
        this.projectScheduleRepository = projectScheduleRepository;
        this.projectMetricsRepository = projectMetricsRepository;
        this.estimationAnalysisRepository = estimationAnalysisRepository;
        this.projectTeamOrganizationRepository = projectTeamOrganizationRepository;
        this.testCaseRepository = testCaseRepository;
        this.documentReviewRepository = documentReviewRepository;
        this.momRepository = momRepository;
        this.projectStatusReportRepository = projectStatusReportRepository;
        this.qpmDocumentRepository = qpmDocumentRepository;
        this.carAnalysisRepository = carAnalysisRepository;
        this.proposalRepository = proposalRepository;
        this.pmpReviewRepository = pmpReviewRepository;
        this.pmpReviewDocumentRepository = pmpReviewDocumentRepository;
        this.darReviewRepository = darReviewRepository;
        this.documentReviewVersionRepository = documentReviewVersionRepository;
    }

    public List<DocumentModuleOptionDto> getSupportedModules() {
        return Arrays.stream(UploadDocumentModule.values())
                .map(m -> new DocumentModuleOptionDto(
                        m.name(),
                        m.getDisplayName(),
                        m.getRelativeFolder(),
                        m.getMultiplicity().name(),
                        m.isSingleDocument(),
                        m.getAllowedExtensions(),
                        m.getBehaviorDescription()))
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public DocumentUploadResponse uploadDocument(Long opportunityId, String moduleInput, MultipartFile file) {
        if (opportunityId == null || opportunityId <= 0) {
            throw new BadRequestException("Valid opportunityId is required.");
        }

        final UploadDocumentModule module;
        try {
            module = UploadDocumentModule.fromInput(moduleInput);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(ex.getMessage());
        }

        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Uploaded file is empty or missing.");
        }
        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new BadRequestException("File size exceeds maximum allowed limit of 15 MB.");
        }

        String originalFileName = sanitizeFileName(file.getOriginalFilename());
        String extension = extractExtension(originalFileName);
        validateExtension(module, extension);
        validateMimeType(extension, file.getContentType());

        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));

        if (opportunity.getProjectFolderPath() == null || opportunity.getProjectFolderPath().isBlank()) {
            throw new BadRequestException(
                    "Opportunity does not have a valid projectFolderPath configured in the database.");
        }

        byte[] fileBytes;
        try {
            fileBytes = file.getBytes();
        } catch (IOException ex) {
            throw new BadRequestException("Failed to read uploaded file bytes: " + ex.getMessage());
        }
        if (fileBytes.length == 0) {
            throw new BadRequestException("Uploaded file contains zero bytes.");
        }

        String extractedDocxContent = null;
        if ("docx".equals(extension)) {
            extractedDocxContent = validateAndExtractDocx(fileBytes, originalFileName);
        }

        String fileHash = computeSha256(fileBytes);
        String lockKey = opportunityId + "::" + module.name();
        ReentrantLock lock = uploadLocks.computeIfAbsent(lockKey, k -> new ReentrantLock());

        lock.lock();
        Path opportunityRoot = null;
        Path destinationPath = null;
        Path backupPath = null;
        Path backedUpFromPath = null;

        try {
            opportunityRoot = Path.of(opportunity.getProjectFolderPath()).toAbsolutePath().normalize();
            Files.createDirectories(opportunityRoot);

            String targetRelativeFolder = resolveTargetRelativeFolder(opportunityId, module);
            Path destinationFolder = opportunityRoot.resolve(targetRelativeFolder).toAbsolutePath().normalize();
            if (!destinationFolder.startsWith(opportunityRoot)) {
                throw new BadRequestException("Resolved destination folder is outside the opportunity project root.");
            }
            Files.createDirectories(destinationFolder);

            String storedFileName = originalFileName;

            if (module.isSingleDocument()) {
                Optional<String> existingRelPath = findExistingSingleDocRelativePath(opportunityId, module);
                if (existingRelPath.isPresent() && !existingRelPath.get().isBlank()) {
                    Path existingAbs = opportunityRoot.resolve(existingRelPath.get()).toAbsolutePath().normalize();
                    if (existingAbs.startsWith(opportunityRoot)
                            && Files.exists(existingAbs)
                            && Files.isRegularFile(existingAbs)) {
                        backupPath = documentStorageService.backupExistingFile(opportunityId, existingAbs);
                        backedUpFromPath = existingAbs;
                    }
                }

                Path candidateDest = destinationFolder.resolve(storedFileName).toAbsolutePath().normalize();
                if (!candidateDest.startsWith(destinationFolder)) {
                    throw new BadRequestException("Invalid target filename.");
                }
                if (Files.exists(candidateDest) && Files.isRegularFile(candidateDest)) {
                    Path secondBackup = documentStorageService.backupExistingFile(opportunityId, candidateDest);
                    if (backupPath == null) {
                        backupPath = secondBackup;
                        backedUpFromPath = candidateDest;
                    }
                }
                destinationPath = candidateDest;
            } else {
                storedFileName = resolveUniqueFileNameIfExists(destinationFolder, originalFileName);
                destinationPath = destinationFolder.resolve(storedFileName).toAbsolutePath().normalize();
                if (!destinationPath.startsWith(destinationFolder)) {
                    throw new BadRequestException("Invalid target filename.");
                }
            }

            writeBytesSafely(destinationFolder, destinationPath, fileBytes);

            String relativePath = opportunityRoot.relativize(destinationPath).toString().replace('\\', '/');
            String backupRelPath = (backupPath != null && backupPath.startsWith(opportunityRoot))
                    ? opportunityRoot.relativize(backupPath).toString().replace('\\', '/')
                    : (backupPath != null ? backupPath.toString() : null);

            LocalDateTime lastModified = LocalDateTime.now();

            PersistenceOutcome outcome = persistDatabaseRecord(
                    opportunity,
                    module,
                    originalFileName,
                    storedFileName,
                    relativePath,
                    destinationPath,
                    destinationFolder,
                    extension,
                    fileHash,
                    fileBytes,
                    extractedDocxContent,
                    lastModified);

            // Persist uploaded-document source marker so frontend viewers detect uploaded replacements across restarts
            OpportunityDocumentSource sourceMarker = documentSourceRepository
                    .findByOpportunityIdAndModuleName(opportunityId, module.name())
                    .orElseGet(() -> OpportunityDocumentSource.builder()
                            .opportunityId(opportunityId)
                            .moduleName(module.name())
                            .build());
            sourceMarker.setRecordId(outcome.recordId());
            sourceMarker.setFileName(storedFileName);
            sourceMarker.setRelativePath(relativePath);
            sourceMarker.setFileExtension(extension);
            sourceMarker.setFileHash(fileHash);
            sourceMarker.setUploadedAt(lastModified);
            documentSourceRepository.save(sourceMarker);

            if (documentSyncService != null) {
                documentSyncService.publishEvent(DocumentChangeEvent.of(
                        opportunityId,
                        module.getSyncEventType(),
                        relativePath,
                        "UPLOADED",
                        fileHash,
                        module.getDisplayName() + " document uploaded: " + originalFileName));
            }

            log.info("Uploaded {} document for opportunity {} -> {} (operation={}, recordId={})",
                    module.name(), opportunityId, relativePath, outcome.operation(), outcome.recordId());

            return new DocumentUploadResponse(
                    outcome.recordId(),
                    opportunityId,
                    module.name(),
                    outcome.operation(),
                    module.isSingleDocument(),
                    originalFileName,
                    storedFileName,
                    relativePath,
                    destinationPath.toString(),
                    backupRelPath,
                    extension,
                    file.getSize(),
                    fileHash,
                    lastModified,
                    buildResultMessage(module, outcome.operation(), originalFileName));

        } catch (RuntimeException ex) {
            cleanupAfterFailure(destinationPath, backupPath, backedUpFromPath);
            throw ex;
        } catch (Exception ex) {
            cleanupAfterFailure(destinationPath, backupPath, backedUpFromPath);
            throw new IllegalStateException("Failed to upload document: " + ex.getMessage(), ex);
        } finally {
            lock.unlock();
        }
    }

    @Transactional(readOnly = true)
    public CurrentDocumentInfoDto getCurrentDocumentInfo(Long opportunityId, String moduleInput) {
        if (opportunityId == null || opportunityId <= 0) {
            throw new BadRequestException("Valid opportunityId is required.");
        }
        final UploadDocumentModule module;
        try {
            module = UploadDocumentModule.fromInput(moduleInput);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(ex.getMessage());
        }

        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));

        ResolvedDocumentRef ref = resolveCurrentDocumentRef(opportunity, module, null);
        if (ref == null || ref.path() == null || !Files.exists(ref.path()) || !Files.isRegularFile(ref.path())) {
            return new CurrentDocumentInfoDto(
                    opportunityId,
                    module.name(),
                    ref != null ? ref.recordId() : null,
                    module.isSingleDocument(),
                    false,
                    false,
                    null,
                    ref != null ? ref.relativePath() : null,
                    null,
                    null,
                    null);
        }

        String diskHash;
        LocalDateTime lastMod = null;
        try {
            byte[] bytes = Files.readAllBytes(ref.path());
            diskHash = computeSha256(bytes);
            lastMod = LocalDateTime.ofInstant(
                    Files.getLastModifiedTime(ref.path()).toInstant(),
                    java.time.ZoneId.systemDefault());
        } catch (IOException ex) {
            diskHash = ref.storedHash();
        }

        String fileName = ref.path().getFileName().toString();
        String ext = extractExtensionSafe(fileName);

        Optional<OpportunityDocumentSource> markerOpt =
                documentSourceRepository.findByOpportunityIdAndModuleName(opportunityId, module.name());
        boolean uploadedCurrent = false;
        if (markerOpt.isPresent()) {
            OpportunityDocumentSource marker = markerOpt.get();
            boolean pathMatches = marker.getRelativePath() != null
                    && ref.relativePath() != null
                    && marker.getRelativePath().equalsIgnoreCase(ref.relativePath());
            boolean hashMatches = marker.getFileHash() != null
                    && diskHash != null
                    && marker.getFileHash().equalsIgnoreCase(diskHash);
            uploadedCurrent = pathMatches || hashMatches;
        }

        return new CurrentDocumentInfoDto(
                opportunityId,
                module.name(),
                ref.recordId(),
                module.isSingleDocument(),
                uploadedCurrent,
                true,
                fileName,
                ref.relativePath(),
                ext,
                diskHash,
                lastMod);
    }

    @Transactional(readOnly = true)
    public DownloadableDocument loadCurrentDocumentFile(Long opportunityId, String moduleInput, Long recordId) {
        if (opportunityId == null || opportunityId <= 0) {
            throw new BadRequestException("Valid opportunityId is required.");
        }
        final UploadDocumentModule module;
        try {
            module = UploadDocumentModule.fromInput(moduleInput);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(ex.getMessage());
        }

        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));

        ResolvedDocumentRef ref = resolveCurrentDocumentRef(opportunity, module, recordId);
        if (ref == null || ref.path() == null || !Files.exists(ref.path()) || !Files.isRegularFile(ref.path())) {
            throw new ResourceNotFoundException("Current document file not found for module: " + module.name());
        }

        try {
            byte[] bytes = Files.readAllBytes(ref.path());
            String fileName = ref.path().getFileName().toString();
            MediaType mediaType = resolveMediaType(extractExtensionSafe(fileName));
            return new DownloadableDocument(fileName, mediaType, bytes);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read current document file: " + ex.getMessage(), ex);
        }
    }

    private record ResolvedDocumentRef(Long recordId, String relativePath, Path path, String storedHash) {}

    private ResolvedDocumentRef resolveCurrentDocumentRef(
            Opportunity opportunity,
            UploadDocumentModule module,
            Long requestedRecordId) {
        Long oppId = opportunity.getId();
        Path oppRoot = (opportunity.getProjectFolderPath() != null && !opportunity.getProjectFolderPath().isBlank())
                ? Path.of(opportunity.getProjectFolderPath()).toAbsolutePath().normalize()
                : null;

        Long recId = null;
        String relPath = null;
        String storedHash = null;

        switch (module) {
            case SRS -> {
                Srs s = srsRepository.findByOpportunityId(oppId).orElse(null);
                if (s != null) { recId = s.getId(); relPath = s.getFilePath(); storedHash = s.getFileHash(); }
            }
            case SDD -> {
                Sdd s = sddRepository.findByOpportunityId(oppId).orElse(null);
                if (s != null) { recId = s.getId(); relPath = s.getFilePath(); storedHash = s.getFileHash(); }
            }
            case PMP -> {
                Pmp p = pmpRepository.findByOpportunityId(oppId).orElse(null);
                if (p != null) { recId = p.getId(); relPath = p.getFilePath(); storedHash = p.getFileHash(); }
            }
            case RTM -> {
                Rtm r = rtmRepository.findByOpportunityId(oppId).orElse(null);
                if (r != null) { recId = r.getId(); relPath = r.getFilePath(); storedHash = r.getFileHash(); }
            }
            case DAR -> {
                Dar d = darRepository.findByOpportunityId(oppId).orElse(null);
                if (d != null) { recId = d.getId(); relPath = d.getFilePath(); storedHash = d.getFileHash(); }
            }
            case PROJECT_SCHEDULE -> {
                ProjectSchedule ps = projectScheduleRepository.findByOpportunityId(oppId).orElse(null);
                if (ps != null) { recId = ps.getId(); relPath = ps.getFilePath(); storedHash = ps.getFileHash(); }
            }
            case PROJECT_METRICS -> {
                ProjectMetrics pm = projectMetricsRepository.findByOpportunityId(oppId).orElse(null);
                if (pm != null) { recId = pm.getId(); relPath = pm.getFilePath(); storedHash = pm.getFileHash(); }
            }
            case ESTIMATION -> {
                EstimationAnalysis ea = estimationAnalysisRepository.findByOpportunityId(oppId).orElse(null);
                if (ea != null) { recId = ea.getId(); relPath = ea.getFilePath(); storedHash = ea.getFileHash(); }
            }
            case TEAM_ORGANIZATION -> {
                ProjectTeamOrganization to = projectTeamOrganizationRepository.findByOpportunityId(oppId).orElse(null);
                if (to != null) { recId = to.getId(); relPath = to.getFilePath(); storedHash = to.getFileHash(); }
            }
            case TEST_CASES -> {
                List<TestCase> cases = testCaseRepository.findByOpportunityId(oppId);
                if (!cases.isEmpty()) {
                    recId = cases.get(0).getId();
                    relPath = cases.get(0).getFilePath();
                    storedHash = cases.get(0).getFileHash();
                }
            }
            case REVIEW -> {
                DocumentReview dr = documentReviewRepository.findByOpportunityId(oppId).stream().findFirst().orElse(null);
                if (dr != null) { recId = dr.getId(); relPath = dr.getDataSheetFilePath(); }
            }
            case MOM -> {
                Mom mom = requestedRecordId != null
                        ? momRepository.findById(requestedRecordId).filter(m -> oppId.equals(m.getOpportunityId())).orElse(null)
                        : momRepository.findByOpportunityIdOrderByMeetingSequenceAsc(oppId).stream()
                                .reduce((first, second) -> second).orElse(null);
                if (mom != null) {
                    recId = mom.getId();
                    relPath = (mom.getFilePath() != null && !mom.getFilePath().isBlank())
                            ? mom.getFilePath()
                            : (mom.getDocumentName() != null ? "Quality/MOM/" + mom.getDocumentName() : null);
                    storedHash = mom.getFileHash();
                }
            }
            case PSR -> {
                ProjectStatusReport psr = requestedRecordId != null
                        ? projectStatusReportRepository.findById(requestedRecordId)
                                .filter(p -> p.getOpportunity() != null && oppId.equals(p.getOpportunity().getId())).orElse(null)
                        : projectStatusReportRepository.findByOpportunityIdOrderByVersionDesc(oppId).stream()
                                .findFirst().orElse(null);
                if (psr != null) {
                    recId = psr.getId();
                    relPath = (psr.getFileLocation() != null && !psr.getFileLocation().isBlank())
                            ? psr.getFileLocation()
                            : (psr.getFileName() != null ? "Quality/PSR/" + psr.getFileName() : null);
                }
            }
            case QPM -> {
                QpmDocument qpm = requestedRecordId != null
                        ? qpmDocumentRepository.findByIdAndOpportunityId(requestedRecordId, oppId).orElse(null)
                        : qpmDocumentRepository.findTopByOpportunityIdOrderByGeneratedAtDescIdDesc(oppId).orElse(null);
                if (qpm != null) { recId = qpm.getId(); relPath = qpm.getFilePath(); storedHash = qpm.getFileHash(); }
            }
            case CAR -> {
                CarAnalysis car = requestedRecordId != null
                        ? carAnalysisRepository.findById(requestedRecordId)
                                .filter(c -> c.getOpportunity() != null && oppId.equals(c.getOpportunity().getId())).orElse(null)
                        : carAnalysisRepository.findByOpportunityIdOrderByCreatedAtDesc(oppId).stream().findFirst().orElse(null);
                if (car != null) { recId = car.getId(); relPath = car.getFilePath(); storedHash = car.getFileHash(); }
            }
            case PROPOSAL -> {
                Proposal prop = requestedRecordId != null
                        ? proposalRepository.findById(requestedRecordId)
                                .filter(p -> p.getOpportunity() != null && oppId.equals(p.getOpportunity().getId())).orElse(null)
                        : proposalRepository.findFirstByOpportunity_IdOrderByVersionDesc(oppId).orElse(null);
                if (prop != null) {
                    recId = prop.getId();
                    storedHash = prop.getFileHash();
                    String absOrRel = (prop.getGeneratedDocPath() != null && !prop.getGeneratedDocPath().isBlank())
                            ? prop.getGeneratedDocPath()
                            : prop.getMarkdownFilePath();
                    if (absOrRel != null && !absOrRel.isBlank()) {
                        Path candidate = Path.of(absOrRel).toAbsolutePath().normalize();
                        if (oppRoot != null && candidate.startsWith(oppRoot) && Files.exists(candidate)) {
                            relPath = oppRoot.relativize(candidate).toString().replace('\\', '/');
                            return new ResolvedDocumentRef(recId, relPath, candidate, storedHash);
                        }
                        if (Files.exists(candidate)) {
                            return new ResolvedDocumentRef(recId, candidate.getFileName().toString(), candidate, storedHash);
                        }
                        relPath = absOrRel;
                    }
                }
            }
        }

        if (relPath == null || relPath.isBlank()) {
            return new ResolvedDocumentRef(recId, null, null, storedHash);
        }

        try {
            Path resolved = documentStorageService.resolveStoredFilePath(oppId, relPath);
            return new ResolvedDocumentRef(recId, relPath, resolved, storedHash);
        } catch (Exception ex) {
            return new ResolvedDocumentRef(recId, relPath, null, storedHash);
        }
    }

    private record PersistenceOutcome(Long recordId, String operation) {}

    private PersistenceOutcome persistDatabaseRecord(
            Opportunity opportunity,
            UploadDocumentModule module,
            String originalFileName,
            String storedFileName,
            String relativePath,
            Path destinationPath,
            Path destinationFolder,
            String extension,
            String fileHash,
            byte[] fileBytes,
            String extractedDocxContent,
            LocalDateTime now) {

        Long oppId = opportunity.getId();

        switch (module) {
            case SRS -> {
                List<Srs> activeList = srsRepository.findAllActiveByOpportunityId(oppId);
                int nextVer = srsRepository.findHistoryByOpportunityId(oppId).stream()
                        .mapToInt(s -> s.getVersionNumber() != null ? s.getVersionNumber() : 1)
                        .max().orElse(0) + 1;
                boolean hadActive = !activeList.isEmpty();
                for (Srs old : activeList) {
                    old.setRecordStatus("INACTIVE");
                    srsRepository.save(old);
                }
                Srs created = Srs.builder()
                        .opportunity(opportunity)
                        .filePath(relativePath)
                        .fileHash(fileHash)
                        .fileLastModified(now)
                        .recordStatus("ACTIVE")
                        .versionNumber(nextVer)
                        .build();
                Srs saved = srsRepository.save(created);
                deactivateDocumentReviews(oppId, DocumentReviewType.SRS);
                return new PersistenceOutcome(saved.getId(), hadActive ? "REPLACED_WITH_NEW_VERSION" : "CREATED_INITIAL");
            }
            case SDD -> {
                List<Sdd> activeList = sddRepository.findAllActiveByOpportunityId(oppId);
                int nextVer = sddRepository.findHistoryByOpportunityId(oppId).stream()
                        .mapToInt(s -> s.getVersionNumber() != null ? s.getVersionNumber() : 1)
                        .max().orElse(0) + 1;
                boolean hadActive = !activeList.isEmpty();
                for (Sdd old : activeList) {
                    old.setRecordStatus("INACTIVE");
                    sddRepository.save(old);
                }
                Sdd created = Sdd.builder()
                        .opportunity(opportunity)
                        .filePath(relativePath)
                        .fileHash(fileHash)
                        .fileLastModified(now)
                        .recordStatus("ACTIVE")
                        .versionNumber(nextVer)
                        .build();
                Sdd saved = sddRepository.save(created);
                deactivateDocumentReviews(oppId, DocumentReviewType.SDD);
                return new PersistenceOutcome(saved.getId(), hadActive ? "REPLACED_WITH_NEW_VERSION" : "CREATED_INITIAL");
            }
            case PMP -> {
                List<Pmp> activeList = pmpRepository.findAllActiveByOpportunityId(oppId);
                int nextVer = pmpRepository.findHistoryByOpportunityId(oppId).stream()
                        .mapToInt(p -> p.getVersionNumber() != null ? p.getVersionNumber() : 1)
                        .max().orElse(0) + 1;
                boolean hadActive = !activeList.isEmpty();
                for (Pmp old : activeList) {
                    old.setRecordStatus("INACTIVE");
                    pmpRepository.save(old);
                }
                Pmp created = Pmp.builder()
                        .opportunity(opportunity)
                        .filePath(relativePath)
                        .fileHash(fileHash)
                        .fileLastModified(now)
                        .recordStatus("ACTIVE")
                        .versionNumber(nextVer)
                        .build();
                Pmp saved = pmpRepository.save(created);
                deactivatePmpReviews(oppId);
                return new PersistenceOutcome(saved.getId(), hadActive ? "REPLACED_WITH_NEW_VERSION" : "CREATED_INITIAL");
            }
            case RTM -> {
                List<Rtm> activeList = rtmRepository.findAllActiveByOpportunityId(oppId);
                int nextVer = rtmRepository.findHistoryByOpportunityId(oppId).stream()
                        .mapToInt(r -> r.getVersionNumber() != null ? r.getVersionNumber() : 1)
                        .max().orElse(0) + 1;
                boolean hadActive = !activeList.isEmpty();
                for (Rtm old : activeList) {
                    old.setRecordStatus("INACTIVE");
                    rtmRepository.save(old);
                }
                Rtm created = Rtm.builder()
                        .opportunity(opportunity)
                        .filePath(relativePath)
                        .fileHash(fileHash)
                        .fileLastModified(now)
                        .recordStatus("ACTIVE")
                        .versionNumber(nextVer)
                        .build();
                Rtm saved = rtmRepository.save(created);
                return new PersistenceOutcome(saved.getId(), hadActive ? "REPLACED_WITH_NEW_VERSION" : "CREATED_INITIAL");
            }
            case DAR -> {
                List<Dar> activeList = darRepository.findAllActiveByOpportunityId(oppId);
                int nextVer = darRepository.findHistoryByOpportunityId(oppId).stream()
                        .mapToInt(d -> d.getVersionNumber() != null ? d.getVersionNumber() : 1)
                        .max().orElse(0) + 1;
                boolean hadActive = !activeList.isEmpty();
                for (Dar old : activeList) {
                    old.setRecordStatus("INACTIVE");
                    darRepository.save(old);
                }
                Dar created = new Dar();
                created.setOpportunityId(oppId);
                created.setProjectPhase("Uploaded");
                created.setMeetingDate(LocalDate.now());
                created.setMeetingName("Uploaded DAR: " + originalFileName);
                created.setDocumentName(storedFileName);
                created.setFilePath(relativePath);
                created.setFileHash(fileHash);
                created.setFileLastModified(now);
                created.setRecordStatus("ACTIVE");
                created.setVersionNumber(nextVer);
                if (extractedDocxContent != null && !extractedDocxContent.isBlank()) {
                    created.setDarContent(extractedDocxContent);
                }
                Dar saved = darRepository.save(created);
                deactivateDarReviews(oppId);
                return new PersistenceOutcome(saved.getId(), hadActive ? "REPLACED_WITH_NEW_VERSION" : "CREATED_INITIAL");
            }
            case PROJECT_SCHEDULE -> {
                List<ProjectSchedule> activeList = projectScheduleRepository.findAllActiveByOpportunityId(oppId);
                int nextVer = projectScheduleRepository.findHistoryByOpportunityId(oppId).stream()
                        .mapToInt(ps -> ps.getVersionNumber() != null ? ps.getVersionNumber() : 1)
                        .max().orElse(0) + 1;
                boolean hadActive = !activeList.isEmpty();
                ProjectSchedule prev = activeList.isEmpty() ? null : activeList.get(0);
                EstimationAnalysis estimation = prev != null && prev.getEstimationAnalysis() != null
                        ? prev.getEstimationAnalysis()
                        : estimationAnalysisRepository.findByOpportunityId(oppId)
                                .orElseThrow(() -> new BadRequestException(
                                        "An Estimation Analysis record must exist before creating an initial Project Schedule record."));
                for (ProjectSchedule old : activeList) {
                    old.setRecordStatus("INACTIVE");
                    projectScheduleRepository.save(old);
                }
                ProjectSchedule created = new ProjectSchedule();
                created.setOpportunity(opportunity);
                created.setEstimationAnalysis(estimation);
                if (prev != null) {
                    created.setProjectStartDate(prev.getProjectStartDate());
                    created.setProjectEndDate(prev.getProjectEndDate());
                    created.setTeamSize(prev.getTeamSize());
                    created.setWorkingDaysPerWeek(prev.getWorkingDaysPerWeek());
                    created.setWorkingHoursPerDay(prev.getWorkingHoursPerDay());
                    created.setBufferPercentage(prev.getBufferPercentage());
                    created.setEstimatedHours(prev.getEstimatedHours());
                }
                created.setFilePath(relativePath);
                created.setFileHash(fileHash);
                created.setFileLastModified(now);
                created.setRecordStatus("ACTIVE");
                created.setVersionNumber(nextVer);
                ProjectSchedule saved = projectScheduleRepository.save(created);
                return new PersistenceOutcome(saved.getId(), hadActive ? "REPLACED_WITH_NEW_VERSION" : "CREATED_INITIAL");
            }
            case PROJECT_METRICS -> {
                List<ProjectMetrics> activeList = projectMetricsRepository.findAllActiveByOpportunityId(oppId);
                int nextVer = projectMetricsRepository.findHistoryByOpportunityId(oppId).stream()
                        .mapToInt(pm -> pm.getVersionNumber() != null ? pm.getVersionNumber() : 1)
                        .max().orElse(0) + 1;
                boolean hadActive = !activeList.isEmpty();
                for (ProjectMetrics old : activeList) {
                    old.setRecordStatus("INACTIVE");
                    projectMetricsRepository.save(old);
                }
                ProjectMetrics created = new ProjectMetrics();
                created.setOpportunity(opportunity);
                created.setProjectName(opportunity.getOpportunityName());
                created.setFilePath(relativePath);
                created.setFileHash(fileHash);
                created.setFileLastModified(now);
                created.setRecordStatus("ACTIVE");
                created.setVersionNumber(nextVer);
                ProjectMetrics saved = projectMetricsRepository.save(created);
                return new PersistenceOutcome(saved.getId(), hadActive ? "REPLACED_WITH_NEW_VERSION" : "CREATED_INITIAL");
            }
            case ESTIMATION -> {
                List<EstimationAnalysis> activeList = estimationAnalysisRepository.findAllActiveByOpportunityId(oppId);
                int nextVer = estimationAnalysisRepository.findHistoryByOpportunityId(oppId).stream()
                        .mapToInt(e -> e.getVersionNumber() != null ? e.getVersionNumber() : 1)
                        .max().orElse(0) + 1;
                boolean hadActive = !activeList.isEmpty();
                EstimationAnalysis prev = activeList.isEmpty() ? null : activeList.get(0);
                for (EstimationAnalysis old : activeList) {
                    old.setRecordStatus("INACTIVE");
                    estimationAnalysisRepository.save(old);
                }
                EstimationAnalysis created = new EstimationAnalysis();
                created.setOpportunity(opportunity);
                if (prev != null) {
                    created.setActorWeight(prev.getActorWeight());
                    created.setUucp(prev.getUucp());
                    created.setTcf(prev.getTcf());
                    created.setEf(prev.getEf());
                    created.setUcp(prev.getUcp());
                    created.setHoursOfEffort(prev.getHoursOfEffort());
                    created.setCurrency(prev.getCurrency());
                    created.setHourlyRate(prev.getHourlyRate());
                    created.setProjectPrice(prev.getProjectPrice());
                    created.setBenchmarkProductivityRatio(prev.getBenchmarkProductivityRatio());
                }
                created.setCreatedAt(now);
                created.setUpdatedAt(now);
                created.setFilePath(relativePath);
                created.setFileName(storedFileName);
                created.setFileHash(fileHash);
                created.setFileLastModified(now);
                created.setRecordStatus("ACTIVE");
                created.setVersionNumber(nextVer);
                EstimationAnalysis saved = estimationAnalysisRepository.save(created);
                return new PersistenceOutcome(saved.getId(), hadActive ? "REPLACED_WITH_NEW_VERSION" : "CREATED_INITIAL");
            }
            case TEAM_ORGANIZATION -> {
                List<ProjectTeamOrganization> activeList = projectTeamOrganizationRepository.findAllActiveByOpportunityId(oppId);
                int nextVer = projectTeamOrganizationRepository.findHistoryByOpportunityId(oppId).stream()
                        .mapToInt(t -> t.getVersionNumber() != null ? t.getVersionNumber() : 1)
                        .max().orElse(0) + 1;
                boolean hadActive = !activeList.isEmpty();
                for (ProjectTeamOrganization old : activeList) {
                    old.setRecordStatus("INACTIVE");
                    projectTeamOrganizationRepository.save(old);
                }
                ProjectTeamOrganization created = ProjectTeamOrganization.builder()
                        .opportunityId(oppId)
                        .fileName(storedFileName)
                        .filePath(relativePath)
                        .fileType(extension)
                        .fileHash(fileHash)
                        .fileLastModified(now)
                        .recordStatus("ACTIVE")
                        .versionNumber(nextVer)
                        .build();
                ProjectTeamOrganization saved = projectTeamOrganizationRepository.save(created);
                return new PersistenceOutcome(saved.getId(), hadActive ? "REPLACED_WITH_NEW_VERSION" : "CREATED_INITIAL");
            }
            case TEST_CASES -> {
                List<TestCase> existingActive = testCaseRepository.findByOpportunityId(oppId);
                int nextVer = testCaseRepository.findHistoryByOpportunityId(oppId).stream()
                        .mapToInt(tc -> tc.getVersionNumber() != null ? tc.getVersionNumber() : 1)
                        .max().orElse(0) + 1;
                boolean hadActive = !existingActive.isEmpty();
                for (TestCase old : existingActive) {
                    old.setRecordStatus("INACTIVE");
                }
                if (hadActive) {
                    testCaseRepository.saveAll(existingActive);
                }
                TestCase created = TestCase.builder()
                        .opportunity(opportunity)
                        .reqId("UPLOADED")
                        .testCaseId("TC_UPLOADED_V" + nextVer)
                        .testCaseName(originalFileName)
                        .testCaseDescription("Uploaded Test Cases workbook: " + originalFileName)
                        .filePath(relativePath)
                        .fileHash(fileHash)
                        .fileLastModified(now)
                        .recordStatus("ACTIVE")
                        .versionNumber(nextVer)
                        .build();
                TestCase saved = testCaseRepository.save(created);
                return new PersistenceOutcome(saved.getId(), hadActive ? "REPLACED_WITH_NEW_VERSION" : "CREATED_INITIAL");
            }
            case REVIEW -> {
                List<DocumentReview> activeReviews = documentReviewRepository
                        .findAllActiveByOpportunityIdAndDocumentType(oppId, DocumentReviewType.SRS);
                int nextVer = documentReviewRepository
                        .findHistoryByOpportunityIdAndDocumentType(oppId, DocumentReviewType.SRS).stream()
                        .mapToInt(r -> r.getVersionNumber() != null ? r.getVersionNumber() : 1)
                        .max().orElse(0) + 1;
                boolean hadActive = !activeReviews.isEmpty();
                for (DocumentReview old : activeReviews) {
                    old.setRecordStatus("INACTIVE");
                    documentReviewRepository.save(old);
                }
                Srs activeSrs = srsRepository.findByOpportunityId(oppId).orElse(null);
                DocumentReview created = DocumentReview.builder()
                        .opportunity(opportunity)
                        .documentType(DocumentReviewType.SRS)
                        .originalGeneratedAt(now)
                        .cycle1ScheduledAt(now)
                        .cycle2ScheduledAt(now)
                        .dataSheetScheduledAt(now)
                        .dataSheetFilePath(relativePath)
                        .dataSheetGeneratedAt(now)
                        .dataSheetStatus(ReviewStatus.COMPLETED)
                        .recordStatus("ACTIVE")
                        .versionNumber(nextVer)
                        .documentRecordId(activeSrs != null ? activeSrs.getId() : null)
                        .documentVersion(activeSrs != null ? activeSrs.getVersionNumber() : null)
                        .build();
                DocumentReview saved = documentReviewRepository.save(created);
                return new PersistenceOutcome(saved.getId(), hadActive ? "REPLACED_WITH_NEW_VERSION" : "CREATED_INITIAL");
            }
            case MOM -> {
                int nextSeq = momRepository.findByOpportunityIdOrderByMeetingSequenceAsc(oppId).stream()
                        .mapToInt(m -> m.getMeetingSequence() != null ? m.getMeetingSequence() : 0)
                        .max()
                        .orElse(0) + 1;
                Mom mom = new Mom();
                mom.setOpportunityId(oppId);
                mom.setProjectName(opportunity.getOpportunityName());
                mom.setClientName(opportunity.getClientName());
                mom.setMeetingType("UPLOADED");
                mom.setMeetingSequence(nextSeq);
                mom.setMeetingDate(LocalDate.now());
                mom.setMeetingName(originalFileName);
                mom.setDocumentName(storedFileName);
                mom.setFilePath(relativePath);
                mom.setFileHash(fileHash);
                mom.setFileLastModified(now);
                mom.setCreatedAt(now);
                if (extractedDocxContent != null && !extractedDocxContent.isBlank()) {
                    mom.setDiscussionNotes(extractedDocxContent);
                }
                Mom saved = momRepository.save(mom);
                return new PersistenceOutcome(saved.getId(), "INSERTED_NEW");
            }
            case PSR -> {
                int nextVersion = projectStatusReportRepository.findByOpportunityIdOrderByVersionDesc(oppId).stream()
                        .mapToInt(p -> p.getVersion() != null ? p.getVersion() : 0)
                        .max()
                        .orElse(0) + 1;
                ProjectStatusReport psr = new ProjectStatusReport();
                psr.setOpportunity(opportunity);
                psr.setFileName(storedFileName);
                psr.setFileLocation(relativePath);
                psr.setGeneratedAt(now);
                psr.setReportDate(LocalDate.now());
                psr.setVersion(nextVersion);
                ProjectStatusReport saved = projectStatusReportRepository.save(psr);
                return new PersistenceOutcome(saved.getId(), "INSERTED_NEW");
            }
            case QPM -> {
                Integer maxSeq = qpmDocumentRepository.findMaxDocumentSequenceByOpportunityId(oppId);
                int nextSeq = (maxSeq != null ? maxSeq : 0) + 1;
                QpmDocument qpm = QpmDocument.builder()
                        .opportunity(opportunity)
                        .documentSequence(nextSeq)
                        .documentName(originalFileName)
                        .fileName(storedFileName)
                        .filePath(relativePath)
                        .fileHash(fileHash)
                        .fileLastModified(now)
                        .status(QpmStatus.GENERATED)
                        .generatedAt(now)
                        .build();
                QpmDocument saved = qpmDocumentRepository.save(qpm);
                return new PersistenceOutcome(saved.getId(), "INSERTED_NEW");
            }
            case CAR -> {
                CarAnalysis car = CarAnalysis.builder()
                        .opportunity(opportunity)
                        .carType("POSITIVE")
                        .problemStatement("Uploaded CAR document: " + originalFileName)
                        .status("OPEN")
                        .filePath(relativePath)
                        .fileHash(fileHash)
                        .fileLastModified(now)
                        .build();
                CarAnalysis saved = carAnalysisRepository.save(car);
                return new PersistenceOutcome(saved.getId(), "INSERTED_NEW");
            }
            case PROPOSAL -> {
                int nextVersion = proposalRepository.findFirstByOpportunity_IdOrderByVersionDesc(oppId)
                        .map(p -> p.getVersion() + 1)
                        .orElse(1);
                String mdContent = ("md".equals(extension) || "txt".equals(extension))
                        ? new String(fileBytes, StandardCharsets.UTF_8)
                        : "Uploaded proposal document: " + originalFileName;
                Proposal proposal = new Proposal();
                proposal.setOpportunity(opportunity);
                proposal.setTitle(originalFileName);
                proposal.setMarkdownContent(mdContent);
                proposal.setProposalDirectory(destinationFolder.toString());
                if ("md".equals(extension) || "txt".equals(extension)) {
                    proposal.setMarkdownFilePath(destinationPath.toString());
                } else {
                    proposal.setGeneratedDocPath(destinationPath.toString());
                }
                proposal.setFileName(storedFileName);
                proposal.setFileType(extension);
                proposal.setFileHash(fileHash);
                proposal.setFileLastModified(now);
                proposal.setVersion(nextVersion);
                Proposal saved = proposalRepository.save(proposal);
                return new PersistenceOutcome(saved.getId(), "INSERTED_NEW");
            }
        }
        throw new BadRequestException("Unsupported module: " + module);
    }

    private Optional<String> findExistingSingleDocRelativePath(Long oppId, UploadDocumentModule module) {
        return switch (module) {
            case SRS -> srsRepository.findByOpportunityId(oppId).map(Srs::getFilePath);
            case SDD -> sddRepository.findByOpportunityId(oppId).map(Sdd::getFilePath);
            case PMP -> pmpRepository.findByOpportunityId(oppId).map(Pmp::getFilePath);
            case RTM -> rtmRepository.findByOpportunityId(oppId).map(Rtm::getFilePath);
            case DAR -> darRepository.findByOpportunityId(oppId).map(Dar::getFilePath);
            case PROJECT_SCHEDULE -> projectScheduleRepository.findByOpportunityId(oppId).map(ProjectSchedule::getFilePath);
            case PROJECT_METRICS -> projectMetricsRepository.findByOpportunityId(oppId).map(ProjectMetrics::getFilePath);
            case ESTIMATION -> estimationAnalysisRepository.findByOpportunityId(oppId).map(EstimationAnalysis::getFilePath);
            case TEAM_ORGANIZATION -> projectTeamOrganizationRepository.findByOpportunityId(oppId).map(ProjectTeamOrganization::getFilePath);
            case TEST_CASES -> testCaseRepository.findByOpportunityId(oppId).stream()
                    .map(TestCase::getFilePath)
                    .filter(p -> p != null && !p.isBlank())
                    .findFirst();
            case REVIEW -> documentReviewRepository.findByOpportunityId(oppId).stream()
                    .map(DocumentReview::getDataSheetFilePath)
                    .filter(p -> p != null && !p.isBlank())
                    .findFirst();
            default -> Optional.empty();
        };
    }

    private String resolveTargetRelativeFolder(Long opportunityId, UploadDocumentModule module) {
        if (module == UploadDocumentModule.PROPOSAL) {
            int nextVersion = proposalRepository.findFirstByOpportunity_IdOrderByVersionDesc(opportunityId)
                    .map(p -> p.getVersion() + 1)
                    .orElse(1);
            return "proposal-v" + nextVersion;
        }
        return module.getRelativeFolder();
    }

    private String sanitizeFileName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new BadRequestException("Uploaded filename is missing.");
        }
        String cleaned = StringUtils.cleanPath(rawName.trim());
        if (cleaned.contains("..") || cleaned.contains("/") || cleaned.contains("\\") || cleaned.indexOf('\0') >= 0) {
            throw new BadRequestException("Unsafe filename detected: " + rawName);
        }
        String baseName = Path.of(cleaned).getFileName().toString();
        if (baseName.startsWith("~$") || baseName.startsWith(".")) {
            throw new BadRequestException("Temporary or hidden filenames are not allowed: " + baseName);
        }
        return baseName;
    }

    private String extractExtension(String fileName) {
        int idx = fileName.lastIndexOf('.');
        if (idx <= 0 || idx == fileName.length() - 1) {
            throw new BadRequestException("Uploaded file must have a valid file extension.");
        }
        return fileName.substring(idx + 1).toLowerCase(Locale.ROOT);
    }

    private String extractExtensionSafe(String fileName) {
        int idx = fileName.lastIndexOf('.');
        if (idx <= 0 || idx == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(idx + 1).toLowerCase(Locale.ROOT);
    }

    private MediaType resolveMediaType(String ext) {
        return switch (ext) {
            case "pdf" -> MediaType.APPLICATION_PDF;
            case "docx" -> MediaType.parseMediaType(DOCX_MIME_TYPE);
            case "xlsx" -> MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case "xls" -> MediaType.parseMediaType("application/vnd.ms-excel");
            case "csv" -> MediaType.parseMediaType("text/csv");
            case "md" -> MediaType.parseMediaType("text/markdown");
            case "txt" -> MediaType.TEXT_PLAIN;
            default -> MediaType.APPLICATION_OCTET_STREAM;
        };
    }

    private void validateExtension(UploadDocumentModule module, String extension) {
        if (!UploadDocumentModule.ALL_SUPPORTED_EXTENSIONS.contains(extension)) {
            throw new BadRequestException(
                    "Unsupported file extension '." + extension + "'. Supported formats: "
                            + UploadDocumentModule.ALL_SUPPORTED_EXTENSIONS);
        }
        if (!module.getAllowedExtensions().contains(extension)) {
            throw new BadRequestException(
                    "File extension '." + extension + "' is not supported for module "
                            + module.getDisplayName() + ". Allowed extensions: " + module.getAllowedExtensions());
        }
    }

    private void validateMimeType(String extension, String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return;
        }
        String normalized = contentType.trim().toLowerCase(Locale.ROOT);
        int semicolon = normalized.indexOf(';');
        if (semicolon > 0) {
            normalized = normalized.substring(0, semicolon).trim();
        }
        if (PROHIBITED_MIME_TYPES.contains(normalized)) {
            throw new BadRequestException("Prohibited file MIME type: " + contentType);
        }
        if ("docx".equals(extension)
                && !DOCX_MIME_TYPE.equals(normalized)
                && !"application/octet-stream".equals(normalized)
                && !"application/zip".equals(normalized)) {
            throw new BadRequestException(
                    "Invalid MIME type '" + contentType + "' for DOCX file. Expected " + DOCX_MIME_TYPE);
        }
    }

    public String validateAndExtractDocx(byte[] fileBytes, String fileName) {
        try (ByteArrayInputStream bais = new ByteArrayInputStream(fileBytes);
             XWPFDocument document = new XWPFDocument(bais)) {
            StringBuilder extracted = new StringBuilder();
            for (IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    String text = paragraph.getText();
                    if (text != null && !text.isBlank()) {
                        String style = paragraph.getStyle();
                        if (style != null && (style.toLowerCase(Locale.ROOT).contains("heading")
                                || style.equalsIgnoreCase("Title"))) {
                            extracted.append("## ").append(text.trim()).append('\n');
                        } else {
                            extracted.append(text.trim()).append('\n');
                        }
                    }
                } else if (element instanceof XWPFTable table) {
                    for (XWPFTableRow row : table.getRows()) {
                        StringBuilder rowText = new StringBuilder();
                        for (XWPFTableCell cell : row.getTableCells()) {
                            String cellText = cell.getText();
                            if (cellText != null && !cellText.isBlank()) {
                                if (rowText.length() > 0) {
                                    rowText.append(" | ");
                                }
                                rowText.append(cellText.trim());
                            }
                        }
                        if (rowText.length() > 0) {
                            extracted.append(rowText).append('\n');
                        }
                    }
                }
            }
            return extracted.toString().trim();
        } catch (Exception ex) {
            throw new BadRequestException(
                    "Invalid or corrupted DOCX file '" + fileName + "': " + ex.getMessage());
        }
    }

    private String resolveUniqueFileNameIfExists(Path folder, String originalFileName) {
        Path candidate = folder.resolve(originalFileName).normalize();
        if (!Files.exists(candidate)) {
            return originalFileName;
        }
        int dotIdx = originalFileName.lastIndexOf('.');
        String base = dotIdx > 0 ? originalFileName.substring(0, dotIdx) : originalFileName;
        String ext = dotIdx > 0 ? originalFileName.substring(dotIdx) : "";
        String suffix = "_" + LocalDateTime.now().format(UNIQUE_TS) + "_" + UUID.randomUUID().toString().substring(0, 6);
        return base + suffix + ext;
    }

    private void writeBytesSafely(Path folder, Path destination, byte[] bytes) throws IOException {
        Path tempFile = Files.createTempFile(folder, "upload-", ".tmp");
        try {
            Files.write(tempFile, bytes);
            try {
                Files.move(tempFile, destination, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tempFile, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    private void cleanupAfterFailure(Path writtenFile, Path backupFile, Path backedUpFromPath) {
        try {
            if (writtenFile != null) {
                Files.deleteIfExists(writtenFile);
            }
            if (backupFile != null && backedUpFromPath != null && Files.exists(backupFile) && !Files.exists(backedUpFromPath)) {
                Files.move(backupFile, backedUpFromPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException cleanupEx) {
            log.warn("Cleanup after upload failure encountered an issue: {}", cleanupEx.getMessage());
        }
    }

    private String computeSha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute SHA-256 hash", e);
        }
    }

    private void deactivateDocumentReviews(Long oppId, DocumentReviewType reviewType) {
        List<DocumentReview> active = documentReviewRepository
                .findAllActiveByOpportunityIdAndDocumentType(oppId, reviewType);
        for (DocumentReview review : active) {
            review.setRecordStatus("INACTIVE");
            documentReviewRepository.save(review);
        }
        if (documentReviewVersionRepository != null) {
            List<DocumentReviewVersion> activeVersions = documentReviewVersionRepository
                    .findAllActiveByOpportunityAndModule(oppId, reviewType.name());
            for (DocumentReviewVersion v : activeVersions) {
                v.setRecordStatus("INACTIVE");
                documentReviewVersionRepository.save(v);
            }
        }
    }

    private void deactivatePmpReviews(Long oppId) {
        List<PmpReview> active = pmpReviewRepository.findAllActiveByOpportunityId(oppId);
        for (PmpReview review : active) {
            review.setRecordStatus("INACTIVE");
            pmpReviewRepository.save(review);
            List<PmpReviewDocument> docs = pmpReviewDocumentRepository.findByReviewId(review.getId());
            for (PmpReviewDocument doc : docs) {
                doc.setRecordStatus("INACTIVE");
                pmpReviewDocumentRepository.save(doc);
            }
        }
    }

    private void deactivateDarReviews(Long oppId) {
        List<DarReview> active = darReviewRepository.findAllActiveByOpportunityId(oppId);
        for (DarReview review : active) {
            review.setRecordStatus("INACTIVE");
            darReviewRepository.save(review);
        }
    }

    @Transactional(readOnly = true)
    public List<DocumentVersionHistoryDto> getDocumentHistory(Long opportunityId, String moduleInput) {
        if (opportunityId == null || opportunityId <= 0) {
            throw new BadRequestException("Valid opportunityId is required.");
        }
        final UploadDocumentModule module;
        try {
            module = UploadDocumentModule.fromInput(moduleInput);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(ex.getMessage());
        }

        return switch (module) {
            case SRS -> srsRepository.findHistoryByOpportunityId(opportunityId).stream()
                    .map(s -> toHistoryDto(opportunityId, module, s.getId(), s.getVersionNumber(),
                            s.getRecordStatus(), s.getFilePath(), s.getFileHash(), s.getFileLastModified()))
                    .toList();
            case SDD -> sddRepository.findHistoryByOpportunityId(opportunityId).stream()
                    .map(s -> toHistoryDto(opportunityId, module, s.getId(), s.getVersionNumber(),
                            s.getRecordStatus(), s.getFilePath(), s.getFileHash(), s.getFileLastModified()))
                    .toList();
            case PMP -> pmpRepository.findHistoryByOpportunityId(opportunityId).stream()
                    .map(p -> toHistoryDto(opportunityId, module, p.getId(), p.getVersionNumber(),
                            p.getRecordStatus(), p.getFilePath(), p.getFileHash(), p.getFileLastModified()))
                    .toList();
            case RTM -> rtmRepository.findHistoryByOpportunityId(opportunityId).stream()
                    .map(r -> toHistoryDto(opportunityId, module, r.getId(), r.getVersionNumber(),
                            r.getRecordStatus(), r.getFilePath(), r.getFileHash(), r.getFileLastModified()))
                    .toList();
            case DAR -> darRepository.findHistoryByOpportunityId(opportunityId).stream()
                    .map(d -> toHistoryDto(opportunityId, module, d.getId(), d.getVersionNumber(),
                            d.getRecordStatus(), d.getFilePath(), d.getFileHash(), d.getFileLastModified()))
                    .toList();
            case PROJECT_SCHEDULE -> projectScheduleRepository.findHistoryByOpportunityId(opportunityId).stream()
                    .map(ps -> toHistoryDto(opportunityId, module, ps.getId(), ps.getVersionNumber(),
                            ps.getRecordStatus(), ps.getFilePath(), ps.getFileHash(), ps.getFileLastModified()))
                    .toList();
            case PROJECT_METRICS -> projectMetricsRepository.findHistoryByOpportunityId(opportunityId).stream()
                    .map(pm -> toHistoryDto(opportunityId, module, pm.getId(), pm.getVersionNumber(),
                            pm.getRecordStatus(), pm.getFilePath(), pm.getFileHash(), pm.getFileLastModified()))
                    .toList();
            case ESTIMATION -> estimationAnalysisRepository.findHistoryByOpportunityId(opportunityId).stream()
                    .map(e -> toHistoryDto(opportunityId, module, e.getId(), e.getVersionNumber(),
                            e.getRecordStatus(), e.getFilePath(), e.getFileHash(), e.getFileLastModified()))
                    .toList();
            case TEAM_ORGANIZATION -> projectTeamOrganizationRepository.findHistoryByOpportunityId(opportunityId).stream()
                    .map(t -> toHistoryDto(opportunityId, module, t.getId(), t.getVersionNumber(),
                            t.getRecordStatus(), t.getFilePath(), t.getFileHash(), t.getFileLastModified()))
                    .toList();
            case TEST_CASES -> testCaseRepository.findHistoryByOpportunityId(opportunityId).stream()
                    .map(tc -> toHistoryDto(opportunityId, module, tc.getId(), tc.getVersionNumber(),
                            tc.getRecordStatus(), tc.getFilePath(), tc.getFileHash(), tc.getFileLastModified()))
                    .toList();
            case MOM -> momRepository.findByOpportunityIdOrderByMeetingSequenceAsc(opportunityId).stream()
                    .map(m -> toHistoryDto(opportunityId, module, m.getId(), m.getMeetingSequence(),
                            "ACTIVE", m.getFilePath(), m.getFileHash(), m.getFileLastModified()))
                    .toList();
            case PSR -> projectStatusReportRepository.findByOpportunityIdOrderByVersionDesc(opportunityId).stream()
                    .map(p -> toHistoryDto(opportunityId, module, p.getId(), p.getVersion(),
                            "ACTIVE", p.getFileLocation(), null, p.getGeneratedAt()))
                    .toList();
            case QPM -> qpmDocumentRepository.findByOpportunityIdOrderByGeneratedAtDescIdDesc(opportunityId).stream()
                    .map(q -> toHistoryDto(opportunityId, module, q.getId(), q.getDocumentSequence(),
                            "ACTIVE", q.getFilePath(), q.getFileHash(), q.getFileLastModified()))
                    .toList();
            case CAR -> carAnalysisRepository.findByOpportunityIdOrderByCreatedAtDesc(opportunityId).stream()
                    .map(c -> toHistoryDto(opportunityId, module, c.getId(), 1,
                            "ACTIVE", c.getFilePath(), c.getFileHash(), c.getFileLastModified()))
                    .toList();
            case PROPOSAL -> proposalRepository.findByOpportunityId(opportunityId).stream()
                    .map(p -> toHistoryDto(opportunityId, module, p.getId(), p.getVersion(),
                            "ACTIVE",
                            p.getGeneratedDocPath() != null ? p.getGeneratedDocPath() : p.getMarkdownFilePath(),
                            p.getFileHash(), p.getFileLastModified()))
                    .toList();
            case REVIEW -> documentReviewRepository.findByOpportunityId(opportunityId).stream()
                    .map(r -> toHistoryDto(opportunityId, module, r.getId(), r.getVersionNumber(),
                            r.getRecordStatus(), r.getDataSheetFilePath(), null, r.getUpdatedAt()))
                    .toList();
        };
    }

    private DocumentVersionHistoryDto toHistoryDto(
            Long oppId,
            UploadDocumentModule module,
            Long recordId,
            Integer versionNumber,
            String recordStatus,
            String relPath,
            String fileHash,
            LocalDateTime lastModified) {
        String effectiveStatus = (recordStatus == null || recordStatus.isBlank()) ? "ACTIVE" : recordStatus;
        String fileName = null;
        if (relPath != null && !relPath.isBlank()) {
            fileName = Path.of(relPath.replace('\\', '/')).getFileName().toString();
        }
        return new DocumentVersionHistoryDto(
                recordId,
                oppId,
                module.name(),
                versionNumber != null ? versionNumber : 1,
                effectiveStatus,
                fileName,
                relPath,
                fileHash,
                lastModified,
                "ACTIVE".equalsIgnoreCase(effectiveStatus));
    }

    private String buildResultMessage(UploadDocumentModule module, String operation, String originalFileName) {
        return switch (operation) {
            case "REPLACED_WITH_NEW_VERSION", "UPDATED_EXISTING" -> module.getDisplayName()
                    + " document '" + originalFileName
                    + "' uploaded. New ACTIVE version created, previous record marked INACTIVE, and previous physical file preserved in Backup.";
            case "CREATED_INITIAL" -> module.getDisplayName()
                    + " document '" + originalFileName
                    + "' uploaded and initial ACTIVE database record created.";
            default -> module.getDisplayName()
                    + " document '" + originalFileName
                    + "' uploaded and added as a new ACTIVE database record.";
        };
    }
}
