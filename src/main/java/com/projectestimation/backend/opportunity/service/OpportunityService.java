package com.projectestimation.backend.opportunity.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.core.env.Environment;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.multipart.MultipartFile;

import com.projectestimation.backend.common.exception.BadRequestException;
import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.common.storage.FolderSelectionService;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.constants.ProjectConstants;
import com.projectestimation.backend.opportunity.dto.FileStorageDto;
import com.projectestimation.backend.opportunity.dto.OpportunityCreateRequest;
import com.projectestimation.backend.opportunity.dto.OpportunityListResponse;
import com.projectestimation.backend.opportunity.dto.OpportunityResponse;
import com.projectestimation.backend.opportunity.dto.OpportunityUpdateRequest;
import com.projectestimation.backend.opportunity.dto.ProjectTeamRequest;
import com.projectestimation.backend.opportunity.dto.ProjectTeamResponse;
import com.projectestimation.backend.opportunity.mapper.FileStorageMapper;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.model.OpportunityFile;
import com.projectestimation.backend.opportunity.model.OpportunityStatus;
import com.projectestimation.backend.opportunity.model.ProjectTeam;
import com.projectestimation.backend.opportunity.repository.OpportunityFileRepository;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.opportunity.repository.ProjectTeamRepository;
import com.projectestimation.backend.util.FileStorage;
import com.projectestimation.backend.util.FileUploadUtil;

import jakarta.validation.Valid;

@Validated
@Service
public class OpportunityService {

	private static final Logger log = LogManager.getLogger(OpportunityService.class);

	private final OpportunityRepository opportunityRepository;
	private final FileUploadUtil fileUploadUtil;
	private final Environment environment;
	private final OpportunityFileRepository opportunityFileRepository;
	private final SequenceService sequenceService;

	// Added for Project Team
	private final ProjectTeamRepository projectTeamRepository;
	private final FolderSelectionService folderSelectionService;

	private static final Set<String> RESERVED_WINDOWS_NAMES = Set.of(
			"CON", "PRN", "AUX", "NUL",
			"COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
			"LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
	);

	public OpportunityService(
			OpportunityRepository opportunityRepository,
			FileUploadUtil fileUploadUtil,
			Environment environment,
			OpportunityFileRepository opportunityFileRepository,
			SequenceService sequenceService,
			ProjectTeamRepository projectTeamRepository,
			FolderSelectionService folderSelectionService) {

		this.opportunityRepository = opportunityRepository;
		this.fileUploadUtil = fileUploadUtil;
		this.environment = environment;
		this.opportunityFileRepository = opportunityFileRepository;
		this.sequenceService = sequenceService;

		// Added for Project Team
		this.projectTeamRepository = projectTeamRepository;
		this.folderSelectionService = folderSelectionService;
	}

	public OpportunityResponse createOpportunity(OpportunityCreateRequest request) {
		Opportunity opportunity = new Opportunity();
		applyCreateRequest(opportunity, request);

		boolean hasSummary = opportunity.getRequirementSummary() != null && !opportunity.getRequirementSummary().isBlank();
		if (!hasSummary && request.attachmendDta() == null) {
			throw new BadRequestException("Either requirement summary or requirement document must be present");
		}

		// Open Windows folder-selection dialog (or validate supplied parentFolderPath) BEFORE any DB transaction
		Path parentDir;
		if (request.parentFolderPath() != null && !request.parentFolderPath().isBlank()) {
			parentDir = folderSelectionService.validateParentDirectory(Path.of(request.parentFolderPath()));
		} else {
			parentDir = folderSelectionService.selectParentDirectory(opportunity.getOpportunityName())
					.orElseThrow(() -> new BadRequestException(
							"Folder selection was cancelled. Opportunity was not created."));
		}

		Path projectFolder = resolveNewProjectFolder(parentDir, opportunity.getOpportunityName());
		boolean folderCreated = false;

		try {
			createProjectFolderStructureAt(projectFolder);
			folderCreated = true;

			long opportunityId = sequenceService.getNextValue();
			log.info("opportunityId :: {}", opportunityId);
			if (opportunityId == 0) {
				throw new RuntimeException("Error occured ");
			}
			opportunity.setId(opportunityId);
			opportunity.setProjectFolderPath(projectFolder.toString());

			if (!hasSummary && request.attachmendDta() != null) {
				FileStorageDto storage = request.attachmendDta();
				Path srcPath = Paths.get(storage.getStoredLocation(), storage.getFileName()).normalize();
				if (!Files.exists(srcPath) || !Files.isRegularFile(srcPath)) {
					throw new BadRequestException("Uploaded requirement document could not be found in staging storage.");
				}
				Path destDir = projectFolder.resolve("uploaded_files").normalize();
				Files.createDirectories(destDir);
				String safeFileName = Path.of(storage.getFileName()).getFileName().toString();
				Path destination = destDir.resolve(safeFileName).normalize();
				if (!destination.startsWith(destDir)) {
					throw new BadRequestException("Invalid requirement file name.");
				}
				Files.move(srcPath, destination, StandardCopyOption.REPLACE_EXISTING);

				if (storage.getFileId() != null) {
					opportunityFileRepository.findById(storage.getFileId()).ifPresent(fs -> {
						fs.setStoredLocation(destDir.toString());
						opportunityFileRepository.save(fs);
					});
				}

				OpportunityFile oOpportunityFile = FileStorageMapper.toOppotunityFileEntity(storage);
				oOpportunityFile.setStoredLocation(destination.toString());
				oOpportunityFile.setOpportunity(opportunity);
				oOpportunityFile.setCreatedBy(null);
				oOpportunityFile.setCreatedOn(LocalDateTime.now());
				oOpportunityFile.setUpdatedOn(LocalDateTime.now());
				opportunity.setOpportunityFile(oOpportunityFile);
			}

			Opportunity saved = opportunityRepository.save(opportunity);
			return toResponse(saved);
		} catch (BadRequestException e) {
			if (folderCreated) {
				cleanupCreatedFolderQuietly(projectFolder);
			}
			throw e;
		} catch (Exception e) {
			if (folderCreated) {
				cleanupCreatedFolderQuietly(projectFolder);
			}
			log.error("Error occured while creating opportunity :: ", e);
			throw new RuntimeException("Unable to create opportunity ", e);
		}
	}

	public List<OpportunityListResponse> getAllOpportunities() {
		return opportunityRepository.findAll().stream()
				.sorted(Comparator.comparing(Opportunity::getCreatedAt).reversed()).map(this::toListResponse).toList();
	}

	public OpportunityResponse getOpportunityById(Long id) {
		Opportunity opportunity = findOpportunityOrThrow(id);
		return toResponse(opportunity);
	}

	public OpportunityResponse updateOpportunity(Long id, OpportunityUpdateRequest request) {
		Opportunity opportunity = findOpportunityOrThrow(id);
		applyUpdateRequest(opportunity, request);
		Opportunity saved = opportunityRepository.save(opportunity);
		if (saved != null) {
			FileStorageDto storageDto = request.opportunityFileStorage();
			if (storageDto != null) {
				Path filePath = Paths.get(storageDto.getStoredLocation(), storageDto.getFileName()).normalize();
				Path destDir = resolveOpportunitySubfolder(saved, "uploaded_files");
				try {
					Files.createDirectories(destDir);
					Path targetFile = destDir.resolve(filePath.getFileName()).normalize();
					if (!targetFile.startsWith(destDir)) {
						throw new BadRequestException("Invalid uploaded file path.");
					}
					Files.move(filePath, targetFile, StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException e) {
					log.error("Failed to move requirement file for opportunity {}", saved.getId(), e);
					throw new RuntimeException("Unable to move requirement file", e);
				}
			}
		}
		return toResponse(saved);
	}

	// ============================================================
	// PROJECT TEAM - ADDED ONLY FOR ASSIGN PROJECT TEAM
	// ============================================================


@Transactional
public ProjectTeamResponse saveProjectTeam(
        Long opportunityId,
        ProjectTeamRequest request) {

    Opportunity opportunity = findOpportunityOrThrow(opportunityId);

    ProjectTeam projectTeam = projectTeamRepository
            .findByOpportunityId(opportunityId)
            .orElseGet(() -> {
                ProjectTeam newTeam = new ProjectTeam();
                newTeam.setOpportunity(opportunity);
                return newTeam;
            });

    projectTeam.setProjectManager(request.projectManager());
    projectTeam.setTeamLead(request.teamLead());
    projectTeam.setDevelopers(request.developers());
    projectTeam.setTester(request.tester());
    projectTeam.setDatabaseDevelopers(request.databaseDevelopers());
    projectTeam.setAdmin(request.admin());
    projectTeam.setHr(request.hr());

    ProjectTeam saved = projectTeamRepository.save(projectTeam);

    // Copy developers into a normal Java list before the transaction ends.
    List<String> developers = saved.getDevelopers() == null
            ? List.of()
            : new ArrayList<>(saved.getDevelopers());

    return new ProjectTeamResponse(
            saved.getId(),
            opportunityId,
            saved.getProjectManager(),
            saved.getTeamLead(),
            developers,
            saved.getTester(),
            saved.getDatabaseDevelopers(),
            saved.getAdmin(),
            saved.getHr()
    );
}

	

@Transactional(readOnly = true)
public ProjectTeamResponse getProjectTeam(Long opportunityId) {

    findOpportunityOrThrow(opportunityId);

    ProjectTeam projectTeam = projectTeamRepository
            .findByOpportunityId(opportunityId)
            .orElseThrow(() ->
                    new ResourceNotFoundException(
                            "Project team not found for opportunity: "
                                    + opportunityId));

    // Initialize and copy the lazy-loaded collection inside the transaction.
    List<String> developers = projectTeam.getDevelopers() == null
            ? List.of()
            : new ArrayList<>(projectTeam.getDevelopers());

    return new ProjectTeamResponse(
            projectTeam.getId(),
            opportunityId,
            projectTeam.getProjectManager(),
            projectTeam.getTeamLead(),
            developers,
            projectTeam.getTester(),
            projectTeam.getDatabaseDevelopers(),
            projectTeam.getAdmin(),
            projectTeam.getHr()
    );
}


	private Opportunity findOpportunityOrThrow(Long id) {
		return opportunityRepository.findById(id)
			.orElseThrow(() -> new ResourceNotFoundException("Opportunity not found"));
	}

	private void applyCreateRequest(Opportunity opportunity, OpportunityCreateRequest request) {
		opportunity.setImplementationType(request.implementationType());
		opportunity.setPlatforms(copyList(request.platforms()));
		opportunity.setTechnologyCategories(copyList(request.technologyCategories()));
		opportunity.setEnterpriseContexts(copyList(request.enterpriseContexts()));
		opportunity.setOpportunityName(request.opportunityName().trim());
		opportunity.setClientName(request.clientName().trim());
		opportunity.setRequirementSummary(
				request.requirementSummary() != null ? request.requirementSummary().trim() : null);
		opportunity.setPriority(request.priority());
		opportunity.setExpectedDeliveryDate(request.expectedDeliveryDate());
		opportunity.setComponents(copyList(request.components()));
		opportunity.setStatus(OpportunityStatus.NEW);
	}

	private void applyUpdateRequest(Opportunity opportunity, OpportunityUpdateRequest request) {
		opportunity.setImplementationType(request.implementationType());
		opportunity.setPlatforms(copyList(request.platforms()));
		opportunity.setTechnologyCategories(copyList(request.technologyCategories()));
		opportunity.setEnterpriseContexts(copyList(request.enterpriseContexts()));
		opportunity.setOpportunityName(request.opportunityName().trim());
		opportunity.setClientName(request.clientName().trim());
		opportunity.setRequirementSummary(
				request.requirementSummary() != null ? request.requirementSummary().trim() : null);
		opportunity.setPriority(request.priority());
		opportunity.setExpectedDeliveryDate(request.expectedDeliveryDate());
		opportunity.setComponents(copyList(request.components()));
		if (request.status() != null) {
			opportunity.setStatus(request.status());
		}
	}

	private List<String> copyList(List<String> source) {
		return source == null ? new ArrayList<>() : new ArrayList<>(source);
	}

	private OpportunityResponse toResponse(Opportunity opportunity) {
		return new OpportunityResponse(opportunity.getId(), opportunity.getImplementationType(),
				List.copyOf(opportunity.getPlatforms()), List.copyOf(opportunity.getTechnologyCategories()),
				List.copyOf(opportunity.getEnterpriseContexts()), opportunity.getOpportunityName(),
				opportunity.getClientName(), opportunity.getRequirementSummary(), opportunity.getPriority(),
				opportunity.getExpectedDeliveryDate(), List.copyOf(opportunity.getComponents()),
				opportunity.getStatus(), opportunity.getCreatedAt(), opportunity.getUpdatedAt(),
				opportunity.getProjectFolderPath());
	}

	private OpportunityListResponse toListResponse(Opportunity opportunity) {
		return new OpportunityListResponse(opportunity.getId(), opportunity.getOpportunityName(),
				opportunity.getClientName(), opportunity.getImplementationType(), opportunity.getPriority(),
				opportunity.getStatus(), opportunity.getExpectedDeliveryDate(), opportunity.getCreatedAt(),
				opportunity.getUpdatedAt());
	}

	public FileStorage uploadRequirmentFile(@Valid MultipartFile requirmentFile) {
		long allowedSize;
		FileStorage returnResponse = null;
		String destinationPath = environment.getProperty("file.upload-dir");
		if (destinationPath == null || destinationPath.isBlank()) {
			destinationPath = Path.of(System.getProperty("java.io.tmpdir"), "project-estimation-uploads").toString();
		}
		Set<String> allowedExtensions = Set.of(ProjectConstants.EXTENTION_PDF, ProjectConstants.EXTENTION_DOC,
				ProjectConstants.EXTENTION_DOCX);
		try {
			String allowedSizeString = environment.getProperty("spring.servlet.multipart.max-file-size");
			if (allowedSizeString == null || allowedSizeString.isBlank()) {
				throw new IllegalArgumentException("File size configuration is missing");
			}
			allowedSizeString = allowedSizeString.trim().toUpperCase();

			// Convert MB or KB to Bytes cleanly
			if (allowedSizeString.endsWith(ProjectConstants.SIZE_IN_MB)) {

				long size = Long.parseLong(allowedSizeString.substring(0, allowedSizeString.length() - 2).trim());

				allowedSize = DataSize.ofMegabytes(size).toBytes();

			} else if (allowedSizeString.endsWith(ProjectConstants.SIZE_IN_KB)) {

				long size = Long.parseLong(allowedSizeString.substring(0, allowedSizeString.length() - 2).trim());

				allowedSize = DataSize.ofKilobytes(size).toBytes();

			} else {
				throw new IllegalArgumentException("Unsupported file size format: " + allowedSizeString);
			}

			if (requirmentFile != null) {
				FileStorageDto fileStorageDto = fileUploadUtil.uploadFile(destinationPath, requirmentFile,
						allowedExtensions, allowedSize);
				if (fileStorageDto != null) {
					String fileId = UUID.randomUUID().toString();
					FileStorage storage = FileStorageMapper.toEntity(fileStorageDto);
					storage.setId(fileId);
					returnResponse = opportunityFileRepository.save(storage);
				}

			}

		} catch (Exception e) {
			log.error("Exception Occured while uploading file ", e);
			throw e;
		}
		return returnResponse;
	}

	public FileStorageDto getFileById(String id) {

		FileStorage fileStorage = opportunityFileRepository.findById(id)
				.orElseThrow(() -> new RuntimeException("File not found with id: " + id));

		return FileStorageMapper.toDto(fileStorage);
	}

//	public String generateRequirmentSummery() {
//		
//	}

	public void deleteFileById(String id) {

		FileStorage fileStorage = opportunityFileRepository.findById(id)
				.orElseThrow(() -> new RuntimeException("File not found with id: " + id));

		try {
			Path filePath = Paths.get(fileStorage.getStoredLocation(), fileStorage.getFileName()).normalize();

			// Delete physical file
			Files.deleteIfExists(filePath);

			// Delete database record
			opportunityFileRepository.delete(fileStorage);

		} catch (IOException ex) {
			log.error("Error deleting file: {}", fileStorage.getFileName(), ex);

			throw new RuntimeException("Unable to delete file: " + fileStorage.getFileName(), ex);
		}
	}

	public ResponseEntity<Resource> viewFileById(String opportunityFileId) {
		FileStorage fileStorage = opportunityFileRepository.findById(opportunityFileId)
				.orElseThrow(() -> new RuntimeException("File not found with id: " + opportunityFileId));

		try {
			Path filePath = Paths.get(fileStorage.getStoredLocation(), fileStorage.getFileName()).normalize();
			Resource resource = new UrlResource(filePath.toUri());

			if (!resource.exists() || !resource.isReadable()) {
				return ResponseEntity.notFound().build();
			}

			String contentType = Files.probeContentType(filePath);

			if (contentType == null) {
				contentType = MediaType.APPLICATION_OCTET_STREAM_VALUE;
			}

			String disposition = fileStorage.getOriginalFileName().toLowerCase().endsWith(".pdf") ? "inline"
					: "attachment";

			return ResponseEntity.ok().contentType(MediaType.parseMediaType(contentType))
					.header(HttpHeaders.CONTENT_DISPOSITION,
							disposition + "; filename=\"" + resource.getFilename() + "\"")
					.body(resource);

		} catch (Exception ex) {
			log.error("Error deleting file: {}", fileStorage.getFileName(), ex);

			throw new RuntimeException("Unable to delete file: " + fileStorage.getFileName(), ex);
		}

	}
	
	private Path resolveNewProjectFolder(Path parentDir, String opportunityName) {
		String safeName = OpportunityDocumentStorageService.sanitizeFolderName(opportunityName);
		if (safeName.isBlank() || ".".equals(safeName) || "..".equals(safeName)
				|| RESERVED_WINDOWS_NAMES.contains(safeName.toUpperCase())) {
			throw new BadRequestException("Invalid project/opportunity name for folder creation.");
		}
		Path projectFolder = parentDir.resolve(safeName).toAbsolutePath().normalize();
		if (projectFolder.getParent() == null || !projectFolder.getParent().equals(parentDir)
				|| !projectFolder.startsWith(parentDir)) {
			throw new BadRequestException("Invalid opportunity folder path.");
		}
		if (Files.exists(projectFolder)) {
			throw new BadRequestException(
					"A folder named '" + safeName + "' already exists in the selected directory.");
		}
		return projectFolder;
	}

	private Path resolveOpportunitySubfolder(Opportunity opportunity, String subfolder) {
		if (opportunity.getProjectFolderPath() != null && !opportunity.getProjectFolderPath().isBlank()) {
			Path root = Path.of(opportunity.getProjectFolderPath()).toAbsolutePath().normalize();
			Path resolved = root.resolve(subfolder).normalize();
			if (!resolved.startsWith(root)) {
				throw new BadRequestException("Invalid subfolder path.");
			}
			return resolved;
		}
		String legacyRoot = environment.getProperty("proposal.storage.path");
		if (legacyRoot == null || legacyRoot.isBlank()) {
			throw new IllegalStateException("Legacy property 'proposal.storage.path' is not configured");
		}
		return Paths.get(legacyRoot, "opportunity-" + opportunity.getId(), subfolder).toAbsolutePath().normalize();
	}

	private void createProjectFolderStructureAt(Path opportunityFolder) throws IOException {
		List<String> folders = List.of(
				"Backup",

				"Quality/RTM",
				"Quality/MOM",
				"Quality/PSR",
				"Quality/Test/Test Case",
				"Quality/Review",
				"Quality/CAR",
				"Quality/DAR",
				"Quality/QPM",

				"Baseline/SRS",
				"Baseline/SDD",
				"Baseline/PMP",

				"Code"
		);

		Files.createDirectories(opportunityFolder);

		for (String folder : folders) {
			Files.createDirectories(opportunityFolder.resolve(folder));
		}

		log.info("Created document folder structure at: {}", opportunityFolder);
	}

	private void cleanupCreatedFolderQuietly(Path projectFolder) {
		try {
			if (projectFolder != null && Files.exists(projectFolder)) {
				try (var stream = Files.walk(projectFolder)) {
					stream.sorted(Comparator.reverseOrder()).forEach(path -> {
						try {
							Files.deleteIfExists(path);
						} catch (IOException ignored) {
						}
					});
				}
			}
		} catch (IOException ex) {
			log.warn("Failed to clean up project folder {} after failed opportunity creation", projectFolder, ex);
		}
	}
}