package com.projectestimation.backend.teamorganization.service;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.projectestimation.backend.common.exception.BadRequestException;
import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;
import com.projectestimation.backend.common.sync.DocumentChangeEvent;
import com.projectestimation.backend.common.sync.DocumentSyncService;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.model.ProjectTeam;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.opportunity.repository.ProjectTeamRepository;
import com.projectestimation.backend.projectschedule.model.ProjectSchedule;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleRepository;
import com.projectestimation.backend.teamorganization.dto.ProjectTeamOrganizationResponse;
import com.projectestimation.backend.teamorganization.entity.ProjectTeamOrganization;
import com.projectestimation.backend.teamorganization.excel.ProjectTeamOrganizationExcelService;
import com.projectestimation.backend.teamorganization.repository.ProjectTeamOrganizationRepository;

@Service
public class ProjectTeamOrganizationService {

    public static final String STORAGE_FOLDER = "Baseline/PMP";
    public static final String FILE_SUFFIX = "_Project_Team_Organization.xls";
    public static final String EXCEL_CONTENT_TYPE = "application/vnd.ms-excel";

    private final OpportunityRepository opportunityRepository;
    private final ProjectTeamRepository projectTeamRepository;
    private final ProjectScheduleRepository projectScheduleRepository;
    private final ProjectTeamOrganizationRepository teamOrganizationRepository;
    private final ProjectTeamOrganizationExcelService excelService;
    private final OpportunityDocumentStorageService documentStorageService;
    private final DocumentSyncService documentSyncService;

    public ProjectTeamOrganizationService(
            OpportunityRepository opportunityRepository,
            ProjectTeamRepository projectTeamRepository,
            ProjectScheduleRepository projectScheduleRepository,
            ProjectTeamOrganizationRepository teamOrganizationRepository,
            ProjectTeamOrganizationExcelService excelService,
            OpportunityDocumentStorageService documentStorageService,
            @Lazy DocumentSyncService documentSyncService
    ) {
        this.opportunityRepository = opportunityRepository;
        this.projectTeamRepository = projectTeamRepository;
        this.projectScheduleRepository = projectScheduleRepository;
        this.teamOrganizationRepository = teamOrganizationRepository;
        this.excelService = excelService;
        this.documentStorageService = documentStorageService;
        this.documentSyncService = documentSyncService;
    }

    @Transactional
    public ProjectTeamOrganizationResponse generatePhaseOne(Long opportunityId) throws IOException {
        Opportunity opportunity = opportunityRepository.findById(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Opportunity not found: " + opportunityId));

        ProjectTeam projectTeam = projectTeamRepository.findByOpportunityId(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Project team not found for opportunity: " + opportunityId));

        ProjectSchedule projectSchedule = projectScheduleRepository.findByOpportunityId(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Work schedule not found for opportunity: " + opportunityId));

        if (projectSchedule.getProjectStartDate() == null || projectSchedule.getProjectEndDate() == null) {
            throw new BadRequestException(
                    "Project start date and end date are required in Work Schedule for opportunity: " + opportunityId);
        }

        List<String> developers = projectTeam.getDevelopers() == null
                ? List.of()
                : new ArrayList<>(projectTeam.getDevelopers());

        byte[] excelBytes = excelService.generatePhaseOneWorkbook(opportunity, projectTeam, projectSchedule);
        String fileName = buildFileName(opportunity.getOpportunityName());
        String relativePath = documentStorageService.replaceFile(opportunityId, STORAGE_FOLDER, fileName, excelBytes);
        String fileHash = documentStorageService.getFileChecksum(opportunityId, relativePath);
        LocalDateTime lastModified = documentStorageService.getLastModified(opportunityId, relativePath);

        ProjectTeamOrganization entity = teamOrganizationRepository.findByOpportunityId(opportunityId)
                .orElseGet(ProjectTeamOrganization::new);
        entity.setOpportunityId(opportunityId);
        entity.setFileName(fileName);
        entity.setFilePath(relativePath);
        entity.setFileType(EXCEL_CONTENT_TYPE);
        entity.setFileHash(fileHash);
        entity.setFileLastModified(lastModified);

        ProjectTeamOrganization saved = teamOrganizationRepository.save(entity);

        if (documentSyncService != null) {
            documentSyncService.publishEvent(DocumentChangeEvent.of(
                    opportunityId,
                    "PROJECT_TEAM_ORGANIZATION",
                    saved.getFilePath(),
                    "GENERATED",
                    fileHash,
                    "Project Team Organization Phase-I Excel generated"
            ));
        }

        return ProjectTeamOrganizationResponse.builder()
                .id(saved.getId())
                .opportunityId(opportunityId)
                .opportunityName(opportunity.getOpportunityName())
                .clientName(opportunity.getClientName())
                .phase(ProjectTeamOrganizationExcelService.PHASE_I_SHEET)
                .projectStartDate(projectSchedule.getProjectStartDate())
                .projectEndDate(projectSchedule.getProjectEndDate())
                .projectManager(projectTeam.getProjectManager())
                .teamLead(projectTeam.getTeamLead())
                .developers(developers)
                .databaseDeveloper(projectTeam.getDatabaseDevelopers())
                .tester(projectTeam.getTester())
                .fileName(saved.getFileName())
                .filePath(saved.getFilePath())
                .fileType(saved.getFileType())
                .fileHash(fileHash)
                .fileLastModified(lastModified)
                .createdAt(saved.getCreatedAt())
                .updatedAt(saved.getUpdatedAt())
                .build();
    }

    @Transactional(readOnly = true)
    public DownloadableTeamOrganization downloadPhaseOneFile(Long opportunityId) throws IOException {
        ProjectTeamOrganization record = teamOrganizationRepository.findByOpportunityId(opportunityId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Project Team Organization record not found for opportunity: " + opportunityId));

        String relativePath = record.getFilePath();
        if (relativePath == null || relativePath.isBlank() || !documentStorageService.exists(opportunityId, relativePath)) {
            throw new ResourceNotFoundException(
                    "Project Team Organization Phase-I workbook is missing on disk at path: "
                            + relativePath + ". Please regenerate it.");
        }

        byte[] content = documentStorageService.readFile(opportunityId, relativePath);
        String fileName = (record.getFileName() != null && !record.getFileName().isBlank())
                ? record.getFileName()
                : buildFileName(null);
        String fileType = (record.getFileType() != null && !record.getFileType().isBlank())
                ? record.getFileType()
                : EXCEL_CONTENT_TYPE;

        return new DownloadableTeamOrganization(fileName, fileType, content);
    }

    @Transactional(readOnly = true)
    public byte[] downloadPhaseOne(Long opportunityId) throws IOException {
        return downloadPhaseOneFile(opportunityId).content();
    }

    private String buildFileName(String opportunityName) {
        String safeName = opportunityName == null ? "" : opportunityName
                .replaceAll("[\\\\/:*?\"<>|\\s]+", "_")
                .trim();
        if (safeName.isBlank()) {
            safeName = "Opportunity";
        }
        return safeName + FILE_SUFFIX;
    }

    public record DownloadableTeamOrganization(String fileName, String fileType, byte[] content) {}
}
