package com.projectestimation.backend.qpm.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class QpmAnalysisResult {

    private DataAssessment dataAssessment;
    private List<MetricRelationshipInsight> metricRelationships;
    private BaselineRecommendations baselineRecommendations;
    private List<String> simulationAssumptions;
    private List<RiskItem> risksAndDeviations;
    private List<String> performancePredictions;
    private String executiveSummary;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DataAssessment {
        private String completenessStatus;
        private Integer observationsCount;
        private String consistencyNotes;
        private List<String> missingMetrics;
        private String modelingSuitabilityNotes;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MetricRelationshipInsight {
        private String dependentMetric;
        private String independentMetric;
        private String expectedDirection;
        private String rationale;
        private String correlationStrengthAssessment;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BaselineRecommendations {
        private BaselineParameter y1Quality;
        private BaselineParameter y2Schedule;
        private BaselineParameter y3Effort;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BaselineParameter {
        private String objectiveName;
        private String targetDescription;
        private String distributionType;
        private Double assumedMean;
        private Double assumedStdDev;
        private Double assumedMin;
        private Double assumedMax;
        private Double lmrLower;
        private Double lmrUpper;
        private String basisAndAssumptions;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RiskItem {
        private String objectiveArea;
        private String riskDescription;
        private String severity;
        private String likelihood;
        private String mitigationAction;
    }
}
