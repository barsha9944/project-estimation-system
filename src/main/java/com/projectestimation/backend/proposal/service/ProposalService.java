package com.projectestimation.backend.proposal.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Arrays;

import java.util.List;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.projectestimation.backend.auth.model.User;
import com.projectestimation.backend.common.enums.ProposalType;
import com.projectestimation.backend.common.exception.ProposalFailedException;
import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.common.storage.GeneratedDocumentCapture;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.estimation.ai.GeminiEstimationClient;
import com.projectestimation.backend.estimation.model.EstimationAnalysis;
import com.projectestimation.backend.estimation.repository.EstimationAnalysisRepository;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.model.OpportunityStatus;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.parameters.model.Parameters;
import com.projectestimation.backend.parameters.repository.ParametersRepository;
import com.projectestimation.backend.proposal.ai.AiProposalResult;
import com.projectestimation.backend.proposal.ai.GeminiProposalOrchestrator;
import com.projectestimation.backend.proposal.dto.OpportunityProposalDto;
import com.projectestimation.backend.proposal.dto.ProposalDetailWithCountDto;
import com.projectestimation.backend.proposal.dto.ProposalResponse;
import com.projectestimation.backend.proposal.model.Proposal;
import com.projectestimation.backend.proposal.repository.ProposalRepository;

@Service
public class ProposalService {
	private static final Logger log = LogManager.getLogger(ProposalService.class);
	private static final String DOCX_MEDIA_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

	@Value("${proposal.storage.path:}")
	private String proposalStoragePath;

	private final ProposalRepository proposalRepository;
	private final EstimationAnalysisRepository estimationAnalysisRepository;
	private final OpportunityRepository opportunityRepository;
	private final ParametersRepository parametersRepository;
	private final GeminiProposalOrchestrator geminiProposalOrchestrator;
	private final PandocDocxConverter pandocDocxConverter;
	private final OpportunityDocumentStorageService documentStorageService;

	public ProposalService(ProposalRepository proposalRepository,
			EstimationAnalysisRepository estimationAnalysisRepository, OpportunityRepository opportunityRepository,
			ParametersRepository parametersRepository, GeminiProposalOrchestrator geminiProposalOrchestrator,
			PandocDocxConverter pandocDocxConverter,
			OpportunityDocumentStorageService documentStorageService) {
		this.proposalRepository = proposalRepository;
		this.estimationAnalysisRepository = estimationAnalysisRepository;
		this.opportunityRepository = opportunityRepository;
		this.parametersRepository = parametersRepository;
		this.geminiProposalOrchestrator = geminiProposalOrchestrator;
		this.pandocDocxConverter = pandocDocxConverter;
		this.documentStorageService = documentStorageService;
	}

	/**
	 * Primary opportunity-driven AI proposal generation workflow. Gemini produces
	 * Markdown; DOCX is generated on download via Pandoc.
	 */
	@Transactional
	public ProposalResponse generateForOpportunity(Long opportunityId, ProposalType proposalType, User user) {
		Opportunity opportunity = loadOpportunity(opportunityId);
//		Parameters parameters = loadParameters(opportunityId);
		EstimationAnalysis analysis = loadEstimationAnalysis(opportunityId);

		int nextVersion = resolveNextVersion(opportunityId);

		String title = opportunity.getOpportunityName() + " - Proposal v" + nextVersion;
		String fileBaseName = "proposal-" + opportunity.getOpportunityName() + "-v" + nextVersion;

		boolean captureOutput = GeneratedDocumentCapture.active();
		Path proposalDir;
		Path outputDirectory;
		if (captureOutput) {
			try {
				proposalDir = documentStorageService.getDocumentFolder(opportunityId, "proposal-v" + nextVersion);
				outputDirectory = Files.createTempDirectory("proposal-generation-");
			} catch (IOException e) {
				throw new ProposalFailedException("Failed to create proposal generation workspace", e);
			}
		} else if (opportunity.getProjectFolderPath() != null && !opportunity.getProjectFolderPath().isBlank()) {
			try {
				proposalDir = documentStorageService.getDocumentFolder(opportunityId, "proposal-v" + nextVersion);
				outputDirectory = proposalDir;
			} catch (IOException e) {
				throw new ProposalFailedException("Failed to create proposal directory", e);
			}
		} else {
			if (proposalStoragePath == null || proposalStoragePath.isBlank()) {
				throw new ProposalFailedException("Legacy proposal.storage.path is not configured");
			}
			proposalDir = Paths.get(proposalStoragePath, "opportunity-" + opportunityId, "proposal-v" + nextVersion);
			outputDirectory = proposalDir;
			try {
				if (!Files.isDirectory(proposalDir)) {
					Files.createDirectories(proposalDir);
				}
			} catch (IOException e) {
				throw new ProposalFailedException("Failed to create proposal directory", e);
			}
		}

		AiProposalResult aiResult = geminiProposalOrchestrator.generateProposal(opportunity, analysis, proposalType,
				fileBaseName);

		Path markdownFile = outputDirectory.resolve("proposal.md");

		try {
			Files.writeString(markdownFile, aiResult.markdownContent());
		} catch (IOException e) {
			throw new ProposalFailedException("Failed to write proposal markdown file", e);
		}

		pandocDocxConverter.generateProposalImages(aiResult.architectureHtml(), aiResult.processFlowHtmls(),
				outputDirectory, fileBaseName);
		if (captureOutput) {
			String localFolder = "proposal-v" + nextVersion;
			try (var paths = Files.walk(outputDirectory)) {
				for (Path generatedFile : paths.filter(Files::isRegularFile).toList()) {
					String relativeName = outputDirectory.relativize(generatedFile).toString().replace('\\', '/');
					GeneratedDocumentCapture.capture(opportunityId, localFolder + "/" + relativeName,
							Files.readAllBytes(generatedFile));
				}
			} catch (IOException e) {
				throw new ProposalFailedException("Failed to read generated proposal files", e);
			} finally {
				deleteDirectoryQuietly(outputDirectory);
			}
		}

		Proposal proposal = new Proposal();
		proposal.setOpportunity(opportunity);
		proposal.setEstimationAnalysis(analysis);
		proposal.setTitle(title);
		proposal.setMarkdownContent(aiResult.markdownContent());
		proposal.setArchitectureHtml(aiResult.architectureHtml());

		proposal.setProcessFlowHtml(String.join("\n---FLOW---\n", aiResult.processFlowHtmls()));
		proposal.setSummaryText(aiResult.markdownContent());
		proposal.setGeneratedByAI(true);
		proposal.setVersion(nextVersion);
		proposal.setFileName(fileBaseName + ".docx");
		proposal.setFileType(DOCX_MEDIA_TYPE);
		proposal.setGeneratedBy(user);
		proposal.setProposalType(proposalType);

		proposal.setMarkdownFilePath(proposalDir.resolve("proposal.md").toString());

		proposal.setProposalDirectory(proposalDir.toString());

		proposal.setArchitectureImagePath(proposalDir.resolve(fileBaseName + "-architecture.png").toString());

		proposal.setProcessFlowDirectory(proposalDir.toString());
		proposal.setFileHash(captureOutput ? computeContentHash(aiResult.markdownContent()) : computeFileHash(markdownFile));
		proposal.setFileLastModified(LocalDateTime.now());
		Proposal saved = proposalRepository.save(proposal);

		opportunity.setStatus(OpportunityStatus.PROPOSAL_GENERATED);
		opportunityRepository.save(opportunity);

		return toResponse(saved);
	}

	public String computeFileHash(Path path) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] fileBytes = Files.readAllBytes(path);
			byte[] hashBytes = digest.digest(fileBytes);
			StringBuilder sb = new StringBuilder();
			for (byte b : hashBytes) {
				sb.append(String.format("%02x", b));
			}
			return sb.toString();
		} catch (Exception e) {
			return null;
		}
	}

	@Transactional
	public ProposalResponse syncFromMarkdownFile(Long opportunityId) {
		Proposal proposal = proposalRepository.findFirstByOpportunity_IdOrderByVersionDesc(opportunityId)
				.orElseThrow(() -> new ResourceNotFoundException("Proposal not found for this opportunity"));

		if (proposal.getMarkdownFilePath() == null) {
			return toResponse(proposal);
		}

		Path mdPath = Path.of(proposal.getMarkdownFilePath());
		if (!Files.exists(mdPath)) {
			return toResponse(proposal);
		}

		String currentHash = computeFileHash(mdPath);
		if (currentHash != null && !currentHash.equals(proposal.getFileHash())) {
			try {
				String updatedMarkdown = Files.readString(mdPath);
				proposal.setMarkdownContent(updatedMarkdown);
				proposal.setSummaryText(updatedMarkdown);
				proposal.setFileHash(currentHash);
				proposal.setFileLastModified(LocalDateTime.now());

				// Regenerate DOCX to keep physical Word document in sync with updated Markdown
				if (proposal.getFileName() != null && proposal.getProposalDirectory() != null) {
					String baseFileName = proposal.getFileName().replace(".docx", "");
					List<String> processFlows = proposal.getProcessFlowHtml() == null || proposal.getProcessFlowHtml().isBlank()
							? List.of()
							: Arrays.asList(proposal.getProcessFlowHtml().split("\n---FLOW---\n"));

					PandocDocxConverter.ConversionResult conversion = pandocDocxConverter.convertMarkdownToDocx(
							updatedMarkdown, baseFileName, proposal.getArchitectureHtml(), processFlows);
					proposal.setGeneratedDocPath(conversion.generatedDocPath());
				}

				proposal = proposalRepository.save(proposal);
			} catch (Exception ex) {
				log.warn("Failed to synchronize external proposal markdown changes for opp {}: {}", opportunityId, ex.getMessage());
			}
		}

		return toResponse(proposal);
	}

	public ProposalResponse getLatestProposalByOpportunityId(Long opportunityId) {
		if (!opportunityRepository.existsById(opportunityId)) {
			throw new ResourceNotFoundException("Opportunity not found");
		}

		Proposal proposal = proposalRepository.findFirstByOpportunity_IdOrderByVersionDesc(opportunityId)
				.orElseThrow(() -> new ResourceNotFoundException("Proposal not found for this opportunity"));

		return toResponse(proposal);
	}

	@Transactional(readOnly = true)
	public ResponseEntity<byte[]> downloadLatestByOpportunityId(Long opportunityId) {
		Proposal proposal = proposalRepository.findFirstByOpportunity_IdOrderByVersionDesc(opportunityId)
				.orElseThrow(() -> new ResourceNotFoundException("Proposal not found for this opportunity"));

		return buildDocxDownloadResponse(proposal);
	}

	/**
	 * Legacy estimate-driven proposal generation (backward compatibility).
	 */

	public ResponseEntity<byte[]> download(Long proposalId) {
		Proposal proposal = proposalRepository.findById(proposalId)
				.orElseThrow(() -> new ResourceNotFoundException("Proposal not found"));

		return buildDocxDownloadResponse(proposal);
	}

	private ResponseEntity<byte[]> buildDocxDownloadResponse(Proposal proposal) {

		if (proposal.getMarkdownContent() == null || proposal.getMarkdownContent().isBlank()) {
			throw new ProposalFailedException("Proposal Markdown content is not available for conversion");
		}

//        String baseFileName = proposal.getFileName() != null
//                ? proposal.getFileName().replace(".docx", "")
//                : "proposal-" + proposal.getId() + "-v" + proposal.getVersion();

//        String baseFileName =
//                proposal.getOpportunity()
//                        .getOpportunityName()
//                        .replaceAll("[^a-zA-Z0-9\\s-]", "")
//                        .trim()
//                        .replace(" ", "_")
//                + "_Proposal_v"
//                + proposal.getVersion();

		String baseFileName = proposal.getFileName().replace(".docx", "");

		String markdown = proposal.getMarkdownContent();

		if (proposal.getMarkdownFilePath() != null && !proposal.getMarkdownFilePath().isBlank()
				&& Files.isRegularFile(Path.of(proposal.getMarkdownFilePath()))) {

			try {
				markdown = Files.readString(Path.of(proposal.getMarkdownFilePath()));
			} catch (IOException e) {
				throw new ProposalFailedException("Failed to read proposal markdown file", e);
			}
		}

//<<<<<<< HEAD
//		PandocDocxConverter.ConversionResult conversion = pandocDocxConverter.convertMarkdownToDocx(markdown,
//				baseFileName, proposal.getArchitectureHtml(),
//				java.util.Arrays.asList(proposal.getProcessFlowHtml().split("\n---FLOW---\n")));
//=======
		log.info("DOCX MARKDOWN");
		log.info(markdown);

		List<String> processFlows = proposal.getProcessFlowHtml() == null || proposal.getProcessFlowHtml().isBlank()
				? List.of()
				: Arrays.asList(proposal.getProcessFlowHtml().split("\n---FLOW---\n"));

		PandocDocxConverter.ConversionResult conversion = pandocDocxConverter.convertMarkdownToDocx(markdown,
				baseFileName, proposal.getArchitectureHtml(), processFlows);
//>>>>>>> 684294120c02f361669b6c3421b02dda460cdbb2

		if (GeneratedDocumentCapture.active()) {
			GeneratedDocumentCapture.capture(proposal.getOpportunity().getId(),
					"proposal-v" + proposal.getVersion() + "/" + baseFileName + ".docx", conversion.docxBytes());
		}
		proposal.setGeneratedDocPath(conversion.generatedDocPath());
		proposalRepository.save(proposal);

		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.parseMediaType(DOCX_MEDIA_TYPE));
		headers.setContentDisposition(ContentDisposition.attachment().filename(baseFileName + ".docx").build());

		return ResponseEntity.ok().headers(headers).body(conversion.docxBytes());
	}

	private Opportunity loadOpportunity(Long opportunityId) {
		return opportunityRepository.findById(opportunityId)
				.orElseThrow(() -> new ResourceNotFoundException("Opportunity not found"));
	}

	
	private Parameters loadParameters(Long opportunityId) {
		return parametersRepository.findByOpportunityId(opportunityId)
				.orElseThrow(() -> new ResourceNotFoundException("Parameters not found for this opportunity"));
	}

	private EstimationAnalysis loadEstimationAnalysis(Long opportunityId) {

		return estimationAnalysisRepository.findByOpportunityId(opportunityId)
				.orElseThrow(() -> new ResourceNotFoundException("Estimation Analysis not found for this opportunity"));

	}

	private int resolveNextVersion(Long opportunityId) {
		return proposalRepository.findFirstByOpportunity_IdOrderByVersionDesc(opportunityId)
				.map(proposal -> proposal.getVersion() + 1).orElse(1);
	}

	private ProposalResponse toResponse(Proposal saved) {
		Long opportunityId = saved.getOpportunity() != null ? saved.getOpportunity().getId() : null;
		String downloadUrl = opportunityId != null ? "/api/v1/opportunities/" + opportunityId + "/proposal/download"
				: "/api/v1/proposals/" + saved.getId() + "/download";

		return new ProposalResponse(saved.getId(), opportunityId, saved.getVersion(), saved.getTitle(),
				loadMarkdownContent(saved), saved.getArchitectureHtml(), saved.isGeneratedByAI(), saved.getCreatedAt(),
				saved.getUpdatedAt(), downloadUrl);
	}

	private String loadMarkdownContent(Proposal proposal) {
		String markdown = proposal.getMarkdownContent();
		try {
			if (proposal.getMarkdownFilePath() != null && !proposal.getMarkdownFilePath().isBlank()
					&& Files.isRegularFile(Path.of(proposal.getMarkdownFilePath()))) {
				markdown = Files.readString(Path.of(proposal.getMarkdownFilePath()));
			}
		} catch (IOException ex) {
			throw new ProposalFailedException("Failed to read markdown file", ex);
		}
		if (markdown == null) return null;
		return markdown.replace("assets/images/", "http://localhost:8080/api/v1/opportunities/"
				+ proposal.getOpportunity().getId() + "/proposal/" + proposal.getId() + "/images/");
	}

	private String computeContentHash(String content) {
		try {
			byte[] hashBytes = MessageDigest.getInstance("SHA-256")
					.digest(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			StringBuilder result = new StringBuilder();
			for (byte value : hashBytes) result.append(String.format("%02x", value));
			return result.toString();
		} catch (Exception ex) {
			return null;
		}
	}

	private void deleteDirectoryQuietly(Path directory) {
		try (var paths = Files.walk(directory)) {
			paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
				try { Files.deleteIfExists(path); } catch (IOException ignored) { }
			});
		} catch (IOException ignored) { }
	}

	@Transactional(readOnly = true)
	public List<OpportunityProposalDto> getAllProposals() {

		List<Object[]> rows = proposalRepository.findProposalDetailsWithCount();

		List<ProposalDetailWithCountDto> proposals = rows.stream()
				.map(row -> new ProposalDetailWithCountDto(((Number) row[0]).longValue(), ((Number) row[1]).longValue(),
						(String) row[2], (String) row[3],
						row[4] != null ? ProposalType.valueOf(row[4].toString()) : null,
						((Timestamp) row[5]).toLocalDateTime(), ((Number) row[6]).longValue()))
				.toList();

		return proposals.stream().collect(Collectors.groupingBy(ProposalDetailWithCountDto::opportunityId)).entrySet()
				.stream()
				.map(entry -> new OpportunityProposalDto(entry.getKey(), entry.getValue().get(0).opportunityName(),
						entry.getValue().get(0).clientName(), entry.getValue().get(0).proposalCount(),
						entry.getValue()))
				.toList();
	}

	@Transactional(readOnly = true)
	public ProposalResponse getProposal(Long proposalId) {

		Proposal proposal = proposalRepository.findById(proposalId)
				.orElseThrow(() -> new ResourceNotFoundException("Proposal not found: " + proposalId));

		return toResponse(proposal);
	}

	@Transactional(readOnly = true)
	public ResponseEntity<byte[]> downloadByProposalId(Long proposalId) {

		Proposal proposal = proposalRepository.findById(proposalId)
				.orElseThrow(() -> new ResourceNotFoundException("Proposal not found"));

		return buildDocxDownloadResponse(proposal);
	}

	public ResponseEntity<Resource> getProposalImage(Long proposalId, String fileName) {

		Proposal proposal = proposalRepository.findById(proposalId)
				.orElseThrow(() -> new ResourceNotFoundException("Proposal not found"));

		Path workspace = null;
		try {
			workspace = Files.createTempDirectory("proposal-image-");
			String baseName = proposal.getFileName().replace(".docx", "");
			List<String> processFlows = proposal.getProcessFlowHtml() == null || proposal.getProcessFlowHtml().isBlank()
					? List.of() : Arrays.asList(proposal.getProcessFlowHtml().split("\\n---FLOW---\\n"));
			pandocDocxConverter.generateProposalImages(proposal.getArchitectureHtml(), processFlows, workspace, baseName);
			Path imagePath = workspace.resolve(fileName);
			if (!Files.isRegularFile(imagePath)) {
				throw new ResourceNotFoundException("Proposal image not found: " + fileName);
			}
			Resource resource = new org.springframework.core.io.ByteArrayResource(Files.readAllBytes(imagePath));
			return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(resource);
		} catch (IOException e) {
			throw new ProposalFailedException("Failed to generate proposal image", e);
		} finally {
			if (workspace != null) deleteDirectoryQuietly(workspace);
		}
	}

}
