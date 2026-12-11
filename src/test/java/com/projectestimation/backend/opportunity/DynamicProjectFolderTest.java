package com.projectestimation.backend.opportunity;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import com.projectestimation.backend.common.enums.ProposalType;
import com.projectestimation.backend.common.exception.BadRequestException;
import com.projectestimation.backend.common.storage.FolderSelectionService;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.estimation.model.EstimationAnalysis;
import com.projectestimation.backend.estimation.repository.EstimationAnalysisRepository;
import com.projectestimation.backend.opportunity.dto.FileStorageDto;
import com.projectestimation.backend.opportunity.dto.OpportunityCreateRequest;
import com.projectestimation.backend.opportunity.dto.OpportunityResponse;
import com.projectestimation.backend.opportunity.model.ImplementationType;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.model.Priority;
import com.projectestimation.backend.opportunity.repository.OpportunityFileRepository;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.opportunity.repository.ProjectTeamRepository;
import com.projectestimation.backend.opportunity.service.OpportunityService;
import com.projectestimation.backend.opportunity.service.SequenceService;
import com.projectestimation.backend.parameters.repository.ParametersRepository;
import com.projectestimation.backend.proposal.ai.AiProposalResult;
import com.projectestimation.backend.proposal.ai.GeminiProposalOrchestrator;
import com.projectestimation.backend.proposal.dto.ProposalResponse;
import com.projectestimation.backend.proposal.model.Proposal;
import com.projectestimation.backend.proposal.repository.ProposalRepository;
import com.projectestimation.backend.proposal.service.PandocDocxConverter;
import com.projectestimation.backend.proposal.service.ProposalService;
import com.projectestimation.backend.util.FileStorage;
import com.projectestimation.backend.util.FileUploadUtil;

@ExtendWith(MockitoExtension.class)
class DynamicProjectFolderTest {

    @TempDir
    Path tempDir;

    @Mock
    private OpportunityRepository opportunityRepository;
    @Mock
    private OpportunityFileRepository opportunityFileRepository;
    @Mock
    private SequenceService sequenceService;
    @Mock
    private ProjectTeamRepository projectTeamRepository;
    @Mock
    private FolderSelectionService folderSelectionService;

    @Mock
    private ProposalRepository proposalRepository;
    @Mock
    private EstimationAnalysisRepository estimationAnalysisRepository;
    @Mock
    private ParametersRepository parametersRepository;
    @Mock
    private GeminiProposalOrchestrator geminiProposalOrchestrator;
    @Mock
    private PandocDocxConverter pandocDocxConverter;

    private Path legacyRoot;
    private Path selectedParentDir;
    private Path stagingDir;
    private OpportunityDocumentStorageService storageService;
    private OpportunityService opportunityService;
    private ProposalService proposalService;

    @BeforeEach
    void setUp() throws IOException {
        legacyRoot = Files.createDirectories(tempDir.resolve("legacy-proposal-storage"));
        selectedParentDir = Files.createDirectories(tempDir.resolve("Projects"));
        stagingDir = Files.createDirectories(tempDir.resolve("staging-uploads"));

        storageService = new OpportunityDocumentStorageService(opportunityRepository, legacyRoot.toString());

        MockEnvironment env = new MockEnvironment()
                .withProperty("proposal.storage.path", legacyRoot.toString())
                .withProperty("file.upload-dir", stagingDir.toString());

        opportunityService = new OpportunityService(
                opportunityRepository,
                new FileUploadUtil(),
                env,
                opportunityFileRepository,
                sequenceService,
                projectTeamRepository,
                folderSelectionService
        );

        proposalService = new ProposalService(
                proposalRepository,
                estimationAnalysisRepository,
                opportunityRepository,
                parametersRepository,
                geminiProposalOrchestrator,
                pandocDocxConverter,
                storageService
        );
        ReflectionTestUtils.setField(proposalService, "proposalStoragePath", legacyRoot.toString());
    }

    @Test
    void testCreateOpportunityWithDialogCreatesProjectFolderAndSubfolders() throws IOException {
        when(folderSelectionService.selectParentDirectory("Employee Management System"))
                .thenReturn(Optional.of(selectedParentDir));
        when(sequenceService.getNextValue()).thenReturn(101L);
        when(opportunityRepository.save(any(Opportunity.class))).thenAnswer(inv -> inv.getArgument(0));

        OpportunityCreateRequest request = new OpportunityCreateRequest(
                ImplementationType.NEW_DEVELOPMENT,
                List.of("Web"),
                List.of("Java"),
                List.of("Enterprise"),
                "Employee Management System",
                "Acme Corp",
                "Build an employee management portal.",
                Priority.HIGH,
                LocalDate.of(2027, 3, 1),
                List.of("Auth", "Payroll"),
                null,
                null
        );

        OpportunityResponse response = opportunityService.createOpportunity(request);

        Path expectedRoot = selectedParentDir.resolve("Employee Management System");
        assertEquals(expectedRoot.toString(), response.projectFolderPath());
        assertTrue(Files.isDirectory(expectedRoot));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Backup")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Quality/RTM")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Quality/MOM")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Quality/PSR")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Quality/Test/Test Case")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Quality/Review")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Quality/CAR")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Quality/DAR")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Quality/QPM")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Baseline/SRS")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Baseline/SDD")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Baseline/PMP")));
        assertTrue(Files.isDirectory(expectedRoot.resolve("Code")));
        assertFalse(Files.exists(legacyRoot.resolve("Employee Management System")));
    }

    @Test
    void testDialogCancellationDoesNotCreateFolderOrSaveOpportunity() {
        when(folderSelectionService.selectParentDirectory("Cancelled Project"))
                .thenReturn(Optional.empty());

        OpportunityCreateRequest request = new OpportunityCreateRequest(
                ImplementationType.NEW_DEVELOPMENT,
                List.of("Web"),
                List.of("Java"),
                List.of("Enterprise"),
                "Cancelled Project",
                "Acme Corp",
                "Summary",
                Priority.MEDIUM,
                null,
                List.of("Core"),
                null,
                null
        );

        assertThrows(BadRequestException.class, () -> opportunityService.createOpportunity(request));
        assertFalse(Files.exists(selectedParentDir.resolve("Cancelled Project")));
        verify(opportunityRepository, never()).save(any());
        verify(sequenceService, never()).getNextValue();
    }

    @Test
    void testDuplicateFolderRejectedAndDbFailureCleansUpCreatedFolder() throws IOException {
        Path existingDir = Files.createDirectories(selectedParentDir.resolve("Existing Project"));
        Path markerFile = existingDir.resolve("keep.txt");
        Files.writeString(markerFile, "important");

        when(folderSelectionService.selectParentDirectory("Existing Project"))
                .thenReturn(Optional.of(selectedParentDir));

        OpportunityCreateRequest duplicateReq = new OpportunityCreateRequest(
                ImplementationType.NEW_DEVELOPMENT, List.of("Web"), List.of("Java"), List.of("Enterprise"),
                "Existing Project", "Acme Corp", "Summary", Priority.LOW, null, List.of("Core"), null, null
        );
        assertThrows(BadRequestException.class, () -> opportunityService.createOpportunity(duplicateReq));
        assertTrue(Files.exists(markerFile));

        // DB failure cleanup
        when(folderSelectionService.selectParentDirectory("Rollback Project"))
                .thenReturn(Optional.of(selectedParentDir));
        when(sequenceService.getNextValue()).thenReturn(102L);
        when(opportunityRepository.save(any())).thenThrow(new RuntimeException("DB connection lost"));

        OpportunityCreateRequest rollbackReq = new OpportunityCreateRequest(
                ImplementationType.NEW_DEVELOPMENT, List.of("Web"), List.of("Java"), List.of("Enterprise"),
                "Rollback Project", "Acme Corp", "Summary", Priority.LOW, null, List.of("Core"), null, null
        );
        assertThrows(RuntimeException.class, () -> opportunityService.createOpportunity(rollbackReq));
        assertFalse(Files.exists(selectedParentDir.resolve("Rollback Project")));
    }

    @Test
    void testRequirementFileMovedFromStagingIntoSelectedProjectFolder() throws IOException {
        Path stagedFile = stagingDir.resolve("Opportunity_req_123.docx");
        Files.writeString(stagedFile, "dummy requirement content");

        FileStorage stagedEntity = FileStorage.builder()
                .id("file-1")
                .fileName("Opportunity_req_123.docx")
                .originalFileName("req.docx")
                .storedLocation(stagingDir.toString())
                .fileSize(25L)
                .isActive(true)
                .build();

        when(folderSelectionService.selectParentDirectory("Uploaded Req Project"))
                .thenReturn(Optional.of(selectedParentDir));
        when(sequenceService.getNextValue()).thenReturn(103L);
        when(opportunityFileRepository.findById("file-1")).thenReturn(Optional.of(stagedEntity));
        when(opportunityRepository.save(any(Opportunity.class))).thenAnswer(inv -> inv.getArgument(0));

        FileStorageDto dto = FileStorageDto.builder()
                .fileId("file-1")
                .fileName("Opportunity_req_123.docx")
                .originalFileName("req.docx")
                .storedLocation(stagingDir.toString())
                .fileSizeInBytes(25L)
                .isActive(true)
                .build();

        OpportunityCreateRequest req = new OpportunityCreateRequest(
                ImplementationType.NEW_DEVELOPMENT, List.of("Web"), List.of("Java"), List.of("Enterprise"),
                "Uploaded Req Project", "Acme Corp", null, Priority.HIGH, null, List.of("Core"), dto, null
        );

        OpportunityResponse res = opportunityService.createOpportunity(req);
        Path expectedDest = selectedParentDir
                .resolve("Uploaded Req Project")
                .resolve("uploaded_files")
                .resolve("Opportunity_req_123.docx");

        assertTrue(Files.exists(expectedDest));
        assertFalse(Files.exists(stagedFile));
        assertEquals(selectedParentDir.resolve("Uploaded Req Project").resolve("uploaded_files").toString(),
                stagedEntity.getStoredLocation());
        assertEquals(selectedParentDir.resolve("Uploaded Req Project").toString(), res.projectFolderPath());
    }

    @Test
    void testStorageServiceAndProposalServiceRespectProjectFolderPathAndLegacyFallback() throws IOException {
        Path newProjectDir = Files.createDirectories(selectedParentDir.resolve("Dynamic App"));
        Opportunity newOpp = Opportunity.builder()
                .id(201L)
                .opportunityName("Dynamic App")
                .clientName("Client A")
                .implementationType(ImplementationType.NEW_DEVELOPMENT)
                .priority(Priority.HIGH)
                .projectFolderPath(newProjectDir.toString())
                .build();

        Opportunity legacyOpp = Opportunity.builder()
                .id(202L)
                .opportunityName("Legacy App")
                .clientName("Client B")
                .implementationType(ImplementationType.NEW_DEVELOPMENT)
                .priority(Priority.MEDIUM)
                .projectFolderPath(null)
                .build();

        when(opportunityRepository.findById(201L)).thenReturn(Optional.of(newOpp));
        when(opportunityRepository.findById(202L)).thenReturn(Optional.of(legacyOpp));

        assertEquals(newProjectDir.toAbsolutePath().normalize(), storageService.getOpportunityFolder(201L));
        assertEquals(legacyRoot.resolve("Legacy App").toAbsolutePath().normalize(), storageService.getOpportunityFolder(202L));

        // Verify ProposalService writes into <projectFolderPath>/proposal-v1 for new opportunity
        EstimationAnalysis analysis = new EstimationAnalysis();
        when(estimationAnalysisRepository.findByOpportunityId(201L)).thenReturn(Optional.of(analysis));
        when(proposalRepository.findFirstByOpportunity_IdOrderByVersionDesc(201L)).thenReturn(Optional.empty());
        when(geminiProposalOrchestrator.generateProposal(any(), any(), any(), anyString()))
                .thenReturn(new AiProposalResult("# Proposal Markdown", "<div>arch</div>", List.of("<div>flow</div>")));
        when(proposalRepository.save(any(Proposal.class))).thenAnswer(inv -> {
            Proposal p = inv.getArgument(0);
            ReflectionTestUtils.setField(p, "id", 500L);
            return p;
        });

        ProposalResponse proposalResponse = proposalService.generateForOpportunity(201L, ProposalType.EXPERT, null);
        assertNotNull(proposalResponse);
        Path expectedProposalMd = newProjectDir.resolve("proposal-v1").resolve("proposal.md");
        assertTrue(Files.exists(expectedProposalMd));
        assertEquals("# Proposal Markdown", Files.readString(expectedProposalMd));
        assertFalse(Files.exists(legacyRoot.resolve("opportunity-201")));
    }
}
