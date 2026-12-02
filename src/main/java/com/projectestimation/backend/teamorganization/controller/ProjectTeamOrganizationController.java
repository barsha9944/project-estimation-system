package com.projectestimation.backend.teamorganization.controller;

import java.io.IOException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.projectestimation.backend.common.response.ApiResponse;
import com.projectestimation.backend.teamorganization.dto.ProjectTeamOrganizationResponse;
import com.projectestimation.backend.teamorganization.service.ProjectTeamOrganizationService;
import com.projectestimation.backend.teamorganization.service.ProjectTeamOrganizationService.DownloadableTeamOrganization;

@RestController
@RequestMapping("/api/v1/opportunities/{opportunityId}/team-organization")
public class ProjectTeamOrganizationController {

    private final ProjectTeamOrganizationService teamOrganizationService;

    public ProjectTeamOrganizationController(ProjectTeamOrganizationService teamOrganizationService) {
        this.teamOrganizationService = teamOrganizationService;
    }

    @PostMapping("/generate")
    public ResponseEntity<ApiResponse<ProjectTeamOrganizationResponse>> generatePhaseOne(
            @PathVariable Long opportunityId
    ) throws IOException {
        ProjectTeamOrganizationResponse response = teamOrganizationService.generatePhaseOne(opportunityId);
        return ResponseEntity.ok(
                ApiResponse.success("Project Team Organization Phase-I workbook generated successfully.", response)
        );
    }

    @GetMapping("/download")
    public ResponseEntity<byte[]> downloadPhaseOne(
            @PathVariable Long opportunityId
    ) throws IOException {
        DownloadableTeamOrganization file = teamOrganizationService.downloadPhaseOneFile(opportunityId);

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.fileType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.fileName() + "\"")
                .body(file.content());
    }
}
