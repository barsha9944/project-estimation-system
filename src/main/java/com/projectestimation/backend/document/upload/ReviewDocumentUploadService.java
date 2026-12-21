package com.projectestimation.backend.document.upload;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import com.projectestimation.backend.common.exception.BadRequestException;
import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.common.sync.DocumentChangeEvent;
import com.projectestimation.backend.common.sync.DocumentSyncService;
import com.projectestimation.backend.dar.model.Dar;
import com.projectestimation.backend.dar.repository.DarRepository;
import com.projectestimation.backend.dar.review.entity.DarReview;
import com.projectestimation.backend.dar.review.repository.DarReviewRepository;
import com.projectestimation.backend.document.upload.OpportunityDocumentUploadService.DownloadableDocument;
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
import com.projectestimation.backend.review.model.ReviewStatus;
import com.projectestimation.backend.review.repository.DocumentReviewRepository;
import com.projectestimation.backend.review.repository.DocumentReviewVersionRepository;
import com.projectestimation.backend.sdd.model.Sdd;
import com.projectestimation.backend.sdd.repository.SddRepository;
import com.projectestimation.backend.srs.model.Srs;
import com.projectestimation.backend.srs.repository.SrsRepository;

@Service
public class ReviewDocumentUploadService {

    private static final Logger log = LoggerFactory.getLogger(ReviewDocumentUploadService.class);
    private static final long MAX_FILE_SIZE_BYTES = 15L * 1024L * 1024L;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("docx", "pdf", "xlsx", "xls", "csv", "txt", "md");

    private final OpportunityRepository opportunityRepository;
    private final OpportunityDocumentStorageService documentStorageService;
    private final DocumentSyncService documentSyncService;
    private final SrsRepository srsRepository;
    private final SddRepository sddRepository;
    private final PmpRepository pmpRepository;
    private final DarRepository darRepository;
    private final DocumentReviewRepository documentReviewRepository;
    private final DocumentReviewVersionRepository documentReviewVersionRepository;
    private final PmpReviewRepository pmpReviewRepository;
    private final PmpReviewDocumentRepository pmpReviewDocumentRepository;
    private final DarReviewRepository darReviewRepository;

    public ReviewDocumentUploadService(
            OpportunityRepository opportunityRepository,
            OpportunityDocumentStorageService documentStorageService,
            DocumentSyncService documentSyncService,
            SrsRepository srsRepository,
            SddRepository sddRepository,
            PmpRepository pmpRepository,
            DarRepository darRepository,
            DocumentReviewRepository documentReviewRepository,
            DocumentReviewVersionRepository documentReviewVersionRepository,
            PmpReviewRepository pmpReviewRepository,
            PmpReviewDocumentRepository pmpReviewDocumentRepository,
            DarReviewRepository darReviewRepository) {
        this.opportunityRepository = opportunityRepository;
        this.documentStorageService = documentStorageService;
        this.documentSyncService = documentSyncService;
        this.srsRepository = srsRepository;
        this.sddRepository = sddRepository;
        this.pmpRepository = pmpRepository;
        this.darRepository = darRepository;
        this.documentReviewRepository = documentReviewRepository;
        this.documentReviewVersionRepository = documentReviewVersionRepository;
        this.pmpReviewRepository = pmpReviewRepository;
        this.pmpReviewDocumentRepository = pmpReviewDocumentRepository;
        this.darReviewRepository = darReviewRepository;
    }

    @Transactional(rollbackFor = Exception.class)
    public ReviewVersionHistoryDto uploadReview(
            Long opportunityId,
            String moduleInput,
            String reviewTypeInput,
            MultipartFile file) {
        if (opportunityId == null || opportunityId <= 0) {
            throw new BadRequestException("Valid opportunityId is required.");
        }
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Uploaded review file is empty or missing.");
        }
        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new BadRequestException("Review file size exceeds maximum allowed limit of 15 MB.");
        }

        String module = normalizeModule(moduleInput);
        String reviewType = normalizeReviewType(module, reviewTypeInput);
        String originalFileName = sanitizeFileName(file.getOriginalFilename());
        String ext = extractExtension(originalFileName);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new BadRequestException("Unsupported review file extension '." + ext + "'.");
        }

        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));
        if (opportunity.getProjectFolderPath() == null || opportunity.getProjectFolderPath().isBlank()) {
            throw new BadRequestException("Opportunity does not have a valid projectFolderPath configured.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new BadRequestException("Failed to read uploaded review file: " + ex.getMessage());
        }
        if (bytes.length == 0) {
            throw new BadRequestException("Uploaded review file contains zero bytes.");
        }
        if ("docx".equals(ext)) {
            validateDocx(bytes, originalFileName);
        }

        String hash = computeSha256(bytes);
        Path oppRoot = Path.of(opportunity.getProjectFolderPath()).toAbsolutePath().normalize();
        String targetFolderRel = resolveReviewFolder(module);
        Path destinationFolder = oppRoot.resolve(targetFolderRel).toAbsolutePath().normalize();
        if (!destinationFolder.startsWith(oppRoot)) {
            throw new BadRequestException("Resolved review folder is outside project root.");
        }

        LocalDateTime now = LocalDateTime.now();
        try {
            Files.createDirectories(destinationFolder);
            String uniqueName = resolveUniqueFileName(destinationFolder, originalFileName);
            Path destinationPath = destinationFolder.resolve(uniqueName).toAbsolutePath().normalize();
            writeBytesSafely(destinationFolder, destinationPath, bytes);
            String relativePath = oppRoot.relativize(destinationPath).toString().replace('\\', '/');

            ReviewVersionHistoryDto savedDto = switch (module) {
                case "SRS", "SDD" -> persistDocumentReview(
                        opportunity, module, reviewType, relativePath, uniqueName, hash, now);
                case "PMP" -> persistPmpReviewDocument(
                        opportunity, reviewType, relativePath, uniqueName, now);
                case "DAR" -> persistDarReview(
                        opportunity, relativePath, hash, originalFileName, now);
                default -> throw new BadRequestException("Module does not support review workflow: " + module);
            };

            if (documentSyncService != null) {
                documentSyncService.publishEvent(DocumentChangeEvent.of(
                        opportunityId,
                        module + "_REVIEW",
                        relativePath,
                        "UPLOADED",
                        hash,
                        module + " review uploaded: " + originalFileName));
            }
            return savedDto;
        } catch (BadRequestException | ResourceNotFoundException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to save uploaded review: " + ex.getMessage(), ex);
        }
    }

    @Transactional(readOnly = true)
    public List<ReviewVersionHistoryDto> getReviewHistory(
            Long opportunityId,
            String moduleInput,
            String reviewTypeInput) {
        String module = normalizeModule(moduleInput);
        String reviewType = (reviewTypeInput == null || reviewTypeInput.isBlank())
                ? null
                : normalizeReviewType(module, reviewTypeInput);

        return switch (module) {
            case "SRS", "SDD" -> {
                List<DocumentReviewVersion> versions = documentReviewVersionRepository
                        .findHistory(opportunityId, module, reviewType);
                yield versions.stream()
                        .map(v -> toDto(
                                v.getId(),
                                opportunityId,
                                module,
                                v.getReviewType(),
                                v.getVersionNumber(),
                                v.getRecordStatus(),
                                v.getDocumentRecordId(),
                                v.getDocumentVersion(),
                                v.getFilePath(),
                                v.getUploadedAt(),
                                "ACTIVE".equalsIgnoreCase(v.getRecordStatus())))
                        .toList();
            }
            case "PMP" -> {
                List<PmpReview> reviews = pmpReviewRepository.findHistoryByOpportunityId(opportunityId);
                List<ReviewVersionHistoryDto> result = new java.util.ArrayList<>();
                for (PmpReview pr : reviews) {
                    for (PmpReviewDocument doc : pmpReviewDocumentRepository.findByReviewId(pr.getId())) {
                        if (reviewType != null && !reviewType.equalsIgnoreCase(doc.getDocumentType())) {
                            continue;
                        }
                        if (doc.getFilePath() == null || doc.getFilePath().isBlank()) {
                            continue;
                        }
                        boolean active = !"INACTIVE".equalsIgnoreCase(pr.getRecordStatus())
                                && !"INACTIVE".equalsIgnoreCase(doc.getRecordStatus());
                        result.add(toDto(doc.getId(), opportunityId, "PMP", doc.getDocumentType(),
                                doc.getVersionNumber(),
                                active ? "ACTIVE" : "INACTIVE",
                                doc.getDocumentRecordId() != null ? doc.getDocumentRecordId() : pr.getDocumentRecordId(),
                                doc.getDocumentVersion() != null ? doc.getDocumentVersion() : pr.getDocumentVersion(),
                                doc.getFilePath(), doc.getGeneratedAt(), active));
                    }
                }
                yield result;
            }
            case "DAR" -> darReviewRepository.findHistoryByOpportunityId(opportunityId).stream()
                    .filter(dr -> dr.getFilePath() != null && !dr.getFilePath().isBlank())
                    .map(dr -> toDto(dr.getId(), opportunityId, "DAR", "DAR_REVIEW", dr.getVersionNumber(),
                            dr.getRecordStatus(), dr.getDocumentRecordId(), dr.getDocumentVersion(),
                            dr.getFilePath(), dr.getFileLastModified(),
                            !"INACTIVE".equalsIgnoreCase(dr.getRecordStatus())))
                    .toList();
            default -> throw new BadRequestException("Unsupported review module: " + module);
        };
    }

    @Transactional(readOnly = true)
    public DownloadableDocument loadReviewFile(
            Long opportunityId,
            String moduleInput,
            String reviewTypeInput,
            Long recordId) {
        if (opportunityId == null || opportunityId <= 0) {
            throw new BadRequestException("Valid opportunityId is required.");
        }
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));

        String module = normalizeModule(moduleInput);
        String reviewType = normalizeReviewType(module, reviewTypeInput);
        String storedPath = null;

        if ("SRS".equals(module) || "SDD".equals(module)) {
            if (recordId != null) {
                DocumentReviewVersion version = documentReviewVersionRepository.findById(recordId)
                        .orElseThrow(() -> new ResourceNotFoundException("Review record not found: " + recordId));
                if (!Objects.equals(opportunityId, version.getOpportunityId())
                        || !module.equalsIgnoreCase(version.getDocumentModule())
                        || !reviewType.equalsIgnoreCase(version.getReviewType())) {
                    throw new ResourceNotFoundException(
                            "Review record " + recordId + " does not belong to opportunity " + opportunityId
                                    + " / " + module + " / " + reviewType);
                }
                validateDocumentOwnership(opportunityId, module, version.getDocumentRecordId());
                storedPath = version.getFilePath();
            } else {
                Optional<DocumentReviewVersion> activeVersion = documentReviewVersionRepository
                        .findActive(opportunityId, module, reviewType);
                if (activeVersion.isPresent()) {
                    DocumentReviewVersion v = activeVersion.get();
                    validateDocumentOwnership(opportunityId, module, v.getDocumentRecordId());
                    storedPath = v.getFilePath();
                } else {
                    DocumentReviewType type = "SRS".equals(module) ? DocumentReviewType.SRS : DocumentReviewType.SDD;
                    DocumentReview dr = documentReviewRepository
                            .findByOpportunityIdAndDocumentType(opportunityId, type)
                            .orElse(null);
                    if (dr != null) {
                        storedPath = switch (reviewType) {
                            case "CYCLE1" -> dr.getCycle1FilePath();
                            case "CYCLE2" -> dr.getCycle2FilePath();
                            default -> dr.getDataSheetFilePath();
                        };
                    }
                }
            }
        } else if ("PMP".equals(module)) {
            PmpReviewDocument doc;
            if (recordId != null) {
                doc = pmpReviewDocumentRepository.findById(recordId)
                        .orElseThrow(() -> new ResourceNotFoundException("PMP review record not found: " + recordId));
                if (doc.getReview() == null
                        || !Objects.equals(opportunityId, doc.getReview().getOpportunityId())
                        || !reviewType.equalsIgnoreCase(doc.getDocumentType())) {
                    throw new ResourceNotFoundException(
                            "PMP review record " + recordId + " does not belong to opportunity " + opportunityId
                                    + " / " + reviewType);
                }
                validateDocumentOwnership(opportunityId, "PMP", doc.getDocumentRecordId());
            } else {
                PmpReview activeReview = pmpReviewRepository.findByOpportunityId(opportunityId)
                        .orElseThrow(() -> new ResourceNotFoundException("Active PMP review not found for opportunity " + opportunityId));
                doc = pmpReviewDocumentRepository.findByReviewId(activeReview.getId()).stream()
                        .filter(d -> reviewType.equalsIgnoreCase(d.getDocumentType())
                                && !"INACTIVE".equalsIgnoreCase(d.getRecordStatus()))
                        .findFirst()
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "Active PMP review document not found for " + reviewType));
            }
            storedPath = doc.getFilePath();
        } else if ("DAR".equals(module)) {
            DarReview dr;
            if (recordId != null) {
                dr = darReviewRepository.findById(recordId)
                        .orElseThrow(() -> new ResourceNotFoundException("DAR review record not found: " + recordId));
                if (!Objects.equals(opportunityId, dr.getOpportunityId())) {
                    throw new ResourceNotFoundException(
                            "DAR review record " + recordId + " does not belong to opportunity " + opportunityId);
                }
                validateDocumentOwnership(opportunityId, "DAR", dr.getDocumentRecordId());
            } else {
                dr = darReviewRepository.findByOpportunityId(opportunityId)
                        .orElseThrow(() -> new ResourceNotFoundException("Active DAR review not found for opportunity " + opportunityId));
            }
            storedPath = dr.getFilePath();
        }

        if (storedPath == null || storedPath.isBlank()) {
            throw new ResourceNotFoundException("Review file not found for " + module + " / " + reviewType);
        }

        try {
            Path resolved = documentStorageService.resolveStoredFilePath(opportunityId, storedPath);
            if (opportunity.getProjectFolderPath() != null && !opportunity.getProjectFolderPath().isBlank()) {
                Path oppRoot = Path.of(opportunity.getProjectFolderPath()).toAbsolutePath().normalize();
                if (!resolved.toAbsolutePath().normalize().startsWith(oppRoot)) {
                    throw new ResourceNotFoundException("Review file path is outside opportunity root.");
                }
            }
            if (!Files.exists(resolved) || !Files.isRegularFile(resolved)) {
                throw new ResourceNotFoundException("Review physical file missing: " + storedPath);
            }
            byte[] bytes = Files.readAllBytes(resolved);
            String fileName = resolved.getFileName().toString();
            String ext = extractExtension(fileName);
            return new DownloadableDocument(fileName, resolveMediaType(ext), bytes);
        } catch (ResourceNotFoundException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read review file: " + ex.getMessage(), ex);
        }
    }

    private void validateDocumentOwnership(Long opportunityId, String module, Long documentRecordId) {
        if (documentRecordId == null) {
            return;
        }
        boolean valid = switch (module) {
            case "SRS" -> srsRepository.findById(documentRecordId)
                    .map(s -> s.getOpportunity() != null && Objects.equals(opportunityId, s.getOpportunity().getId()))
                    .orElse(false);
            case "SDD" -> sddRepository.findById(documentRecordId)
                    .map(s -> s.getOpportunity() != null && Objects.equals(opportunityId, s.getOpportunity().getId()))
                    .orElse(false);
            case "PMP" -> pmpRepository.findById(documentRecordId)
                    .map(p -> p.getOpportunity() != null && Objects.equals(opportunityId, p.getOpportunity().getId()))
                    .orElse(false);
            case "DAR" -> darRepository.findById(documentRecordId)
                    .map(d -> Objects.equals(opportunityId, d.getOpportunityId()))
                    .orElse(false);
            default -> false;
        };
        if (!valid) {
            throw new ResourceNotFoundException(
                    "Document record " + documentRecordId + " does not belong to opportunity " + opportunityId
                            + " / " + module);
        }
    }

    private ReviewVersionHistoryDto persistDocumentReview(
            Opportunity opportunity,
            String module,
            String reviewType,
            String relativePath,
            String fileName,
            String fileHash,
            LocalDateTime now) {
        Long oppId = opportunity.getId();
        DocumentReviewType docType = "SRS".equals(module) ? DocumentReviewType.SRS : DocumentReviewType.SDD;

        Long docRecordId = null;
        Integer docVersion = null;
        if ("SRS".equals(module)) {
            Srs srs = srsRepository.findByOpportunityId(oppId).orElse(null);
            if (srs != null) {
                docRecordId = srs.getId();
                docVersion = srs.getVersionNumber();
            }
        } else {
            Sdd sdd = sddRepository.findByOpportunityId(oppId).orElse(null);
            if (sdd != null) {
                docRecordId = sdd.getId();
                docVersion = sdd.getVersionNumber();
            }
        }

        // 1. Independently version the specific review slot (CYCLE1 / CYCLE2 / DATASHEET)
        List<DocumentReviewVersion> slotActive = documentReviewVersionRepository
                .findAllActiveByOpportunityModuleAndType(oppId, module, reviewType);
        int nextSlotVer = documentReviewVersionRepository
                .findHistory(oppId, module, reviewType).stream()
                .mapToInt(v -> v.getVersionNumber() != null ? v.getVersionNumber() : 1)
                .max().orElse(0) + 1;

        for (DocumentReviewVersion oldSlot : slotActive) {
            if (oldSlot.getFilePath() != null) {
                backupSafe(oppId, oldSlot.getFilePath());
            }
            oldSlot.setRecordStatus("INACTIVE");
            documentReviewVersionRepository.save(oldSlot);
        }

        DocumentReviewVersion createdVersion = DocumentReviewVersion.builder()
                .opportunityId(oppId)
                .documentModule(module)
                .reviewType(reviewType)
                .documentRecordId(docRecordId)
                .documentVersion(docVersion)
                .versionNumber(nextSlotVer)
                .recordStatus("ACTIVE")
                .fileName(fileName)
                .filePath(relativePath)
                .fileHash(fileHash)
                .uploadedAt(now)
                .build();
        DocumentReviewVersion savedVersion = documentReviewVersionRepository.save(createdVersion);

        // 2. Keep DocumentReview status row synced ONLY for the same active documentRecordId
        //    Never copy old review files across different document versions.
        DocumentReview currentReview = documentReviewRepository
                .findByOpportunityIdAndDocumentType(oppId, docType)
                .orElse(null);
        if (currentReview != null && docRecordId != null
                && currentReview.getDocumentRecordId() != null
                && !Objects.equals(docRecordId, currentReview.getDocumentRecordId())) {
            currentReview.setRecordStatus("INACTIVE");
            documentReviewRepository.save(currentReview);
            currentReview = null;
        }
        if (currentReview == null) {
            currentReview = DocumentReview.builder()
                    .opportunity(opportunity)
                    .documentType(docType)
                    .originalGeneratedAt(now)
                    .cycle1ScheduledAt(now)
                    .cycle2ScheduledAt(now)
                    .dataSheetScheduledAt(now)
                    .recordStatus("ACTIVE")
                    .versionNumber(1)
                    .documentRecordId(docRecordId)
                    .documentVersion(docVersion)
                    .build();
        } else {
            currentReview.setDocumentRecordId(docRecordId);
            currentReview.setDocumentVersion(docVersion);
        }

        switch (reviewType) {
            case "CYCLE1" -> {
                if (currentReview.getCycle1FilePath() != null
                        && !currentReview.getCycle1FilePath().equals(relativePath)) {
                    backupSafe(oppId, currentReview.getCycle1FilePath());
                }
                currentReview.setCycle1FilePath(relativePath);
                currentReview.setCycle1GeneratedAt(now);
                currentReview.setCycle1Status(ReviewStatus.COMPLETED);
            }
            case "CYCLE2" -> {
                if (currentReview.getCycle2FilePath() != null
                        && !currentReview.getCycle2FilePath().equals(relativePath)) {
                    backupSafe(oppId, currentReview.getCycle2FilePath());
                }
                currentReview.setCycle2FilePath(relativePath);
                currentReview.setCycle2GeneratedAt(now);
                currentReview.setCycle2Status(ReviewStatus.COMPLETED);
            }
            default -> {
                if (currentReview.getDataSheetFilePath() != null
                        && !currentReview.getDataSheetFilePath().equals(relativePath)) {
                    backupSafe(oppId, currentReview.getDataSheetFilePath());
                }
                currentReview.setDataSheetFilePath(relativePath);
                currentReview.setDataSheetGeneratedAt(now);
                currentReview.setDataSheetStatus(ReviewStatus.COMPLETED);
            }
        }
        documentReviewRepository.save(currentReview);

        return toDto(savedVersion.getId(), oppId, module, reviewType, savedVersion.getVersionNumber(),
                savedVersion.getRecordStatus(), docRecordId, docVersion, relativePath, now, true);
    }

    private ReviewVersionHistoryDto persistPmpReviewDocument(
            Opportunity opportunity,
            String reviewType,
            String relativePath,
            String fileName,
            LocalDateTime now) {
        Long oppId = opportunity.getId();
        Pmp activePmp = pmpRepository.findByOpportunityId(oppId).orElse(null);
        Long docRecordId = activePmp != null ? activePmp.getId() : null;
        Integer docVersion = activePmp != null ? activePmp.getVersionNumber() : null;

        PmpReview activeReview = pmpReviewRepository.findByOpportunityId(oppId).orElseGet(() -> {
            int nextReviewVer = pmpReviewRepository.findHistoryByOpportunityId(oppId).stream()
                    .mapToInt(r -> r.getVersionNumber() != null ? r.getVersionNumber() : 1)
                    .max().orElse(0) + 1;
            PmpReview pr = new PmpReview();
            pr.setOpportunityId(oppId);
            pr.setPmpGeneratedAt(now);
            pr.setReviewDocumentsDueAt(now);
            pr.setStatus("COMPLETED");
            pr.setRecordStatus("ACTIVE");
            pr.setVersionNumber(nextReviewVer);
            pr.setDocumentRecordId(docRecordId);
            pr.setDocumentVersion(docVersion);
            return pmpReviewRepository.save(pr);
        });

        List<PmpReviewDocument> existingDocs = pmpReviewDocumentRepository.findByReviewId(activeReview.getId());
        int maxDocVer = 0;
        for (PmpReviewDocument d : existingDocs) {
            if (reviewType.equalsIgnoreCase(d.getDocumentType())) {
                if (d.getVersionNumber() != null && d.getVersionNumber() > maxDocVer) {
                    maxDocVer = d.getVersionNumber();
                }
                if (!"INACTIVE".equalsIgnoreCase(d.getRecordStatus())) {
                    if (d.getFilePath() != null) {
                        backupSafe(oppId, d.getFilePath());
                    }
                    d.setRecordStatus("INACTIVE");
                    pmpReviewDocumentRepository.save(d);
                }
            }
        }

        PmpReviewDocument created = new PmpReviewDocument();
        created.setReview(activeReview);
        created.setDocumentType(reviewType);
        created.setStatus("GENERATED");
        created.setFilePath(relativePath);
        created.setGeneratedAt(now);
        created.setAttempts(1);
        created.setRecordStatus("ACTIVE");
        created.setVersionNumber(maxDocVer + 1);
        created.setDocumentRecordId(docRecordId);
        created.setDocumentVersion(docVersion);
        created.setOriginalFileName(fileName);
        PmpReviewDocument saved = pmpReviewDocumentRepository.save(created);

        return toDto(saved.getId(), oppId, "PMP", reviewType, saved.getVersionNumber(),
                saved.getRecordStatus(), docRecordId, docVersion, relativePath, now, true);
    }

    private ReviewVersionHistoryDto persistDarReview(
            Opportunity opportunity,
            String relativePath,
            String fileHash,
            String originalFileName,
            LocalDateTime now) {
        Long oppId = opportunity.getId();
        Dar activeDar = darRepository.findByOpportunityId(oppId).orElse(null);
        Long docRecordId = activeDar != null ? activeDar.getId() : null;
        Integer docVersion = activeDar != null ? activeDar.getVersionNumber() : null;

        List<DarReview> activeList = darReviewRepository.findAllActiveByOpportunityId(oppId);
        DarReview prev = activeList.isEmpty() ? null : activeList.get(0);
        int nextVer = darReviewRepository.findHistoryByOpportunityId(oppId).stream()
                .mapToInt(r -> r.getVersionNumber() != null ? r.getVersionNumber() : 1)
                .max().orElse(0) + 1;

        for (DarReview old : activeList) {
            if (old.getFilePath() != null) {
                backupSafe(oppId, old.getFilePath());
            }
            old.setRecordStatus("INACTIVE");
            darReviewRepository.save(old);
        }

        DarReview created = new DarReview();
        created.setOpportunityId(oppId);
        created.setReviewData(prev != null && prev.getReviewData() != null
                ? prev.getReviewData()
                : "{\"uploadedReview\":\"" + originalFileName.replace("\"", "") + "\"}");
        created.setFilePath(relativePath);
        created.setFileHash(fileHash);
        created.setFileLastModified(now);
        created.setCreatedAt(now);
        created.setUpdatedAt(now);
        created.setRecordStatus("ACTIVE");
        created.setVersionNumber(nextVer);
        created.setDocumentRecordId(docRecordId);
        created.setDocumentVersion(docVersion);
        DarReview saved = darReviewRepository.save(created);

        return toDto(saved.getId(), oppId, "DAR", "DAR_REVIEW", saved.getVersionNumber(),
                saved.getRecordStatus(), docRecordId, docVersion, relativePath, now, true);
    }

    private void backupSafe(Long oppId, String storedRelPath) {
        try {
            Path resolved = documentStorageService.resolveStoredFilePath(oppId, storedRelPath);
            if (Files.exists(resolved) && Files.isRegularFile(resolved)) {
                documentStorageService.backupExistingFile(oppId, resolved);
            }
        } catch (Exception ex) {
            log.warn("Could not backup previous review file '{}': {}", storedRelPath, ex.getMessage());
        }
    }

    private ReviewVersionHistoryDto toDto(
            Long recordId,
            Long oppId,
            String module,
            String reviewType,
            Integer versionNumber,
            String recordStatus,
            Long docRecordId,
            Integer docVersion,
            String relPath,
            LocalDateTime lastMod,
            boolean active) {
        String fileName = (relPath != null && !relPath.isBlank())
                ? Path.of(relPath.replace('\\', '/')).getFileName().toString()
                : null;
        return new ReviewVersionHistoryDto(
                recordId,
                oppId,
                module,
                reviewType,
                versionNumber != null ? versionNumber : 1,
                (recordStatus == null || recordStatus.isBlank()) ? "ACTIVE" : recordStatus,
                docRecordId,
                docVersion,
                fileName,
                relPath,
                lastMod,
                active);
    }

    private String normalizeModule(String moduleInput) {
        if (moduleInput == null || moduleInput.isBlank()) {
            throw new BadRequestException("Review module is required.");
        }
        String norm = moduleInput.trim().toUpperCase(Locale.ROOT);
        return switch (norm) {
            case "SRS", "SDD", "PMP", "DAR" -> norm;
            default -> throw new BadRequestException("Unsupported review module: " + moduleInput);
        };
    }

    private String normalizeReviewType(String module, String reviewTypeInput) {
        String norm = (reviewTypeInput == null ? "" : reviewTypeInput.trim().toUpperCase(Locale.ROOT));
        return switch (module) {
            case "SRS", "SDD" -> switch (norm) {
                case "CYCLE1", "CYCLE_1" -> "CYCLE1";
                case "CYCLE2", "CYCLE_2" -> "CYCLE2";
                case "DATASHEET", "DATA_SHEET", "REVIEW_DATA_SHEET" -> "DATASHEET";
                default -> throw new BadRequestException("Unsupported " + module + " reviewType: " + reviewTypeInput);
            };
            case "PMP" -> switch (norm) {
                case "REVIEW_NOTE", "REVIEWNOTE" -> "REVIEW_NOTE";
                case "DEFECT_TRACKING", "DEFECTTRACKING" -> "DEFECT_TRACKING";
                case "FOLLOW_UP", "FOLLOWUP" -> "FOLLOW_UP";
                default -> throw new BadRequestException("Unsupported PMP reviewType: " + reviewTypeInput);
            };
            case "DAR" -> "DAR_REVIEW";
            default -> throw new BadRequestException("Unsupported review module: " + module);
        };
    }

    private String resolveReviewFolder(String module) {
        return switch (module) {
            case "SRS" -> "Baseline/SRS/Review";
            case "SDD" -> "Baseline/SDD/Review";
            case "PMP" -> "Baseline/PMP/Review";
            case "DAR" -> "Quality/DAR/Review";
            default -> throw new BadRequestException("Unsupported review module: " + module);
        };
    }

    private String sanitizeFileName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BadRequestException("Filename is required.");
        }
        String cleaned = StringUtils.cleanPath(raw.replace('\\', '/'));
        int idx = cleaned.lastIndexOf('/');
        String base = idx >= 0 ? cleaned.substring(idx + 1) : cleaned;
        if (base.isBlank() || base.contains("..")) {
            throw new BadRequestException("Unsafe filename: " + raw);
        }
        return base;
    }

    private String extractExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return (dot > 0 && dot < fileName.length() - 1)
                ? fileName.substring(dot + 1).toLowerCase(Locale.ROOT)
                : "";
    }

    private void validateDocx(byte[] bytes, String fileName) {
        try (XWPFDocument ignored = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            // valid DOCX
        } catch (Exception ex) {
            throw new BadRequestException("Invalid or corrupted DOCX file '" + fileName + "': " + ex.getMessage());
        }
    }

    private String resolveUniqueFileName(Path folder, String originalFileName) {
        if (!Files.exists(folder.resolve(originalFileName))) {
            return originalFileName;
        }
        int dot = originalFileName.lastIndexOf('.');
        String base = dot > 0 ? originalFileName.substring(0, dot) : originalFileName;
        String ext = dot > 0 ? originalFileName.substring(dot) : "";
        return base + "_" + UUID.randomUUID().toString().substring(0, 6) + ext;
    }

    private void writeBytesSafely(Path folder, Path dest, byte[] bytes) throws IOException {
        Path tmp = Files.createTempFile(folder, "rev-", ".tmp");
        try {
            Files.write(tmp, bytes);
            try {
                Files.move(tmp, dest, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private String computeSha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute SHA-256", ex);
        }
    }

    private MediaType resolveMediaType(String ext) {
        return switch (ext) {
            case "docx" -> MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
            case "pdf" -> MediaType.APPLICATION_PDF;
            case "xlsx" -> MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case "xls" -> MediaType.parseMediaType("application/vnd.ms-excel");
            case "csv" -> MediaType.parseMediaType("text/csv");
            default -> MediaType.TEXT_PLAIN;
        };
    }
}
