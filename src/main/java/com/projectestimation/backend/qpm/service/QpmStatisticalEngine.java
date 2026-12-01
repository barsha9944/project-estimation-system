package com.projectestimation.backend.qpm.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import java.util.function.Function;

import org.springframework.stereotype.Service;

import com.projectestimation.backend.projectmetrics.dto.ProjectMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.QualityMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.SprintMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.SummaryMetricsResponse;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult.BaselineParameter;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary.MetricDescriptiveStat;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary.MonteCarloResult;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary.PpbLmrBaseline;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary.RegressionAnovaResult;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary.SimulationMetricSummary;

@Service
public class QpmStatisticalEngine {

    public static final int MONTE_CARLO_TRIALS = 5000;
    public static final double Y1_TARGET_MAX = 0.50;
    public static final double Y2_TARGET_ABS = 5.0;
    public static final double Y3_TARGET_ABS = 5.0;

    public QpmStatisticalSummary compute(
            Long opportunityId,
            ProjectMetricsResponse metrics,
            QpmAnalysisResult geminiAnalysis) {

        List<SprintMetricsResponse> sprints = metrics.getSprints() != null
                ? metrics.getSprints()
                : List.of();

        int sprintCount = sprints.size();
        String sufficiencyStatus;
        String sufficiencyMessage;

        if (sprintCount >= 3) {
            sufficiencyStatus = "SUFFICIENT";
            sufficiencyMessage = "Dataset contains " + sprintCount
                    + " sprint observations; OLS regression, ANOVA, and empirical baselines are computable where variance > 0.";
        } else if (sprintCount >= 1) {
            sufficiencyStatus = "LIMITED";
            sufficiencyMessage = "Dataset contains only " + sprintCount
                    + " sprint observation(s). Minimum 3 observations are required for OLS regression and ANOVA; "
                    + "regression/ANOVA are marked insufficient rather than fabricated, and Monte Carlo uses documented baseline assumptions.";
        } else {
            sufficiencyStatus = "INSUFFICIENT";
            sufficiencyMessage = "No sprint-level observations found in Summary Metrics Excel; "
                    + "only project-level summary and documented baseline assumptions are used.";
        }

        List<MetricDescriptiveStat> descriptiveStats = computeDescriptiveStats(metrics, sprints);
        List<RegressionAnovaResult> regressionModels = computeRegressionModels(sprints);
        List<PpbLmrBaseline> baselines = computeBaselines(metrics, sprints, geminiAnalysis);
        MonteCarloResult monteCarlo = runMonteCarlo(opportunityId, baselines);

        return QpmStatisticalSummary.builder()
                .sprintCount(sprintCount)
                .dataSufficiencyStatus(sufficiencyStatus)
                .sufficiencyMessage(sufficiencyMessage)
                .descriptiveStats(descriptiveStats)
                .regressionModels(regressionModels)
                .baselines(baselines)
                .monteCarlo(monteCarlo)
                .build();
    }

    private List<MetricDescriptiveStat> computeDescriptiveStats(
        ProjectMetricsResponse metrics,
        List<SprintMetricsResponse> sprints) {

    List<MetricDescriptiveStat> stats = new ArrayList<>();

    stats.add(buildStat("Actual Size", "UCP", sprints,
            s -> s.getSummary() != null ? s.getSummary().getActualSize() : null,
            null));

    stats.add(buildStat("Size Variance", "%", sprints,
            s -> s.getSummary() != null ? s.getSummary().getSizeVariance() : null,
            null));

    stats.add(buildStat("Total Planned Effort", "Hrs", sprints,
            s -> s.getSummary() != null ? s.getSummary().getTotalPlannedEffort() : null,
            null));

    stats.add(buildStat("Total Actual Effort", "Hrs", sprints,
            s -> s.getSummary() != null ? s.getSummary().getTotalActualEffort() : null,
            null));

    stats.add(buildStat("Effort Variance (Y3)", "%", sprints,
            s -> s.getSummary() != null ? s.getSummary().getEffortVariance() : null,
            null));

    stats.add(buildStat("Schedule Variance (Y2)", "%", sprints,
            s -> s.getSummary() != null ? s.getSummary().getScheduleVariance() : null,
            null));

    stats.add(buildStat("Overall Productivity", "UCP/Hr", sprints,
            s -> s.getSummary() != null ? s.getSummary().getActualOverallProductivity() : null,
            null));

    stats.add(buildStat("Review Effectiveness", "%", sprints,
            s -> s.getSummary() != null ? s.getSummary().getReviewEffectiveness() : null,
            null));

    stats.add(buildStat("Testing Effectiveness", "%", sprints,
            s -> s.getSummary() != null ? s.getSummary().getTestingEffectiveness() : null,
            null));

    stats.add(buildStat("Pre-Delivery Defect Density", "Defects/UCP", sprints,
            s -> s.getQuality() != null ? s.getQuality().getAveragePreDeliveryDefectDensity() : null,
            null));

    stats.add(buildStat("Post-Delivery Defect Leakage (Y1)", "Defects/UCP", sprints,
            s -> s.getQuality() != null ? s.getQuality().getPostDeliveryDefectDensity() : null,
            null));

    stats.add(buildStat("Defect Removal Efficiency", "%", sprints,
            s -> s.getQuality() != null ? s.getQuality().getDefectRemovalEfficiency() : null,
            null));

    return stats;
}

    private MetricDescriptiveStat buildStat(
            String name,
            String unit,
            List<SprintMetricsResponse> sprints,
            Function<SprintMetricsResponse, Double> extractor,
            Double projectTotalOrOverall) {

        List<Double> values = new ArrayList<>();
        for (SprintMetricsResponse sprint : sprints) {
            Double v = extractor.apply(sprint);
            if (v != null && Double.isFinite(v)) {
                values.add(v);
            }
        }

        if (values.isEmpty()) {
            return MetricDescriptiveStat.builder()
                    .metricName(name)
                    .unit(unit)
                    .count(0)
                    .projectTotalOrOverall(projectTotalOrOverall)
                    .build();
        }

        double sum = 0.0;
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (double v : values) {
            sum += v;
            if (v < min) min = v;
            if (v > max) max = v;
        }
        double mean = sum / values.size();
        double stdDev = computeSampleStdDev(values, mean);

        return MetricDescriptiveStat.builder()
                .metricName(name)
                .unit(unit)
                .count(values.size())
                .mean(mean)
                .stdDev(stdDev)
                .min(min)
                .max(max)
                .projectTotalOrOverall(projectTotalOrOverall)
                .build();
    }

    private List<RegressionAnovaResult> computeRegressionModels(List<SprintMetricsResponse> sprints) {
        List<RegressionAnovaResult> models = new ArrayList<>();

        models.add(runOlsAndAnova(
                "Model 1: Effort Variance vs. Size Variance",
                "Effort Variance (%)",
                "Size Variance (%)",
                sprints,
                s -> s.getSummary() != null ? s.getSummary().getSizeVariance() : null,
                s -> s.getSummary() != null ? s.getSummary().getEffortVariance() : null));

        models.add(runOlsAndAnova(
                "Model 2: Schedule Variance vs. Effort Variance",
                "Schedule Variance (%)",
                "Effort Variance (%)",
                sprints,
                s -> s.getSummary() != null ? s.getSummary().getEffortVariance() : null,
                s -> s.getSummary() != null ? s.getSummary().getScheduleVariance() : null));

        models.add(runOlsAndAnova(
                "Model 3: Post-Delivery Defect Leakage vs. Pre-Delivery Defect Density",
                "Post-Delivery Defect Leakage (/UCP)",
                "Pre-Delivery Defect Density (/UCP)",
                sprints,
                s -> s.getQuality() != null ? s.getQuality().getAveragePreDeliveryDefectDensity() : null,
                s -> s.getQuality() != null ? s.getQuality().getPostDeliveryDefectDensity() : null));

        return models;
    }

    private RegressionAnovaResult runOlsAndAnova(
            String modelName,
            String dependentName,
            String independentName,
            List<SprintMetricsResponse> sprints,
            Function<SprintMetricsResponse, Double> xExtractor,
            Function<SprintMetricsResponse, Double> yExtractor) {

        List<Double> xs = new ArrayList<>();
        List<Double> ys = new ArrayList<>();

        for (SprintMetricsResponse sprint : sprints) {
            Double x = xExtractor.apply(sprint);
            Double y = yExtractor.apply(sprint);
            if (x != null && y != null && Double.isFinite(x) && Double.isFinite(y)) {
                xs.add(x);
                ys.add(y);
            }
        }

        int n = xs.size();
        if (n < 3) {
            return RegressionAnovaResult.builder()
                    .modelName(modelName)
                    .dependentVariable(dependentName)
                    .independentVariable(independentName)
                    .sampleSize(n)
                    .computable(false)
                    .insufficientDataReason("Insufficient paired sprint observations (n=" + n
                            + ", minimum 3 required for OLS regression & ANOVA).")
                    .build();
        }

        double meanX = xs.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double meanY = ys.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);

        double sxx = 0.0;
        double syy = 0.0;
        double sxy = 0.0;
        for (int i = 0; i < n; i++) {
            double dx = xs.get(i) - meanX;
            double dy = ys.get(i) - meanY;
            sxx += dx * dx;
            syy += dy * dy;
            sxy += dx * dy;
        }

        if (sxx < 1e-9) {
            return RegressionAnovaResult.builder()
                    .modelName(modelName)
                    .dependentVariable(dependentName)
                    .independentVariable(independentName)
                    .sampleSize(n)
                    .computable(false)
                    .insufficientDataReason("Zero variance in independent variable '" + independentName
                            + "' across " + n + " sprint(s); regression slope is undefined.")
                    .build();
        }

        double slope = sxy / sxx;
        double intercept = meanY - slope * meanX;

        double ssRes = 0.0;
        for (int i = 0; i < n; i++) {
            double predicted = intercept + slope * xs.get(i);
            double residual = ys.get(i) - predicted;
            ssRes += residual * residual;
        }

        double ssReg = Math.max(0.0, syy - ssRes);
        int dfReg = 1;
        int dfRes = n - 2;
        int dfTotal = n - 1;

        double msReg = ssReg / dfReg;
        double msRes = ssRes / dfRes;
        double rSquared = syy > 1e-12 ? (ssReg / syy) : (ssRes < 1e-12 ? 1.0 : 0.0);
        double adjustedRSquared = 1.0 - ((1.0 - rSquared) * dfTotal / dfRes);
        double stdError = Math.sqrt(Math.max(0.0, msRes));
        double fStat = msRes > 1e-12 ? (msReg / msRes) : 0.0;
        double pValue = msRes > 1e-12 ? computeFTestPValue(fStat, dfReg, dfRes) : 1.0;

        return RegressionAnovaResult.builder()
                .modelName(modelName)
                .dependentVariable(dependentName)
                .independentVariable(independentName)
                .sampleSize(n)
                .computable(true)
                .slope(slope)
                .intercept(intercept)
                .rSquared(rSquared)
                .adjustedRSquared(adjustedRSquared)
                .standardError(stdError)
                .regressionDf(dfReg)
                .residualDf(dfRes)
                .totalDf(dfTotal)
                .regressionSS(ssReg)
                .residualSS(ssRes)
                .totalSS(syy)
                .regressionMS(msReg)
                .residualMS(msRes)
                .fStatistic(fStat)
                .pValueApprox(pValue)
                .statisticallySignificant(pValue < 0.05)
                .build();
    }

    private List<PpbLmrBaseline> computeBaselines(
            ProjectMetricsResponse metrics,
            List<SprintMetricsResponse> sprints,
            QpmAnalysisResult geminiAnalysis) {

        List<PpbLmrBaseline> list = new ArrayList<>();

        BaselineParameter y1Rec = geminiAnalysis.getBaselineRecommendations() != null
                ? geminiAnalysis.getBaselineRecommendations().getY1Quality() : null;
        BaselineParameter y2Rec = geminiAnalysis.getBaselineRecommendations() != null
                ? geminiAnalysis.getBaselineRecommendations().getY2Schedule() : null;
        BaselineParameter y3Rec = geminiAnalysis.getBaselineRecommendations() != null
                ? geminiAnalysis.getBaselineRecommendations().getY3Effort() : null;

        list.add(buildBaseline(
                "Y1", "Post-Delivery Defect Leakage", "Defects / UCP", "<= 0.50 / UCP",
                0.0, Y1_TARGET_MAX, true,
                extractValues(sprints, s -> s.getQuality() != null
                        ? s.getQuality().getPostDeliveryDefectDensity() : null),
                null,
                y1Rec, 0.25, 0.15));

        list.add(buildBaseline(
                "Y2", "Schedule Variance", "%", "Within +/- 5.0%",
                -Y2_TARGET_ABS, Y2_TARGET_ABS, false,
                extractValues(sprints, s -> s.getSummary() != null
                        ? s.getSummary().getScheduleVariance() : null),
                null,
                y2Rec, 0.0, 2.5));

        list.add(buildBaseline(
                "Y3", "Effort Variance", "%", "Within +/- 5.0%",
                -Y3_TARGET_ABS, Y3_TARGET_ABS, false,
                extractValues(sprints, s -> s.getSummary() != null
                        ? s.getSummary().getEffortVariance() : null),
                null,
                y3Rec, 0.0, 2.5));

        return list;
    }

    private PpbLmrBaseline buildBaseline(
            String code,
            String name,
            String unit,
            String targetRule,
            Double targetLower,
            Double targetUpper,
            boolean nonNegative,
            List<Double> sprintValues,
            Double overallValue,
            BaselineParameter rec,
            double fallbackMean,
            double fallbackStdDev) {

        Double histMean = null;
        Double histStd = null;
        if (!sprintValues.isEmpty()) {
            double mean = sprintValues.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
            histMean = mean;
            histStd = sprintValues.size() >= 2 ? computeSampleStdDev(sprintValues, mean) : null;
        } else if (overallValue != null && Double.isFinite(overallValue)) {
            histMean = overallValue;
        }

        double ppbMean;
        double stdForLmr;
        String note;

        if (histMean != null && histStd != null && histStd > 1e-6) {
            ppbMean = histMean;
            stdForLmr = histStd;
            note = "Calibrated directly from " + sprintValues.size() + " observed sprint(s) (empirical mean and sample std dev).";
        } else {
            ppbMean = (histMean != null) ? histMean
                    : (rec != null && rec.getAssumedMean() != null && Double.isFinite(rec.getAssumedMean())
                    ? rec.getAssumedMean() : fallbackMean);

            if (rec != null && rec.getAssumedStdDev() != null && rec.getAssumedStdDev() > 1e-6) {
                stdForLmr = rec.getAssumedStdDev();
            } else {
                stdForLmr = fallbackStdDev;
            }
            note = "Limited empirical dispersion (n=" + sprintValues.size()
                    + "); mean anchored to observed data where available and dispersion calibrated with documented assumption"
                    + (rec != null && rec.getBasisAndAssumptions() != null ? ": " + rec.getBasisAndAssumptions() : ".");
        }

        if (nonNegative && ppbMean < 0.0) {
            ppbMean = 0.0;
        }

        double lmrLower = (rec != null && rec.getLmrLower() != null && Double.isFinite(rec.getLmrLower()))
                ? rec.getLmrLower()
                : (ppbMean - 1.96 * stdForLmr);
        double lmrUpper = (rec != null && rec.getLmrUpper() != null && Double.isFinite(rec.getLmrUpper()))
                ? rec.getLmrUpper()
                : (ppbMean + 1.96 * stdForLmr);

        if (nonNegative && lmrLower < 0.0) {
            lmrLower = 0.0;
        }
        if (lmrUpper < lmrLower) {
            lmrUpper = ppbMean + 1.96 * stdForLmr;
        }

        String dist = (rec != null && rec.getDistributionType() != null && !rec.getDistributionType().isBlank())
                ? rec.getDistributionType().trim().toUpperCase()
                : "NORMAL";
        if (!"TRIANGULAR".equals(dist)) {
            dist = "NORMAL";
        }

        return PpbLmrBaseline.builder()
                .objectiveCode(code)
                .objectiveName(name)
                .unit(unit)
                .targetRule(targetRule)
                .targetLower(targetLower)
                .targetUpper(targetUpper)
                .historicalMean(histMean)
                .historicalStdDev(histStd)
                .ppbMean(ppbMean)
                .lmrLower(lmrLower)
                .lmrUpper(lmrUpper)
                .distributionUsed(dist)
                .assumptionNote(note)
                .build();
    }

    private MonteCarloResult runMonteCarlo(Long opportunityId, List<PpbLmrBaseline> baselines) {
        long seed = 20260101L + (opportunityId != null ? opportunityId : 0L);
        SplittableRandom random = new SplittableRandom(seed);

        PpbLmrBaseline y1Base = baselines.get(0);
        PpbLmrBaseline y2Base = baselines.get(1);
        PpbLmrBaseline y3Base = baselines.get(2);

        double[] y1Trials = new double[MONTE_CARLO_TRIALS];
        double[] y2Trials = new double[MONTE_CARLO_TRIALS];
        double[] y3Trials = new double[MONTE_CARLO_TRIALS];

        int y1Pass = 0;
        int y2Pass = 0;
        int y3Pass = 0;
        int jointPass = 0;

        for (int i = 0; i < MONTE_CARLO_TRIALS; i++) {
            double y1 = sampleFromBaseline(random, y1Base, true);
            double y2 = sampleFromBaseline(random, y2Base, false);
            double y3 = sampleFromBaseline(random, y3Base, false);

            y1Trials[i] = y1;
            y2Trials[i] = y2;
            y3Trials[i] = y3;

            boolean ok1 = y1 <= Y1_TARGET_MAX;
            boolean ok2 = y2 >= -Y2_TARGET_ABS && y2 <= Y2_TARGET_ABS;
            boolean ok3 = y3 >= -Y3_TARGET_ABS && y3 <= Y3_TARGET_ABS;

            if (ok1) y1Pass++;
            if (ok2) y2Pass++;
            if (ok3) y3Pass++;
            if (ok1 && ok2 && ok3) jointPass++;
        }

        return MonteCarloResult.builder()
                .trialCount(MONTE_CARLO_TRIALS)
                .randomSeed(seed)
                .y1Trials(y1Trials)
                .y2Trials(y2Trials)
                .y3Trials(y3Trials)
                .y1Summary(summarizeTrials("Y1", y1Base.getObjectiveName(), y1Trials, y1Pass))
                .y2Summary(summarizeTrials("Y2", y2Base.getObjectiveName(), y2Trials, y2Pass))
                .y3Summary(summarizeTrials("Y3", y3Base.getObjectiveName(), y3Trials, y3Pass))
                .jointAchievementProbability((double) jointPass / MONTE_CARLO_TRIALS)
                .build();
    }

    private double sampleFromBaseline(SplittableRandom random, PpbLmrBaseline baseline, boolean nonNegative) {
        double mean = baseline.getPpbMean() != null ? baseline.getPpbMean() : 0.0;
        double sigma = (baseline.getHistoricalStdDev() != null && baseline.getHistoricalStdDev() > 1e-6)
                ? baseline.getHistoricalStdDev()
                : Math.max(0.05, Math.abs(baseline.getLmrUpper() - baseline.getLmrLower()) / 3.92);

        double sample;
        if ("TRIANGULAR".equals(baseline.getDistributionUsed())) {
            double min = baseline.getLmrLower() != null ? baseline.getLmrLower() : (mean - 2.0 * sigma);
            double max = baseline.getLmrUpper() != null ? baseline.getLmrUpper() : (mean + 2.0 * sigma);
            double mode = Math.max(min, Math.min(max, mean));
            sample = sampleTriangular(random, min, mode, max);
        } else {
            sample = mean + sigma * nextGaussian(random);
        }

        if (nonNegative && sample < 0.0) {
            sample = 0.0;
        }
        return sample;
    }

    private double nextGaussian(SplittableRandom random) {
        double u1 = Math.max(1e-12, random.nextDouble());
        double u2 = random.nextDouble();
        return Math.sqrt(-2.0 * Math.log(u1)) * Math.cos(2.0 * Math.PI * u2);
    }

    private double sampleTriangular(SplittableRandom random, double min, double mode, double max) {
        if (max <= min + 1e-12) {
            return min;
        }
        double u = random.nextDouble();
        double fc = (mode - min) / (max - min);
        if (u < fc) {
            return min + Math.sqrt(u * (max - min) * (mode - min));
        }
        return max - Math.sqrt((1.0 - u) * (max - min) * (max - mode));
    }

    private SimulationMetricSummary summarizeTrials(
            String code,
            String name,
            double[] trials,
            int passCount) {

        double[] sorted = Arrays.copyOf(trials, trials.length);
        Arrays.sort(sorted);

        double sum = 0.0;
        for (double v : trials) {
            sum += v;
        }
        double mean = sum / trials.length;
        double sq = 0.0;
        for (double v : trials) {
            double d = v - mean;
            sq += d * d;
        }
        double stdDev = Math.sqrt(sq / (trials.length - 1));

        return SimulationMetricSummary.builder()
                .objectiveCode(code)
                .objectiveName(name)
                .mean(mean)
                .stdDev(stdDev)
                .min(sorted[0])
                .p5(percentile(sorted, 0.05))
                .p50(percentile(sorted, 0.50))
                .p95(percentile(sorted, 0.95))
                .max(sorted[sorted.length - 1])
                .objectiveProbability((double) passCount / trials.length)
                .build();
    }

    private double percentile(double[] sorted, double p) {
        double idx = p * (sorted.length - 1);
        int lo = (int) Math.floor(idx);
        int hi = (int) Math.ceil(idx);
        if (lo == hi) {
            return sorted[lo];
        }
        return sorted[lo] + (idx - lo) * (sorted[hi] - sorted[lo]);
    }

    private List<Double> extractValues(
            List<SprintMetricsResponse> sprints,
            Function<SprintMetricsResponse, Double> extractor) {
        List<Double> values = new ArrayList<>();
        for (SprintMetricsResponse sprint : sprints) {
            Double v = extractor.apply(sprint);
            if (v != null && Double.isFinite(v)) {
                values.add(v);
            }
        }
        return values;
    }

    private Double computeSampleStdDev(List<Double> values, double mean) {
        if (values.size() < 2) {
            return null;
        }
        double sumSq = 0.0;
        for (double v : values) {
            double d = v - mean;
            sumSq += d * d;
        }
        return Math.sqrt(sumSq / (values.size() - 1));
    }

    private double computeFTestPValue(double fStat, int df1, int df2) {
        if (fStat <= 0.0 || df1 <= 0 || df2 <= 0) {
            return 1.0;
        }
        double x = (double) df2 / (df2 + df1 * fStat);
        return regularizedBeta(x, df2 / 2.0, df1 / 2.0);
    }

    private double regularizedBeta(double x, double a, double b) {
        if (x <= 0.0) return 0.0;
        if (x >= 1.0) return 1.0;
        double bt = Math.exp(logGamma(a + b) - logGamma(a) - logGamma(b)
                + a * Math.log(x) + b * Math.log(1.0 - x));
        if (x < (a + 1.0) / (a + b + 2.0)) {
            return bt * betaContinuedFraction(x, a, b) / a;
        }
        return 1.0 - bt * betaContinuedFraction(1.0 - x, b, a) / b;
    }

    private double betaContinuedFraction(double x, double a, double b) {
        int maxIter = 200;
        double eps = 3e-14;
        double fpMin = 1e-30;
        double qab = a + b;
        double qap = a + 1.0;
        double qam = a - 1.0;
        double c = 1.0;
        double d = 1.0 - qab * x / qap;
        if (Math.abs(d) < fpMin) d = fpMin;
        d = 1.0 / d;
        double h = d;
        for (int m = 1; m <= maxIter; m++) {
            int m2 = 2 * m;
            double aa = m * (b - m) * x / ((qam + m2) * (a + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < fpMin) d = fpMin;
            c = 1.0 + aa / c;
            if (Math.abs(c) < fpMin) c = fpMin;
            d = 1.0 / d;
            h *= d * c;
            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < fpMin) d = fpMin;
            c = 1.0 + aa / c;
            if (Math.abs(c) < fpMin) c = fpMin;
            d = 1.0 / d;
            double del = d * c;
            h *= del;
            if (Math.abs(del - 1.0) < eps) {
                break;
            }
        }
        return h;
    }

    private double logGamma(double z) {
        double[] c = {
                76.18009172947146, -86.50532032941677,
                24.01409824083091, -1.231739572450155,
                0.1208650973866179e-2, -0.5395239384953e-5
        };
        double x = z;
        double y = z;
        double tmp = x + 5.5;
        tmp -= (x + 0.5) * Math.log(tmp);
        double ser = 1.000000000190015;
        for (double coeff : c) {
            y += 1.0;
            ser += coeff / y;
        }
        return -tmp + Math.log(2.5066282746310005 * ser / x);
    }
}
