package com.projectestimation.backend.qpm.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QpmStatisticalSummary {

    private int sprintCount;
    private String dataSufficiencyStatus;
    private String sufficiencyMessage;
    private List<MetricDescriptiveStat> descriptiveStats;
    private List<RegressionAnovaResult> regressionModels;
    private List<PpbLmrBaseline> baselines;
    private MonteCarloResult monteCarlo;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MetricDescriptiveStat {
        private String metricName;
        private String unit;
        private int count;
        private Double mean;
        private Double stdDev;
        private Double min;
        private Double max;
        private Double projectTotalOrOverall;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RegressionAnovaResult {
        private String modelName;
        private String dependentVariable;
        private String independentVariable;
        private int sampleSize;
        private boolean computable;
        private String insufficientDataReason;
        private Double slope;
        private Double intercept;
        private Double rSquared;
        private Double adjustedRSquared;
        private Double standardError;
        private Integer regressionDf;
        private Integer residualDf;
        private Integer totalDf;
        private Double regressionSS;
        private Double residualSS;
        private Double totalSS;
        private Double regressionMS;
        private Double residualMS;
        private Double fStatistic;
        private Double pValueApprox;
        private Boolean statisticallySignificant;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PpbLmrBaseline {
        private String objectiveCode;
        private String objectiveName;
        private String unit;
        private String targetRule;
        private Double targetLower;
        private Double targetUpper;
        private Double historicalMean;
        private Double historicalStdDev;
        private Double ppbMean;
        private Double lmrLower;
        private Double lmrUpper;
        private String distributionUsed;
        private String assumptionNote;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MonteCarloResult {
        private int trialCount;
        private long randomSeed;
        private double[] y1Trials;
        private double[] y2Trials;
        private double[] y3Trials;
        private SimulationMetricSummary y1Summary;
        private SimulationMetricSummary y2Summary;
        private SimulationMetricSummary y3Summary;
        private double jointAchievementProbability;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SimulationMetricSummary {
        private String objectiveCode;
        private String objectiveName;
        private double mean;
        private double stdDev;
        private double min;
        private double p5;
        private double p50;
        private double p95;
        private double max;
        private double objectiveProbability;
    }
}
