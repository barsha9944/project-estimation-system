package com.projectestimation.backend.qpm.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.projectestimation.backend.qpm.model.QpmStatus;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QpmGenerationResponse {

    private Long id;
    private Long opportunityId;
    private String opportunityName;
    private Integer documentSequence;
    private String documentName;
    private Integer startSprint;
    private Integer endSprint;
    private QpmStatus status;
    private String fileName;
    private String filePath;
    private String fileHash;
    private LocalDateTime fileLastModified;
    private String sourceMetricsFilePath;
    private Integer sprintCount;
    private String dataSufficiencyStatus;
    private Double y1AchievementProbability;
    private Double y2AchievementProbability;
    private Double y3AchievementProbability;
    private Double jointAchievementProbability;
    private List<String> warnings;
    private String errorMessage;
    private LocalDateTime generatedAt;
}
