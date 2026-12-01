package com.projectestimation.backend.qpm.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.projectestimation.backend.projectmetrics.dto.ProjectMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.QualityMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.SprintMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.SummaryMetricsResponse;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult.BaselineParameter;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult.BaselineRecommendations;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult.DataAssessment;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary.RegressionAnovaResult;

class QpmStatisticalEngineTest {

    private final QpmStatisticalEngine engine = new QpmStatisticalEngine();

    @Test
    void shouldFlagInsufficientDataForRegressionWhenFewerThanThreeSprints() {
        ProjectMetricsResponse metrics = new ProjectMetricsResponse();
        metrics.setSummary(buildSummary(100.0, 102.0, 2.0, 500.0, 510.0, 2.0, 30, 31, 3.33));
        metrics.setQuality(buildQuality(0.4, 0.2));
        metrics.setSprints(List.of(
                buildSprint(1, "Sprint 1", 50.0, 51.0, 2.0, 250.0, 255.0, 2.0, 15, 15, 0.0, 0.4, 0.2),
                buildSprint(2, "Sprint 2", 50.0, 51.0, 2.0, 250.0, 255.0, 2.0, 15, 16, 6.67, 0.4, 0.2)
        ));

        QpmStatisticalSummary summary = engine.compute(10L, metrics, buildGeminiStub());

        assertEquals(2, summary.getSprintCount());
        assertEquals("LIMITED", summary.getDataSufficiencyStatus());
        assertTrue(summary.getRegressionModels().stream().noneMatch(RegressionAnovaResult::isComputable));
        assertEquals(5000, summary.getMonteCarlo().getTrialCount());
    }

    @Test
    void shouldComputeOlsRegressionAnovaAndMonteCarloForFourSprints() {
        ProjectMetricsResponse metrics = new ProjectMetricsResponse();
        metrics.setSummary(buildSummary(200.0, 206.0, 3.0, 1000.0, 1030.0, 3.0, 60, 62, 3.33));
        metrics.setQuality(buildQuality(0.45, 0.25));
        metrics.setSprints(List.of(
                buildSprint(1, "Sprint 1", 50.0, 50.0, 0.0, 250.0, 248.0, -0.8, 15, 15, 0.0, 0.30, 0.18),
                buildSprint(2, "Sprint 2", 50.0, 52.0, 4.0, 250.0, 260.0, 4.0, 15, 16, 6.67, 0.50, 0.28),
                buildSprint(3, "Sprint 3", 50.0, 51.0, 2.0, 250.0, 254.0, 1.6, 15, 15, 0.0, 0.40, 0.22),
                buildSprint(4, "Sprint 4", 50.0, 53.0, 6.0, 250.0, 268.0, 7.2, 15, 16, 6.67, 0.60, 0.32)
        ));

        QpmStatisticalSummary summary = engine.compute(42L, metrics, buildGeminiStub());

        assertEquals(4, summary.getSprintCount());
        assertEquals("SUFFICIENT", summary.getDataSufficiencyStatus());
        assertTrue(summary.getRegressionModels().stream().allMatch(RegressionAnovaResult::isComputable));

        RegressionAnovaResult effortModel = summary.getRegressionModels().get(0);
        assertEquals(4, effortModel.getSampleSize());
        assertTrue(effortModel.getRSquared() > 0.9);
        assertEquals(1, effortModel.getRegressionDf());
        assertEquals(2, effortModel.getResidualDf());
        assertEquals(3, effortModel.getTotalDf());

        assertEquals(5000, summary.getMonteCarlo().getY1Trials().length);
        for (double y1 : summary.getMonteCarlo().getY1Trials()) {
            assertTrue(y1 >= 0.0, "Post-delivery defect leakage cannot be negative");
        }
        assertTrue(summary.getMonteCarlo().getY1Summary().getObjectiveProbability() >= 0.0
                && summary.getMonteCarlo().getY1Summary().getObjectiveProbability() <= 1.0);
        assertTrue(summary.getMonteCarlo().getJointAchievementProbability() >= 0.0
                && summary.getMonteCarlo().getJointAchievementProbability() <= 1.0);
    }

    private SprintMetricsResponse buildSprint(
            int num, String name,
            double origSize, double actSize, double sizeVar,
            double planEff, double actEff, double effVar,
            int planDur, int actDur, double schedVar,
            double preDef, double postDef) {
        SprintMetricsResponse sp = new SprintMetricsResponse();
        sp.setSprintNumber(num);
        sp.setTaskName(name);
        sp.setSummary(buildSummary(origSize, actSize, sizeVar, planEff, actEff, effVar, planDur, actDur, schedVar));
        sp.setQuality(buildQuality(preDef, postDef));
        return sp;
    }

    private SummaryMetricsResponse buildSummary(
            double origSize, double actSize, double sizeVar,
            double planEff, double actEff, double effVar,
            int planDur, int actDur, double schedVar) {
        SummaryMetricsResponse s = new SummaryMetricsResponse();
        s.setOriginalSize(origSize);
        s.setActualSize(actSize);
        s.setSizeVariance(sizeVar);
        s.setTotalPlannedEffort(planEff);
        s.setTotalActualEffort(actEff);
        s.setEffortVariance(effVar);
        s.setPlannedDuration(planDur);
        s.setActualDuration(actDur);
        s.setScheduleVariance(schedVar);
        s.setActualOverallProductivity(actEff > 0 ? actSize / actEff : 0.0);
        s.setReviewEffectiveness(85.0);
        s.setTestingEffectiveness(90.0);
        return s;
    }

    private QualityMetricsResponse buildQuality(double preDef, double postDef) {
        QualityMetricsResponse q = new QualityMetricsResponse();
        q.setAveragePreDeliveryDefectDensity(preDef);
        q.setPostDeliveryDefectDensity(postDef);
        q.setOverallDefectDensity(preDef + postDef);
        q.setUatDefects(2);
        q.setDefectRemovalEfficiency(88.0);
        return q;
    }

    private QpmAnalysisResult buildGeminiStub() {
        return QpmAnalysisResult.builder()
                .dataAssessment(DataAssessment.builder()
                        .completenessStatus("SUFFICIENT")
                        .observationsCount(4)
                        .build())
                .baselineRecommendations(BaselineRecommendations.builder()
                        .y1Quality(BaselineParameter.builder().distributionType("NORMAL").assumedMean(0.25).assumedStdDev(0.1).build())
                        .y2Schedule(BaselineParameter.builder().distributionType("NORMAL").assumedMean(2.0).assumedStdDev(2.0).build())
                        .y3Effort(BaselineParameter.builder().distributionType("NORMAL").assumedMean(2.0).assumedStdDev(2.0).build())
                        .build())
                .build();
    }
}
