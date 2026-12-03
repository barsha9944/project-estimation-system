package com.projectestimation.backend.qpm.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectestimation.backend.common.ai.gateway.AiGateway;
import com.projectestimation.backend.common.exception.AiGenerationFailedException;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.projectmetrics.dto.ProjectMetricsResponse;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult;

@Service
public class GeminiQpmOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(GeminiQpmOrchestrator.class);
    private static final int MAX_OUTPUT_TOKENS = 8192;

    private final AiGateway aiGateway;
    private final ObjectMapper objectMapper;

    public GeminiQpmOrchestrator(AiGateway aiGateway, ObjectMapper objectMapper) {
        this.aiGateway = aiGateway;
        this.objectMapper = objectMapper;
    }

    public QpmAnalysisResult analyze(
            Opportunity opportunity,
            ProjectMetricsResponse metrics,
            Integer startSprint,
            Integer endSprint) {
    	String prompt = buildPrompt(
    	        opportunity, metrics, startSprint, endSprint);

        log.info("Invoking AiGateway for QPM analysis of opportunityId={}", opportunity.getId());
        String rawResponse = aiGateway.generateJsonContent(prompt, MAX_OUTPUT_TOKENS);

        if (rawResponse == null || rawResponse.isBlank()) {
            throw new AiGenerationFailedException("Gemini returned an empty QPM analysis response");
        }

        String cleanedJson = stripCodeFences(rawResponse);
        try {
            QpmAnalysisResult result = objectMapper.readValue(cleanedJson, QpmAnalysisResult.class);
            validateResult(result);
            return result;
        } catch (JsonProcessingException ex) {
            log.error("Failed to parse Gemini QPM JSON response for opportunityId={}: {}",
                    opportunity.getId(), ex.getMessage());
            throw new AiGenerationFailedException(
                    "Gemini returned invalid structured JSON for QPM analysis: " + ex.getMessage(), ex);
        }
    }

    private void validateResult(QpmAnalysisResult result) {
        if (result == null) {
            throw new AiGenerationFailedException("Parsed QPM analysis result is null");
        }
        if (result.getDataAssessment() == null) {
            throw new AiGenerationFailedException("Gemini QPM analysis is missing required 'dataAssessment' section");
        }
        if (result.getBaselineRecommendations() == null
                || result.getBaselineRecommendations().getY1Quality() == null
                || result.getBaselineRecommendations().getY2Schedule() == null
                || result.getBaselineRecommendations().getY3Effort() == null) {
            throw new AiGenerationFailedException(
                    "Gemini QPM analysis is missing required 'baselineRecommendations' for Y1, Y2, or Y3");
        }
    }

    private String stripCodeFences(String raw) {
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    private String buildPrompt(
            Opportunity opportunity,
            ProjectMetricsResponse metrics,
            Integer startSprint,
            Integer endSprint) {
        String metricsJson;
        try {
            metricsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(metrics);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize extracted Summary Metrics data", e);
        }

        int sprintCount = metrics.getSprints() != null ? metrics.getSprints().size() : 0;

        return """
                You are a CMMI Level 5 Quantitative Project Management (QPM) and Project Performance Model (PPM) specialist.

                Analyze the ACTUAL Summary Metrics Excel data provided below for this specific opportunity and produce a structured JSON analysis.
                
                Generate Project Performance model/Regression equation when there is no insufficient data or wherever possible based on the bussiness objectives

                OPPORTUNITY CONTEXT:
                - Opportunity ID: %d
                - Opportunity Name: %s
                - Client Name: %s
                - Extracted Sprint Count: %d
- Selected Sprint Range: %d-%d
- Analyse ONLY the selected sprint observations supplied below.

                QUANTITATIVE OBJECTIVES:
                1. Y1 - Quality: Post-Delivery Defect Leakage <= 0.50 / UCP
                2. Y2 - Schedule: Schedule Variance within +/- 5%% ([-5.0%%, +5.0%%])
                3. Y3 - Effort: Effort Variance within +/- 5%% ([-5.0%%, +5.0%%])
               
        		MODEL 2 — DEFECT-BASED PROJECT PERFORMANCE MODEL

The required Model 2 is a multiple linear regression model.

Dependent variable (Y):
- Overall Defect Density (Defects/UCP), taken from the sprint-level quality metrics.

Candidate independent variables (X):
1. Analysis:
   - Analysis Defect Density
   - Analysis Review Defects
   - Analysis Defect Rate
   - Analysis Defect Detection Rate
2. Design:
   - Design Defect Density
   - Design Review Defects
   - Design Defect Rate
   - Design Defect Detection Rate
3. Coding:
   - Coding Defect Density
   - Code Review Defects
   - Unit Testing Defects
   - Code Review Detection Rate
   - Unit Testing Detection Rate
   - Coding Defect Rate
4. SIT:
   - SIT Test Case Review Defects
   - SIT Defects
   - SIT Test Case Review Detection Rate
   - SIT Detection Rate

ANALYTICAL RULES FOR MODEL 2:
- Analyze only the selected sprint observations.
- Do not use project-level Total or aggregate rows as sprint observations.
- Do not invent missing defect counts, defect densities, denominators, or detection rates.
- Do not derive SIT Defect Density unless its denominator is explicitly supported by the supplied metric definitions.
- Identify metrics that are missing or consistently zero.
- Identify predictors that are mathematically derived from, or strongly dependent on, other predictors.
- Do not recommend including mathematically redundant predictors together.
- Consider lower-level activities such as Code Review and Unit Testing separately where their data is available.
- Treat all listed independent variables as candidates, not mandatory predictors.
- The Java statistical engine is responsible for calculating regression coefficients, R-squared, adjusted R-squared, ANOVA, F-statistic, and p-value.
- Never invent or estimate regression coefficients in the AI response.
- If the sample size is insufficient for the selected number of predictors, explicitly state that Model 2 is statistically insufficient.
- Do not claim statistical significance without a valid calculation.

Model 2 should explain how subprocess defect metrics relate to Overall Defect Density.

                EXTRACTED SUMMARY METRICS DATA (FROM PHYSICAL EXCEL):
                %s

                STRICT ANALYTICAL RULES:
                0. The selected sprint range is authoritative. Use ONLY the supplied sprint
				   observations within this range for historical analysis, regression, ANOVA,
				   baselines and probabilities. Do not use project-wide aggregate values as
				   substitutes for missing selected-sprint observations.
                1. Base your assessment ONLY on the supplied metrics above.
                2. NEVER fabricate missing historical sprint observations, sample sizes, or statistical significance.
                3. If sprintCount < 3 or required fields are null/zero, explicitly set completenessStatus to "PARTIAL" or "INSUFFICIENT" and document the exact missing metrics and limitations.
                4. Provide defensible distribution parameters (distributionType: "NORMAL" or "TRIANGULAR", assumedMean, assumedStdDev, assumedMin, assumedMax, lmrLower, lmrUpper) for Y1, Y2, and Y3 so the backend can execute a 5,000-trial Monte Carlo simulation.
                5. For Y1 (Post-Delivery Defect Leakage / UCP), assumedMean and assumedMin must be >= 0.0.
                6. For Y2 (Schedule Variance %%) and Y3 (Effort Variance %%), express values in percentage points (e.g., 2.5 means 2.5%%, -3.0 means -3.0%%).
                7. Return ONLY valid JSON matching the exact schema below. Do not include markdown fences or commentary outside JSON.

                REQUIRED JSON SCHEMA:
                {
                  "dataAssessment": {
                    "completenessStatus": "SUFFICIENT | PARTIAL | INSUFFICIENT",
                    "observationsCount": %d,
                    "consistencyNotes": "string",
                    "missingMetrics": ["string"],
                    "modelingSuitabilityNotes": "string"
                  },
                  "metricRelationships": [
                    {
                      "dependentMetric": "string",
                      "independentMetric": "string",
                      "expectedDirection": "POSITIVE | NEGATIVE | NON_LINEAR | UNDETERMINED",
                      "rationale": "string",
                      "correlationStrengthAssessment": "string"
                    }
                  ],
                  "baselineRecommendations": {
                    "y1Quality": {
                      "objectiveName": "Post-Delivery Defect Leakage",
                      "targetDescription": "<= 0.50 / UCP",
                      "distributionType": "NORMAL | TRIANGULAR",
                      "assumedMean": 0.0,
                      "assumedStdDev": 0.0,
                      "assumedMin": 0.0,
                      "assumedMax": 0.0,
                      "lmrLower": 0.0,
                      "lmrUpper": 0.0,
                      "basisAndAssumptions": "string"
                    },
                    "y2Schedule": {
                      "objectiveName": "Schedule Variance",
                      "targetDescription": "Within +/- 5%%",
                      "distributionType": "NORMAL | TRIANGULAR",
                      "assumedMean": 0.0,
                      "assumedStdDev": 0.0,
                      "assumedMin": 0.0,
                      "assumedMax": 0.0,
                      "lmrLower": 0.0,
                      "lmrUpper": 0.0,
                      "basisAndAssumptions": "string"
                    },
                    "y3Effort": {
                      "objectiveName": "Effort Variance",
                      "targetDescription": "Within +/- 5%%",
                      "distributionType": "NORMAL | TRIANGULAR",
                      "assumedMean": 0.0,
                      "assumedStdDev": 0.0,
                      "assumedMin": 0.0,
                      "assumedMax": 0.0,
                      "lmrLower": 0.0,
                      "lmrUpper": 0.0,
                      "basisAndAssumptions": "string"
                    }
                  },
                  "simulationAssumptions": ["string"],
                  "risksAndDeviations": [
                    {
                      "objectiveArea": "Y1 Quality | Y2 Schedule | Y3 Effort | Data Quality",
                      "riskDescription": "string",
                      "severity": "HIGH | MEDIUM | LOW",
                      "likelihood": "HIGH | MEDIUM | LOW",
                      "mitigationAction": "string"
                    }
                  ],
                  "performancePredictions": ["string"],
                  "executiveSummary": "string"
                }
                """.formatted(
                opportunity.getId(),
                safe(opportunity.getOpportunityName()),
                safe(opportunity.getClientName()),
                sprintCount,
                startSprint,
                endSprint,
                metricsJson,
                sprintCount
        );
    }

    private String safe(String value) {
        return value != null ? value.trim() : "N/A";
    }
}
