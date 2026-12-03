package com.projectestimation.backend.teamorganization.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProjectTeamOrganizationResponse {

    private Long id;
    private Long opportunityId;
    private String opportunityName;
    private String clientName;
    private String phase;
    private LocalDate projectStartDate;
    private LocalDate projectEndDate;
    private String projectManager;
    private String teamLead;
    private List<String> developers;
    private String databaseDeveloper;
    private String tester;
    private String fileName;
    private String filePath;
    private String fileType;
    private String fileHash;
    private LocalDateTime fileLastModified;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
