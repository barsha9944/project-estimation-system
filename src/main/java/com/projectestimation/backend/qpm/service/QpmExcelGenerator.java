package com.projectestimation.backend.qpm.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.DataValidationConstraint;
import org.apache.poi.ss.usermodel.DataValidationHelper;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xddf.usermodel.chart.AxisCrosses;
import org.apache.poi.xddf.usermodel.chart.AxisPosition;
import org.apache.poi.xddf.usermodel.chart.BarDirection;
import org.apache.poi.xddf.usermodel.chart.ChartTypes;
import org.apache.poi.xddf.usermodel.chart.LegendPosition;
import org.apache.poi.xddf.usermodel.chart.XDDFBarChartData;
import org.apache.poi.xddf.usermodel.chart.XDDFCategoryAxis;
import org.apache.poi.xddf.usermodel.chart.XDDFChartData;
import org.apache.poi.xddf.usermodel.chart.XDDFChartLegend;
import org.apache.poi.xddf.usermodel.chart.XDDFDataSource;
import org.apache.poi.xddf.usermodel.chart.XDDFDataSourcesFactory;
import org.apache.poi.xddf.usermodel.chart.XDDFNumericalDataSource;
import org.apache.poi.xddf.usermodel.chart.XDDFValueAxis;
import org.apache.poi.xssf.usermodel.XSSFChart;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFDrawing;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.projectmetrics.dto.ProjectMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.QualityMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.SprintMetricsResponse;
import com.projectestimation.backend.projectmetrics.dto.SummaryMetricsResponse;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult.MetricRelationshipInsight;
import com.projectestimation.backend.qpm.dto.QpmAnalysisResult.RiskItem;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary.MetricDescriptiveStat;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary.MonteCarloResult;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary.PpbLmrBaseline;
import com.projectestimation.backend.qpm.dto.QpmStatisticalSummary.RegressionAnovaResult;

@Component
public class QpmExcelGenerator {

    private static final String SHEET_SIMULATOR = "Interactive PPM Simulator";
    private static final String SHEET_REGRESSION = "Regression Models & ANOVA";
    private static final String SHEET_MONTE_CARLO = "PPB-LMR Baselines & Monte Carlo";
    private static final String SHEET_DATASET = "Sprints' Historical Dataset";

    public byte[] generateWorkbook(
            Opportunity opportunity,
            ProjectMetricsResponse metrics,
            QpmAnalysisResult geminiAnalysis,
            QpmStatisticalSummary stats,
            String sourceMetricsPath) throws IOException {

        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            StylePalette styles = new StylePalette(workbook);

            XSSFSheet simulatorSheet = workbook.createSheet(SHEET_SIMULATOR);
            XSSFSheet regressionSheet = workbook.createSheet(SHEET_REGRESSION);
            XSSFSheet monteCarloSheet = workbook.createSheet(SHEET_MONTE_CARLO);
            XSSFSheet datasetSheet = workbook.createSheet(SHEET_DATASET);

            buildHistoricalDatasetSheet(datasetSheet, opportunity, metrics, sourceMetricsPath, styles);
            buildInteractiveSimulatorSheet(simulatorSheet, opportunity, metrics, stats, styles);
            buildRegressionAnovaSheet(regressionSheet, opportunity, geminiAnalysis, stats, styles);
            buildMonteCarloSheet(monteCarloSheet, opportunity, geminiAnalysis, stats, styles);

            workbook.setForceFormulaRecalculation(true);
            workbook.write(out);
            return out.toByteArray();
        }
    }

    // =========================================================================
    // SHEET 1: INTERACTIVE PPM SIMULATOR
    // =========================================================================

    private void buildInteractiveSimulatorSheet(
            XSSFSheet sheet,
            Opportunity opportunity,
            ProjectMetricsResponse metrics,
            QpmStatisticalSummary stats,
            StylePalette s) {

        sheet.setDisplayGridlines(true);
        int[] widths = {28, 18, 18, 18, 18, 18, 18, 18, 18, 18, 22, 14, 14, 14};
        for (int i = 0; i < widths.length; i++) {
            sheet.setColumnWidth(i, widths[i] * 256);
        }

        createBanner(sheet, 0, 13,
                "CMMI Level 5 Quantitative Project Management (QPM) - Interactive PPM Simulator", s);

        Row meta = sheet.createRow(1);
        setCell(meta, 0, "Opportunity ID:", s.labelBold);
        setNumericCell(meta, 1, opportunity.getId().doubleValue(), s.intData);
        setCell(meta, 2, "Opportunity Name:", s.labelBold);
        setCell(meta, 3, safe(opportunity.getOpportunityName()), s.textData);
        setCell(meta, 5, "Client:", s.labelBold);
        setCell(meta, 6, safe(opportunity.getClientName()), s.textData);
        setCell(meta, 8, "Calibration:", s.labelBold);
        setCell(meta, 9, "1-5 Sprints", s.textData);

        // Quantitative Objectives Section (Rows 4..7 -> 1-based Excel rows 5..8)
        createSectionHeader(sheet, 3, 5, "1. Quantitative Objectives & Live Simulator Evaluation", s);
        Row objHeader = sheet.createRow(4);
        String[] objCols = {"Objective", "Metric", "Target Threshold", "Simulated Value", "Objective Status", "MC Pass Prob."};
        for (int c = 0; c < objCols.length; c++) {
            setCell(objHeader, c, objCols[c], s.tableHeader);
        }

        // Row 5 (Excel row 6): Y1
        Row y1Row = sheet.createRow(5);
        setCell(y1Row, 0, "Y1 - Quality", s.labelBold);
        setCell(y1Row, 1, "Post-Delivery Defect Leakage (/UCP)", s.textData);
        setCell(y1Row, 2, "<= 0.50 / UCP", s.textData);
        setFormulaCell(y1Row, 3, "B21", s.decimalData);
        setFormulaCell(y1Row, 4, "IF(D6<=0.5,\"PASS\",\"FAIL\")", s.statusFormula);
        setFormulaCell(y1Row, 5, "'" + SHEET_MONTE_CARLO + "'!E13", s.percentData);

        // Row 6 (Excel row 7): Y2
        Row y2Row = sheet.createRow(6);
        setCell(y2Row, 0, "Y2 - Schedule", s.labelBold);
        setCell(y2Row, 1, "Schedule Variance (%)", s.textData);
        setCell(y2Row, 2, "Within +/- 5.0%", s.textData);
        setFormulaCell(y2Row, 3, "B20", s.decimalData);
        setFormulaCell(y2Row, 4, "IF(AND(D7>=-5,D7<=5),\"PASS\",\"FAIL\")", s.statusFormula);
        setFormulaCell(y2Row, 5, "'" + SHEET_MONTE_CARLO + "'!E14", s.percentData);

        // Row 7 (Excel row 8): Y3
        Row y3Row = sheet.createRow(7);
        setCell(y3Row, 0, "Y3 - Effort", s.labelBold);
        setCell(y3Row, 1, "Effort Variance (%)", s.textData);
        setCell(y3Row, 2, "Within +/- 5.0%", s.textData);
        setFormulaCell(y3Row, 3, "B19", s.decimalData);
        setFormulaCell(y3Row, 4, "IF(AND(D8>=-5,D8<=5),\"PASS\",\"FAIL\")", s.statusFormula);
        setFormulaCell(y3Row, 5, "'" + SHEET_MONTE_CARLO + "'!E15", s.percentData);

        // Interactive Inputs (Rows 10..17 -> Excel rows 11..18)
        SummaryMetricsResponse sum = metrics.getSummary();
        QualityMetricsResponse qual = metrics.getQuality();

        double plannedSize = val(sum != null ? sum.getOriginalSize() : null, 100.0);
        double actualSize = val(sum != null ? sum.getActualSize() : null, plannedSize);
        double plannedEffort = val(sum != null ? sum.getTotalPlannedEffort() : null, 500.0);
        double actualEffort = val(sum != null ? sum.getTotalActualEffort() : null, plannedEffort);
        double plannedDur = sum != null && sum.getPlannedDuration() != null ? sum.getPlannedDuration() : 30.0;
        double actualDur = sum != null && sum.getActualDuration() != null ? sum.getActualDuration() : plannedDur;
        double uatDefects = qual != null && qual.getUatDefects() != null ? qual.getUatDefects() : 0.0;
        double postDefectDensity = qual != null && qual.getPostDeliveryDefectDensity() != null
                ? qual.getPostDeliveryDefectDensity()
                : (actualSize > 0 ? uatDefects / actualSize : 0.0);
        double effectiveDefects = uatDefects > 0 ? uatDefects : postDefectDensity * actualSize;
        double reviewEff = val(sum != null ? sum.getReviewEffectiveness() : null, 0.0);

        createSectionHeader(sheet, 9, 2, "2. Interactive What-If Inputs (Edit Blue Cells)", s);
        String[] inputLabels = {
                "Planned Size (UCP)",
                "Projected / Actual Size (UCP)",
                "Total Planned Effort (Hrs)",
                "Projected / Actual Effort (Hrs)",
                "Planned Duration (Days)",
                "Projected / Actual Duration (Days)",
                "Post-Delivery / UAT Defects (Count)",
                "Review Effectiveness (%)"
        };
        double[] inputDefaults = {
                plannedSize, actualSize, plannedEffort, actualEffort,
                plannedDur, actualDur, effectiveDefects, reviewEff
        };
        for (int i = 0; i < inputLabels.length; i++) {
            Row r = sheet.createRow(10 + i);
            setCell(r, 0, inputLabels[i], s.labelBold);
            setNumericCell(r, 1, inputDefaults[i], s.inputCell);
            setCell(r, 2, i < 2 ? "UCP" : (i < 4 ? "Hours" : (i < 6 ? "Days" : (i == 6 ? "Defects" : "%"))), s.textData);
        }

        // Data validations for interactive inputs
        DataValidationHelper dvHelper = sheet.getDataValidationHelper();
        DataValidationConstraint nonNegConstraint = dvHelper.createDecimalConstraint(
                DataValidationConstraint.OperatorType.GREATER_OR_EQUAL, "0", null);
        DataValidation nonNegValidation = dvHelper.createValidation(
                nonNegConstraint, new CellRangeAddressList(10, 17, 1, 1));
        nonNegValidation.setShowErrorBox(true);
        sheet.addValidationData(nonNegValidation);

        // Live Simulated Outputs (Rows 18..22 -> Excel rows 19..23)
        Row out1 = sheet.createRow(18);
        setCell(out1, 0, "Simulated Effort Variance (%) [Y3]", s.labelBold);
        setFormulaCell(out1, 1, "IF(B13>0,((B14-B13)/B13)*100,0)", s.decimalData);

        Row out2 = sheet.createRow(19);
        setCell(out2, 0, "Simulated Schedule Variance (%) [Y2]", s.labelBold);
        setFormulaCell(out2, 1, "IF(B15>0,((B16-B15)/B15)*100,0)", s.decimalData);

        Row out3 = sheet.createRow(20);
        setCell(out3, 0, "Simulated Post-Delivery Defect Leakage (/UCP) [Y1]", s.labelBold);
        setFormulaCell(out3, 1, "IF(B12>0,B17/B12,0)", s.decimalData);

        Row out4 = sheet.createRow(21);
        setCell(out4, 0, "Simulated Size Variance (%)", s.labelBold);
        setFormulaCell(out4, 1, "IF(B11>0,((B12-B11)/B11)*100,0)", s.decimalData);

        Row out5 = sheet.createRow(22);
        setCell(out5, 0, "Simulated Overall Productivity (UCP/Hr)", s.labelBold);
        setFormulaCell(out5, 1, "IF(B14>0,B12/B14,0)", s.decimalData);

        Row out6 = sheet.createRow(23);
        setCell(out6, 0, "Overall Objective Compliance", s.labelBold);
        setFormulaCell(out6, 1, "IF(AND(E6=\"PASS\",E7=\"PASS\",E8=\"PASS\"),\"ALL OBJECTIVES MET\",\"ACTION REQUIRED\")", s.statusFormula);

     // Sprint-wise Selected Range Calibration Table
        List<SprintMetricsResponse> sprints =
                metrics.getSprints() != null ? metrics.getSprints() : List.of();

        createSectionHeader(sheet, 25, 13,
                "3. Sprint-Wise Performance Calibration & Objective Tracking (Selected Range)", s);

        // Keep the existing table header definitions and styling,
        // but generate data rows from the selected sprint list.
    }

    private void addSprintVarianceChart(XSSFSheet sheet) {
        XSSFDrawing drawing = sheet.createDrawingPatriarch();
        XSSFClientAnchor anchor = drawing.createAnchor(0, 0, 0, 0, 6, 9, 14, 24);
        XSSFChart chart = drawing.createChart(anchor);
        chart.setTitleText("Sprint-Wise Effort & Schedule Variance (%)");
        chart.setTitleOverlay(false);

        XDDFChartLegend legend = chart.getOrAddLegend();
        legend.setPosition(LegendPosition.BOTTOM);

        XDDFCategoryAxis bottomAxis = chart.createCategoryAxis(AxisPosition.BOTTOM);
        bottomAxis.setTitle("Sprint");
        XDDFValueAxis leftAxis = chart.createValueAxis(AxisPosition.LEFT);
        leftAxis.setTitle("Variance (%)");
        leftAxis.setCrosses(AxisCrosses.AUTO_ZERO);

        XDDFDataSource<String> sprints = XDDFDataSourcesFactory.fromStringCellRange(
                sheet, new CellRangeAddress(27, 31, 0, 0));
        XDDFNumericalDataSource<Double> effortVar = XDDFDataSourcesFactory.fromNumericCellRange(
                sheet, new CellRangeAddress(27, 31, 6, 6));
        XDDFNumericalDataSource<Double> scheduleVar = XDDFDataSourcesFactory.fromNumericCellRange(
                sheet, new CellRangeAddress(27, 31, 9, 9));

        XDDFChartData data = chart.createData(ChartTypes.BAR, bottomAxis, leftAxis);
        XDDFBarChartData barData = (XDDFBarChartData) data;
        barData.setBarDirection(BarDirection.COL);

        XDDFChartData.Series s1 = data.addSeries(sprints, effortVar);
        s1.setTitle("Effort Variance (%)", null);
        XDDFChartData.Series s2 = data.addSeries(sprints, scheduleVar);
        s2.setTitle("Schedule Variance (%)", null);

        chart.plot(data);
    }

    // =========================================================================
    // SHEET 2: REGRESSION MODELS & ANOVA
    // =========================================================================

    private void buildRegressionAnovaSheet(
            XSSFSheet sheet,
            Opportunity opportunity,
            QpmAnalysisResult geminiAnalysis,
            QpmStatisticalSummary stats,
            StylePalette s) {

        sheet.setDisplayGridlines(true);
        int[] widths = {36, 18, 18, 18, 18, 18, 18, 28};
        for (int i = 0; i < widths.length; i++) {
            sheet.setColumnWidth(i, widths[i] * 256);
        }

        createBanner(sheet, 0, 7,
                "Regression Models, ANOVA & Metric Relationships - " + safe(opportunity.getOpportunityName()), s);

        int r = 2;
        createSectionHeader(sheet, r++, 7, "1. Data Sufficiency & Modeling Readiness Assessment", s);
        Row sufRow1 = sheet.createRow(r++);
        setCell(sufRow1, 0, "Data Sufficiency Status", s.labelBold);
        setCell(sufRow1, 1, safe(stats.getDataSufficiencyStatus()), s.labelBold);
        setCell(sufRow1, 2, "Sprint Observations", s.labelBold);
        setNumericCell(sufRow1, 3, stats.getSprintCount(), s.intData);

        Row sufRow2 = sheet.createRow(r++);
        setCell(sufRow2, 0, "Statistical Engine Assessment", s.labelBold);
        setCell(sufRow2, 1, safe(stats.getSufficiencyMessage()), s.textData);
        sheet.addMergedRegion(new CellRangeAddress(sufRow2.getRowNum(), sufRow2.getRowNum(), 1, 7));

        if (geminiAnalysis != null && geminiAnalysis.getDataAssessment() != null) {
            Row sufRow3 = sheet.createRow(r++);
            setCell(sufRow3, 0, "AI Quantitative Analyst Notes", s.labelBold);
            setCell(sufRow3, 1, safe(geminiAnalysis.getDataAssessment().getModelingSuitabilityNotes()), s.textData);
            sheet.addMergedRegion(new CellRangeAddress(sufRow3.getRowNum(), sufRow3.getRowNum(), 1, 7));
        }

        r++;
        createSectionHeader(sheet, r++, 7, "2. Descriptive Statistics (Extracted Project & Sprint Metrics)", s);
        Row descHdr = sheet.createRow(r++);
        String[] descCols = {"Metric Name", "Unit", "Count (N)", "Mean", "Std Dev", "Min", "Max", "Project Overall / Total"};
        for (int c = 0; c < descCols.length; c++) {
            setCell(descHdr, c, descCols[c], s.tableHeader);
        }

        if (stats.getDescriptiveStats() != null) {
            for (MetricDescriptiveStat stat : stats.getDescriptiveStats()) {
                Row dr = sheet.createRow(r++);
                setCell(dr, 0, safe(stat.getMetricName()), s.textData);
                setCell(dr, 1, safe(stat.getUnit()), s.textData);
                setNumericCell(dr, 2, stat.getCount(), s.intData);
                setNullableDecimal(dr, 3, stat.getMean(), s.decimalData, s.textData);
                setNullableDecimal(dr, 4, stat.getStdDev(), s.decimalData, s.textData);
                setNullableDecimal(dr, 5, stat.getMin(), s.decimalData, s.textData);
                setNullableDecimal(dr, 6, stat.getMax(), s.decimalData, s.textData);
                setNullableDecimal(dr, 7, stat.getProjectTotalOrOverall(), s.decimalData, s.textData);
            }
        }

        r++;
        createSectionHeader(sheet, r++, 7, "3. OLS Regression Models & ANOVA Analysis", s);

        if (stats.getRegressionModels() != null) {
            for (RegressionAnovaResult model : stats.getRegressionModels()) {
                Row mTitle = sheet.createRow(r++);
                setCell(mTitle, 0, safe(model.getModelName()), s.subHeader);
                sheet.addMergedRegion(new CellRangeAddress(mTitle.getRowNum(), mTitle.getRowNum(), 0, 7));

                if (!model.isComputable()) {
                    Row insuff = sheet.createRow(r++);
                    setCell(insuff, 0, "Status: INSUFFICIENT DATA", s.statusFail);
                    setCell(insuff, 1, safe(model.getInsufficientDataReason()), s.textData);
                    sheet.addMergedRegion(new CellRangeAddress(insuff.getRowNum(), insuff.getRowNum(), 1, 7));
                    r++;
                    continue;
                }

                boolean multipleRegression = model.getPredictorCoefficients() != null
                        && !model.getPredictorCoefficients().isEmpty();

                if (multipleRegression) {
                    Row equationLabel = sheet.createRow(r++);
                    setCell(equationLabel, 0, "Regression Equation", s.labelBold);
                    setCell(equationLabel, 1, safe(model.getRegressionEquation()), s.textData);
                    sheet.addMergedRegion(new CellRangeAddress(equationLabel.getRowNum(), equationLabel.getRowNum(), 1, 7));

                    Row coefficientHeader = sheet.createRow(r++);
                    setCell(coefficientHeader, 0, "Predictor", s.tableHeader);
                    setCell(coefficientHeader, 1, "Coefficient", s.tableHeader);
                    sheet.addMergedRegion(new CellRangeAddress(coefficientHeader.getRowNum(), coefficientHeader.getRowNum(), 1, 2));
                    setCell(coefficientHeader, 3, "Role", s.tableHeader);
                    sheet.addMergedRegion(new CellRangeAddress(coefficientHeader.getRowNum(), coefficientHeader.getRowNum(), 3, 7));

                    Row interceptRow = sheet.createRow(r++);
                    setCell(interceptRow, 0, "Intercept", s.labelBold);
                    setNullableDecimal(interceptRow, 1, model.getIntercept(), s.decimalData, s.textData);
                    sheet.addMergedRegion(new CellRangeAddress(interceptRow.getRowNum(), interceptRow.getRowNum(), 1, 2));
                    setCell(interceptRow, 3, "Constant term", s.textData);
                    sheet.addMergedRegion(new CellRangeAddress(interceptRow.getRowNum(), interceptRow.getRowNum(), 3, 7));

                    for (QpmStatisticalSummary.RegressionCoefficient coefficient : model.getPredictorCoefficients()) {
                        Row coefficientRow = sheet.createRow(r++);
                        setCell(coefficientRow, 0, safe(coefficient.getPredictorName()), s.textData);
                        setNullableDecimal(coefficientRow, 1, coefficient.getCoefficient(), s.decimalData, s.textData);
                        sheet.addMergedRegion(new CellRangeAddress(coefficientRow.getRowNum(), coefficientRow.getRowNum(), 1, 2));
                        setCell(coefficientRow, 3, "Independent variable", s.textData);
                        sheet.addMergedRegion(new CellRangeAddress(coefficientRow.getRowNum(), coefficientRow.getRowNum(), 3, 7));
                    }
                } else {
                    Row regHdr = sheet.createRow(r++);
                    String[] regCols = {"Sample (N)", "Slope (b1)", "Intercept (b0)", "R-Squared", "Adj. R-Squared", "Std Error", "F-Statistic", "P-Value"};
                    for (int c = 0; c < regCols.length; c++) {
                        setCell(regHdr, c, regCols[c], s.tableHeader);
                    }
                    Row regVal = sheet.createRow(r++);
                    setNumericCell(regVal, 0, model.getSampleSize(), s.intData);
                    setNullableDecimal(regVal, 1, model.getSlope(), s.decimalData, s.textData);
                    setNullableDecimal(regVal, 2, model.getIntercept(), s.decimalData, s.textData);
                    setNullableDecimal(regVal, 3, model.getRSquared(), s.decimalData, s.textData);
                    setNullableDecimal(regVal, 4, model.getAdjustedRSquared(), s.decimalData, s.textData);
                    setNullableDecimal(regVal, 5, model.getStandardError(), s.decimalData, s.textData);
                    setNullableDecimal(regVal, 6, model.getFStatistic(), s.decimalData, s.textData);
                    setNullableDecimal(regVal, 7, model.getPValueApprox(), s.decimalData, s.textData);
                }

                Row modelStatsHeader = sheet.createRow(r++);
                String[] modelStatsCols = {"Sample (N)", "R-Squared", "Adj. R-Squared", "Std Error", "F-Statistic", "P-Value", "Significant?", ""};
                for (int c = 0; c < modelStatsCols.length; c++) {
                    setCell(modelStatsHeader, c, modelStatsCols[c], s.tableHeader);
                }
                Row modelStats = sheet.createRow(r++);
                setNumericCell(modelStats, 0, model.getSampleSize(), s.intData);
                setNullableDecimal(modelStats, 1, model.getRSquared(), s.decimalData, s.textData);
                setNullableDecimal(modelStats, 2, model.getAdjustedRSquared(), s.decimalData, s.textData);
                setNullableDecimal(modelStats, 3, model.getStandardError(), s.decimalData, s.textData);
                setNullableDecimal(modelStats, 4, model.getFStatistic(), s.decimalData, s.textData);
                setNullableDecimal(modelStats, 5, model.getPValueApprox(), s.decimalData, s.textData);
                setCell(modelStats, 6, model.getStatisticallySignificant() == null
                        ? "N/A" : (model.getStatisticallySignificant() ? "YES" : "NO"), s.textData);

                Row anovaHdr = sheet.createRow(r++);
                String[] anovaCols = {"ANOVA Source", "df", "SS", "MS", "F-Statistic", "P-Value", "Significant (alpha=0.05)", ""};
                for (int c = 0; c < anovaCols.length; c++) {
                    setCell(anovaHdr, c, anovaCols[c], s.tableHeader);
                }

                Row aReg = sheet.createRow(r++);
                setCell(aReg, 0, "Regression", s.labelBold);
                setNullableInt(aReg, 1, model.getRegressionDf(), s.intData);
                setNullableDecimal(aReg, 2, model.getRegressionSS(), s.decimalData, s.textData);
                setNullableDecimal(aReg, 3, model.getRegressionMS(), s.decimalData, s.textData);
                setNullableDecimal(aReg, 4, model.getFStatistic(), s.decimalData, s.textData);
                setNullableDecimal(aReg, 5, model.getPValueApprox(), s.decimalData, s.textData);
                setCell(aReg, 6, model.getStatisticallySignificant() == null
                        ? "N/A" : (model.getStatisticallySignificant() ? "YES" : "NO"), s.textData);

                Row aRes = sheet.createRow(r++);
                setCell(aRes, 0, "Residual", s.labelBold);
                setNullableInt(aRes, 1, model.getResidualDf(), s.intData);
                setNullableDecimal(aRes, 2, model.getResidualSS(), s.decimalData, s.textData);
                setNullableDecimal(aRes, 3, model.getResidualMS(), s.decimalData, s.textData);

                Row aTot = sheet.createRow(r++);
                setCell(aTot, 0, "Total", s.labelBold);
                setNullableInt(aTot, 1, model.getTotalDf(), s.intData);
                setNullableDecimal(aTot, 2, model.getTotalSS(), s.decimalData, s.textData);
                r++;
            }
        }

        if (geminiAnalysis != null && geminiAnalysis.getMetricRelationships() != null
                && !geminiAnalysis.getMetricRelationships().isEmpty()) {
            createSectionHeader(sheet, r++, 7, "4. Metric Relationship Insights (AI Quantitative Analysis)", s);
            Row relHdr = sheet.createRow(r++);
            String[] relCols = {"Dependent Metric", "Independent Metric", "Direction", "Strength Assessment", "Rationale", "", "", ""};
            for (int c = 0; c < 5; c++) {
                setCell(relHdr, c, relCols[c], s.tableHeader);
            }
            sheet.addMergedRegion(new CellRangeAddress(relHdr.getRowNum(), relHdr.getRowNum(), 4, 7));

            for (MetricRelationshipInsight rel : geminiAnalysis.getMetricRelationships()) {
                Row rr = sheet.createRow(r++);
                setCell(rr, 0, safe(rel.getDependentMetric()), s.textData);
                setCell(rr, 1, safe(rel.getIndependentMetric()), s.textData);
                setCell(rr, 2, safe(rel.getExpectedDirection()), s.textData);
                setCell(rr, 3, safe(rel.getCorrelationStrengthAssessment()), s.textData);
                setCell(rr, 4, safe(rel.getRationale()), s.textData);
                sheet.addMergedRegion(new CellRangeAddress(rr.getRowNum(), rr.getRowNum(), 4, 7));
            }
        }
    }

    private void buildMonteCarloSheet(
            XSSFSheet sheet,
            Opportunity opportunity,
            QpmAnalysisResult geminiAnalysis,
            QpmStatisticalSummary stats,
            StylePalette s) {

        sheet.setDisplayGridlines(true);
        int[] widths = {24, 24, 18, 18, 18, 16, 16, 16, 16, 16, 40};
        for (int i = 0; i < widths.length; i++) {
            sheet.setColumnWidth(i, widths[i] * 256);
        }

        createBanner(sheet, 0, 10,
                "PPB-LMR Baselines & 5,000-Trial Monte Carlo Simulation - " + safe(opportunity.getOpportunityName()), s);

        // Section 1: PPB-LMR Baselines (Rows 2..6)
        int r = 2;
        createSectionHeader(sheet, r++, 10, "1. Project Performance Baselines (PPB) & Lower/Upper Management Ranges (LMR)", s);
        Row bHdr = sheet.createRow(r++);
        String[] bCols = {"Code", "Objective", "Unit", "Target Rule", "Hist. Mean", "Hist. StdDev", "PPB Mean", "LMR Lower", "LMR Upper", "Distribution", "Basis & Assumptions"};
        for (int c = 0; c < bCols.length; c++) {
            setCell(bHdr, c, bCols[c], s.tableHeader);
        }

        for (PpbLmrBaseline b : stats.getBaselines()) {
            Row br = sheet.createRow(r++);
            setCell(br, 0, b.getObjectiveCode(), s.labelBold);
            setCell(br, 1, b.getObjectiveName(), s.textData);
            setCell(br, 2, b.getUnit(), s.textData);
            setCell(br, 3, b.getTargetRule(), s.textData);
            setNullableDecimal(br, 4, b.getHistoricalMean(), s.decimalData, s.textData);
            setNullableDecimal(br, 5, b.getHistoricalStdDev(), s.decimalData, s.textData);
            setNumericCell(br, 6, b.getPpbMean(), s.decimalData);
            setNumericCell(br, 7, b.getLmrLower(), s.decimalData);
            setNumericCell(br, 8, b.getLmrUpper(), s.decimalData);
            setCell(br, 9, b.getDistributionUsed(), s.textData);
            setCell(br, 10, b.getAssumptionNote(), s.textData);
        }

        // Determine where the 5,000 trials table will live (we know exact row numbers!)
        // Let's place Section 2 (MC Summary) at rows 9..16, Section 3 (Assumptions/Risks) dynamically,
        // and reserve Section 4 (5,000 trials) starting at a fixed or computed row!
        List<String> assumptions = geminiAnalysis.getSimulationAssumptions() != null
                ? geminiAnalysis.getSimulationAssumptions() : List.of("Normal/Triangular distributions calibrated from extracted metrics.");
        List<RiskItem> risks = geminiAnalysis.getRisksAndDeviations() != null
                ? geminiAnalysis.getRisksAndDeviations() : List.of();
        List<String> predictions = geminiAnalysis.getPerformancePredictions() != null
                ? geminiAnalysis.getPerformancePredictions() : List.of();

        int metaBlockRows = 2 + assumptions.size() + 2 + risks.size() + 2 + predictions.size() + 2;
        int trialsHeaderRowIdx = 18 + metaBlockRows;
        int trialsStartRowIdx = trialsHeaderRowIdx + 1;
        int trialsEndRowIdx = trialsStartRowIdx + QpmStatisticalEngine.MONTE_CARLO_TRIALS - 1;
        int excelStart = trialsStartRowIdx + 1;
        int excelEnd = trialsEndRowIdx + 1;

        // Section 2: 5,000-Trial Monte Carlo Summary (Live Excel Formulas referencing trials table)
        r = 9;
        createSectionHeader(sheet, r++, 10, "2. 5,000-Trial Monte Carlo Simulation Results (Live Excel Formulas)", s);
        Row mcMeta = sheet.createRow(r++);
        setCell(mcMeta, 0, "Total Trials:", s.labelBold);
        setNumericCell(mcMeta, 1, QpmStatisticalEngine.MONTE_CARLO_TRIALS, s.intData);
        setCell(mcMeta, 2, "Random Seed:", s.labelBold);
        setNumericCell(mcMeta, 3, stats.getMonteCarlo().getRandomSeed(), s.intData);

        Row mcHdr = sheet.createRow(r++);
        String[] mcCols = {"Objective", "Target", "Sim. Mean", "Sim. StdDev", "Pass Prob.", "Min", "P5", "P50 (Median)", "P95", "Max", "Risk Assessment"};
        for (int c = 0; c < mcCols.length; c++) {
            setCell(mcHdr, c, mcCols[c], s.tableHeader);
        }

        // Row 12 (Excel row 13): Y1 -> Col B in trials
        Row mcY1 = sheet.createRow(r++);
        setCell(mcY1, 0, "Y1 - Defect Leakage (/UCP)", s.labelBold);
        setCell(mcY1, 1, "<= 0.50", s.textData);
        setFormulaCell(mcY1, 2, "AVERAGE(B" + excelStart + ":B" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY1, 3, "STDEV(B" + excelStart + ":B" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY1, 4, "COUNTIF(B" + excelStart + ":B" + excelEnd + ",\"<=0.5\")/" + QpmStatisticalEngine.MONTE_CARLO_TRIALS, s.percentData);
        setFormulaCell(mcY1, 5, "MIN(B" + excelStart + ":B" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY1, 6, "PERCENTILE(B" + excelStart + ":B" + excelEnd + ",0.05)", s.decimalData);
        setFormulaCell(mcY1, 7, "PERCENTILE(B" + excelStart + ":B" + excelEnd + ",0.5)", s.decimalData);
        setFormulaCell(mcY1, 8, "PERCENTILE(B" + excelStart + ":B" + excelEnd + ",0.95)", s.decimalData);
        setFormulaCell(mcY1, 9, "MAX(B" + excelStart + ":B" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY1, 10, "IF(E13>=0.8,\"Low Risk\",IF(E13>=0.5,\"Moderate Risk\",\"High Risk\"))", s.statusFormula);

        // Row 13 (Excel row 14): Y2 -> Col C in trials
        Row mcY2 = sheet.createRow(r++);
        setCell(mcY2, 0, "Y2 - Schedule Variance (%)", s.labelBold);
        setCell(mcY2, 1, "+/- 5.0%", s.textData);
        setFormulaCell(mcY2, 2, "AVERAGE(C" + excelStart + ":C" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY2, 3, "STDEV(C" + excelStart + ":C" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY2, 4, "COUNTIFS(C" + excelStart + ":C" + excelEnd + ",\">=-5\",C" + excelStart + ":C" + excelEnd + ",\"<=5\")/" + QpmStatisticalEngine.MONTE_CARLO_TRIALS, s.percentData);
        setFormulaCell(mcY2, 5, "MIN(C" + excelStart + ":C" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY2, 6, "PERCENTILE(C" + excelStart + ":C" + excelEnd + ",0.05)", s.decimalData);
        setFormulaCell(mcY2, 7, "PERCENTILE(C" + excelStart + ":C" + excelEnd + ",0.5)", s.decimalData);
        setFormulaCell(mcY2, 8, "PERCENTILE(C" + excelStart + ":C" + excelEnd + ",0.95)", s.decimalData);
        setFormulaCell(mcY2, 9, "MAX(C" + excelStart + ":C" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY2, 10, "IF(E14>=0.8,\"Low Risk\",IF(E14>=0.5,\"Moderate Risk\",\"High Risk\"))", s.statusFormula);

        // Row 14 (Excel row 15): Y3 -> Col D in trials
        Row mcY3 = sheet.createRow(r++);
        setCell(mcY3, 0, "Y3 - Effort Variance (%)", s.labelBold);
        setCell(mcY3, 1, "+/- 5.0%", s.textData);
        setFormulaCell(mcY3, 2, "AVERAGE(D" + excelStart + ":D" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY3, 3, "STDEV(D" + excelStart + ":D" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY3, 4, "COUNTIFS(D" + excelStart + ":D" + excelEnd + ",\">=-5\",D" + excelStart + ":D" + excelEnd + ",\"<=5\")/" + QpmStatisticalEngine.MONTE_CARLO_TRIALS, s.percentData);
        setFormulaCell(mcY3, 5, "MIN(D" + excelStart + ":D" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY3, 6, "PERCENTILE(D" + excelStart + ":D" + excelEnd + ",0.05)", s.decimalData);
        setFormulaCell(mcY3, 7, "PERCENTILE(D" + excelStart + ":D" + excelEnd + ",0.5)", s.decimalData);
        setFormulaCell(mcY3, 8, "PERCENTILE(D" + excelStart + ":D" + excelEnd + ",0.95)", s.decimalData);
        setFormulaCell(mcY3, 9, "MAX(D" + excelStart + ":D" + excelEnd + ")", s.decimalData);
        setFormulaCell(mcY3, 10, "IF(E15>=0.8,\"Low Risk\",IF(E15>=0.5,\"Moderate Risk\",\"High Risk\"))", s.statusFormula);

        // Row 15 (Excel row 16): Joint Probability
        Row mcJoint = sheet.createRow(r++);
        setCell(mcJoint, 0, "Joint (All 3 Objectives Met)", s.tableHeader);
        setCell(mcJoint, 1, "Y1 & Y2 & Y3", s.textData);
        setFormulaCell(mcJoint, 4, "AVERAGE(E" + excelStart + ":E" + excelEnd + ")", s.percentData);
        setFormulaCell(mcJoint, 10, "IF(E16>=0.7,\"Favorable\",IF(E16>=0.4,\"Moderate\",\"Challenging\"))", s.statusFormula);

        // Section 3: Assumptions, Risks & Predictions
        r = 18;
        createSectionHeader(sheet, r++, 10, "3. Documented Simulation Assumptions & Limitations", s);
        for (String a : assumptions) {
            Row ar = sheet.createRow(r++);
            setCell(ar, 0, "- " + a, s.textData);
            sheet.addMergedRegion(new CellRangeAddress(ar.getRowNum(), ar.getRowNum(), 0, 10));
        }

        r++;
        createSectionHeader(sheet, r++, 10, "4. Identified Risks, Deviations & Mitigations", s);
        Row rkHdr = sheet.createRow(r++);
        setCell(rkHdr, 0, "Area", s.tableHeader);
        setCell(rkHdr, 1, "Risk Description", s.tableHeader);
        setCell(rkHdr, 2, "Severity", s.tableHeader);
        setCell(rkHdr, 3, "Likelihood", s.tableHeader);
        setCell(rkHdr, 4, "Mitigation Action", s.tableHeader);
        sheet.addMergedRegion(new CellRangeAddress(rkHdr.getRowNum(), rkHdr.getRowNum(), 4, 10));
        for (RiskItem rk : risks) {
            Row rr = sheet.createRow(r++);
            setCell(rr, 0, safe(rk.getObjectiveArea()), s.labelBold);
            setCell(rr, 1, safe(rk.getRiskDescription()), s.textData);
            setCell(rr, 2, safe(rk.getSeverity()), s.textData);
            setCell(rr, 3, safe(rk.getLikelihood()), s.textData);
            setCell(rr, 4, safe(rk.getMitigationAction()), s.textData);
            sheet.addMergedRegion(new CellRangeAddress(rr.getRowNum(), rr.getRowNum(), 4, 10));
        }

        r++;
        createSectionHeader(sheet, r++, 10, "5. Performance Predictions", s);
        for (String p : predictions) {
            Row pr = sheet.createRow(r++);
            setCell(pr, 0, "- " + p, s.textData);
            sheet.addMergedRegion(new CellRangeAddress(pr.getRowNum(), pr.getRowNum(), 0, 10));
        }

        // Section 4: 5,000 Monte Carlo Trials Table
        createSectionHeader(sheet, trialsHeaderRowIdx - 1, 4, "6. 5,000 Monte Carlo Simulation Trials", s);
        Row trHdr = sheet.createRow(trialsHeaderRowIdx);
        String[] trCols = {"Trial #", "Y1: Defect Leakage (/UCP)", "Y2: Schedule Variance (%)", "Y3: Effort Variance (%)", "All 3 Met (1/0)"};
        for (int c = 0; c < trCols.length; c++) {
            setCell(trHdr, c, trCols[c], s.tableHeader);
        }

        MonteCarloResult mc = stats.getMonteCarlo();
        double[] y1 = mc.getY1Trials();
        double[] y2 = mc.getY2Trials();
        double[] y3 = mc.getY3Trials();

        for (int i = 0; i < QpmStatisticalEngine.MONTE_CARLO_TRIALS; i++) {
            int rowIdx = trialsStartRowIdx + i;
            int exRow = rowIdx + 1;
            Row tr = sheet.createRow(rowIdx);
            setNumericCell(tr, 0, i + 1, s.intData);
            setNumericCell(tr, 1, y1[i], s.decimalData);
            setNumericCell(tr, 2, y2[i], s.decimalData);
            setNumericCell(tr, 3, y3[i], s.decimalData);
            setFormulaCell(tr, 4, "IF(AND(B" + exRow + "<=0.5,C" + exRow + ">=-5,C" + exRow + "<=5,D" + exRow + ">=-5,D" + exRow + "<=5),1,0)", s.intData);
        }
    }

    // =========================================================================
    // SHEET 4: SPRINTS' HISTORICAL DATASET
    // =========================================================================

    private void buildHistoricalDatasetSheet(
            XSSFSheet sheet,
            Opportunity opportunity,
            ProjectMetricsResponse metrics,
            String sourceMetricsPath,
            StylePalette s) {

        sheet.setDisplayGridlines(true);
        for (int i = 0; i < 19; i++) {
            sheet.setColumnWidth(i, (i <= 1 ? 22 : 16) * 256);
        }

        createBanner(sheet, 0, 18,
                "Sprints' Historical Dataset (Extracted from Physical Summary Metrics Excel)", s);

        Row meta = sheet.createRow(1);
        setCell(meta, 0, "Opportunity ID:", s.labelBold);
        setNumericCell(meta, 1, opportunity.getId().doubleValue(), s.intData);
        setCell(meta, 2, "Opportunity Name:", s.labelBold);
        setCell(meta, 3, safe(opportunity.getOpportunityName()), s.textData);
        setCell(meta, 5, "Source File:", s.labelBold);
        setCell(meta, 6, sourceMetricsPath, s.textData);
        sheet.addMergedRegion(new CellRangeAddress(1, 1, 6, 12));

        Row hdr = sheet.createRow(3);
        String[] cols = {
                "Sprint #", "Task / Release",
                "Original Size (UCP)", "Actual Size (UCP)", "Size Variance (%)",
                "Planned Effort (Hrs)", "Actual Effort (Hrs)", "Effort Variance (%)",
                "Planned Duration", "Actual Duration", "Schedule Variance (%)",
                "Productivity (UCP/Hr)", "Review Eff. (%)", "Testing Eff. (%)",
                "Pre-Deliv. Defect Density", "UAT Defects", "Post-Deliv. Defect Leakage (/UCP)",
                "Overall Defect Density", "Defect Removal Eff. (%)"
        };
        for (int c = 0; c < cols.length; c++) {
            setCell(hdr, c, cols[c], s.tableHeader);
        }

        List<SprintMetricsResponse> sprints = metrics.getSprints() != null ? metrics.getSprints() : List.of();
        int startRow = 4;
        for (int i = 0; i < sprints.size(); i++) {
            SprintMetricsResponse sp = sprints.get(i);
            SummaryMetricsResponse ss = sp.getSummary();
            QualityMetricsResponse sq = sp.getQuality();
            int rowIdx = startRow + i;
            int exRow = rowIdx + 1;
            Row r = sheet.createRow(rowIdx);

            setNumericCell(r, 0, sp.getSprintNumber() != null ? sp.getSprintNumber() : (i + 1), s.intData);
            setCell(r, 1, safe(sp.getTaskName()), s.textData);
            setNullableNumeric(r, 2, ss != null ? ss.getOriginalSize() : null, s.decimalData);
            setNullableNumeric(r, 3, ss != null ? ss.getActualSize() : null, s.decimalData);
            setFormulaCell(r, 4, "IF(C" + exRow + ">0,((D" + exRow + "-C" + exRow + ")/C" + exRow + ")*100,0)", s.decimalData);
            setNullableNumeric(r, 5, ss != null ? ss.getTotalPlannedEffort() : null, s.decimalData);
            setNullableNumeric(r, 6, ss != null ? ss.getTotalActualEffort() : null, s.decimalData);
            setFormulaCell(r, 7, "IF(F" + exRow + ">0,((G" + exRow + "-F" + exRow + ")/F" + exRow + ")*100,0)", s.decimalData);
            setNullableInt(r, 8, ss != null ? ss.getPlannedDuration() : null, s.intData);
            setNullableInt(r, 9, ss != null ? ss.getActualDuration() : null, s.intData);
            setFormulaCell(r, 10, "IF(I" + exRow + ">0,((J" + exRow + "-I" + exRow + ")/I" + exRow + ")*100,0)", s.decimalData);
            setNullableNumeric(r, 11, ss != null ? ss.getActualOverallProductivity() : null, s.decimalData);
            setNullableNumeric(r, 12, ss != null ? ss.getReviewEffectiveness() : null, s.decimalData);
            setNullableNumeric(r, 13, ss != null ? ss.getTestingEffectiveness() : null, s.decimalData);
            setNullableNumeric(r, 14, sq != null ? sq.getAveragePreDeliveryDefectDensity() : null, s.decimalData);
            setNullableInt(r, 15, sq != null ? sq.getUatDefects() : null, s.intData);
            setNullableNumeric(r, 16, sq != null ? sq.getPostDeliveryDefectDensity() : null, s.decimalData);
            setNullableNumeric(r, 17, sq != null ? sq.getOverallDefectDensity() : null, s.decimalData);
            setNullableNumeric(r, 18, sq != null ? sq.getDefectRemovalEfficiency() : null, s.decimalData);
        }

        int aggRowIdx = startRow + sprints.size();
        if (!sprints.isEmpty()) {
            int firstEx = startRow + 1;
            int lastEx = aggRowIdx;
            int aggEx = aggRowIdx + 1;
            Row agg = sheet.createRow(aggRowIdx);
            setCell(agg, 0, "Sprints Aggregate", s.tableHeader);
            setCell(agg, 1, "Formula Summary", s.tableHeader);
            setFormulaCell(agg, 2, "SUM(C" + firstEx + ":C" + lastEx + ")", s.totalDecimal);
            setFormulaCell(agg, 3, "SUM(D" + firstEx + ":D" + lastEx + ")", s.totalDecimal);
            setFormulaCell(agg, 4, "IF(C" + aggEx + ">0,((D" + aggEx + "-C" + aggEx + ")/C" + aggEx + ")*100,0)", s.totalDecimal);
            setFormulaCell(agg, 5, "SUM(F" + firstEx + ":F" + lastEx + ")", s.totalDecimal);
            setFormulaCell(agg, 6, "SUM(G" + firstEx + ":G" + lastEx + ")", s.totalDecimal);
            setFormulaCell(agg, 7, "IF(F" + aggEx + ">0,((G" + aggEx + "-F" + aggEx + ")/F" + aggEx + ")*100,0)", s.totalDecimal);
            setFormulaCell(agg, 8, "SUM(I" + firstEx + ":I" + lastEx + ")", s.totalInt);
            setFormulaCell(agg, 9, "SUM(J" + firstEx + ":J" + lastEx + ")", s.totalInt);
            setFormulaCell(agg, 10, "IF(I" + aggEx + ">0,((J" + aggEx + "-I" + aggEx + ")/I" + aggEx + ")*100,0)", s.totalDecimal);
            setFormulaCell(agg, 11, "AVERAGE(L" + firstEx + ":L" + lastEx + ")", s.totalDecimal);
            setFormulaCell(agg, 12, "AVERAGE(M" + firstEx + ":M" + lastEx + ")", s.totalDecimal);
            setFormulaCell(agg, 13, "AVERAGE(N" + firstEx + ":N" + lastEx + ")", s.totalDecimal);
            setFormulaCell(agg, 14, "AVERAGE(O" + firstEx + ":O" + lastEx + ")", s.totalDecimal);
            setFormulaCell(agg, 15, "SUM(P" + firstEx + ":P" + lastEx + ")", s.totalInt);
            setFormulaCell(agg, 16, "AVERAGE(Q" + firstEx + ":Q" + lastEx + ")", s.totalDecimal);
            setFormulaCell(agg, 17, "AVERAGE(R" + firstEx + ":R" + lastEx + ")", s.totalDecimal);
            setFormulaCell(agg, 18, "AVERAGE(S" + firstEx + ":S" + lastEx + ")", s.totalDecimal);
            aggRowIdx++;
        }

        // Source Project-Level Summary Row (Total)
        if (metrics.getSummary() != null) {
            SummaryMetricsResponse ts = metrics.getSummary();
            QualityMetricsResponse tq = metrics.getQuality();
            Row projRow = sheet.createRow(aggRowIdx + 1);
            setCell(projRow, 0, "Project Total", s.subHeader);
            setCell(projRow, 1, safe(ts.getReleaseNo()), s.subHeader);
            setNullableNumeric(projRow, 2, ts.getOriginalSize(), s.decimalData);
            setNullableNumeric(projRow, 3, ts.getActualSize(), s.decimalData);
            setNullableNumeric(projRow, 4, ts.getSizeVariance(), s.decimalData);
            setNullableNumeric(projRow, 5, ts.getTotalPlannedEffort(), s.decimalData);
            setNullableNumeric(projRow, 6, ts.getTotalActualEffort(), s.decimalData);
            setNullableNumeric(projRow, 7, ts.getEffortVariance(), s.decimalData);
            setNullableInt(projRow, 8, ts.getPlannedDuration(), s.intData);
            setNullableInt(projRow, 9, ts.getActualDuration(), s.intData);
            setNullableNumeric(projRow, 10, ts.getScheduleVariance(), s.decimalData);
            setNullableNumeric(projRow, 11, ts.getActualOverallProductivity(), s.decimalData);
            setNullableNumeric(projRow, 12, ts.getReviewEffectiveness(), s.decimalData);
            setNullableNumeric(projRow, 13, ts.getTestingEffectiveness(), s.decimalData);
            setNullableNumeric(projRow, 14, tq != null ? tq.getAveragePreDeliveryDefectDensity() : null, s.decimalData);
            setNullableInt(projRow, 15, tq != null ? tq.getUatDefects() : null, s.intData);
            setNullableNumeric(projRow, 16, tq != null ? tq.getPostDeliveryDefectDensity() : null, s.decimalData);
            setNullableNumeric(projRow, 17, tq != null ? tq.getOverallDefectDensity() : null, s.decimalData);
            setNullableNumeric(projRow, 18, tq != null ? tq.getDefectRemovalEfficiency() : null, s.decimalData);
        }
    }

    // =========================================================================
    // HELPERS & STYLING
    // =========================================================================

    private void createBanner(XSSFSheet sheet, int rowIdx, int lastCol, String title, StylePalette s) {
        Row r = sheet.createRow(rowIdx);
        r.setHeightInPoints(28);
        for (int c = 0; c <= lastCol; c++) {
            Cell cell = r.createCell(c);
            cell.setCellStyle(s.banner);
            if (c == 0) {
                cell.setCellValue(title);
            }
        }
        sheet.addMergedRegion(new CellRangeAddress(rowIdx, rowIdx, 0, lastCol));
    }

    private void createSectionHeader(XSSFSheet sheet, int rowIdx, int lastCol, String title, StylePalette s) {
        Row r = sheet.createRow(rowIdx);
        r.setHeightInPoints(22);
        for (int c = 0; c <= lastCol; c++) {
            Cell cell = r.createCell(c);
            cell.setCellStyle(s.sectionHeader);
            if (c == 0) {
                cell.setCellValue(title);
            }
        }
        sheet.addMergedRegion(new CellRangeAddress(rowIdx, rowIdx, 0, lastCol));
    }

    private void setCell(Row row, int col, String value, CellStyle style) {
        Cell cell = row.createCell(col);
        cell.setCellValue(value != null ? value : "");
        cell.setCellStyle(style);
    }

    private void setNumericCell(Row row, int col, double value, CellStyle style) {
        Cell cell = row.createCell(col);
        cell.setCellValue(value);
        cell.setCellStyle(style);
    }

    private void setNullableNumeric(Row row, int col, Double value, CellStyle numStyle) {
        Cell cell = row.createCell(col);
        if (value != null && Double.isFinite(value)) {
            cell.setCellValue(value);
        }
        cell.setCellStyle(numStyle);
    }

    private void setNullableInt(Row row, int col, Integer value, CellStyle intStyle) {
        Cell cell = row.createCell(col);
        if (value != null) {
            cell.setCellValue(value);
        }
        cell.setCellStyle(intStyle);
    }

    private void setNullableDecimal(Row row, int col, Double value, CellStyle numStyle, CellStyle textStyle) {
        if (value != null && Double.isFinite(value)) {
            setNumericCell(row, col, value, numStyle);
        } else {
            setCell(row, col, "N/A", textStyle);
        }
    }

    private void setFormulaCell(Row row, int col, String formula, CellStyle style) {
        Cell cell = row.createCell(col);
        cell.setCellFormula(formula);
        cell.setCellStyle(style);
    }

    private double val(Double v, double fallback) {
        return (v != null && Double.isFinite(v)) ? v : fallback;
    }

    private String safe(String s) {
        return s != null ? s : "";
    }

    private static class StylePalette {
        final CellStyle banner;
        final CellStyle sectionHeader;
        final CellStyle subHeader;
        final CellStyle tableHeader;
        final CellStyle labelBold;
        final CellStyle textData;
        final CellStyle decimalData;
        final CellStyle intData;
        final CellStyle percentData;
        final CellStyle inputCell;
        final CellStyle statusFormula;
        final CellStyle statusFail;
        final CellStyle totalDecimal;
        final CellStyle totalInt;

        StylePalette(XSSFWorkbook wb) {
            DataFormat df = wb.createDataFormat();

            banner = createBase(wb, "1F4E78", true, 14, IndexedColors.WHITE.getIndex(), HorizontalAlignment.LEFT);
            sectionHeader = createBase(wb, "D9E1F2", true, 11, IndexedColors.BLACK.getIndex(), HorizontalAlignment.LEFT);
            subHeader = createBase(wb, "EDEDED", true, 10, IndexedColors.BLACK.getIndex(), HorizontalAlignment.LEFT);
            tableHeader = createBase(wb, "2F5597", true, 10, IndexedColors.WHITE.getIndex(), HorizontalAlignment.CENTER);
            tableHeader.setWrapText(true);

            labelBold = createBase(wb, "F9FAFB", true, 10, IndexedColors.BLACK.getIndex(), HorizontalAlignment.LEFT);
            textData = createBase(wb, "FFFFFF", false, 10, IndexedColors.BLACK.getIndex(), HorizontalAlignment.LEFT);
            textData.setWrapText(true);

            decimalData = createBase(wb, "FFFFFF", false, 10, IndexedColors.BLACK.getIndex(), HorizontalAlignment.RIGHT);
            decimalData.setDataFormat(df.getFormat("0.00"));

            intData = createBase(wb, "FFFFFF", false, 10, IndexedColors.BLACK.getIndex(), HorizontalAlignment.RIGHT);
            intData.setDataFormat(df.getFormat("0"));

            percentData = createBase(wb, "FFFFFF", false, 10, IndexedColors.BLACK.getIndex(), HorizontalAlignment.RIGHT);
            percentData.setDataFormat(df.getFormat("0.00%"));

            inputCell = createBase(wb, "E8F4FD", true, 10, IndexedColors.DARK_BLUE.getIndex(), HorizontalAlignment.RIGHT);
            inputCell.setDataFormat(df.getFormat("0.00"));

            statusFormula = createBase(wb, "FFF2CC", true, 10, IndexedColors.BLACK.getIndex(), HorizontalAlignment.CENTER);
            statusFail = createBase(wb, "FCE4D6", true, 10, IndexedColors.DARK_RED.getIndex(), HorizontalAlignment.LEFT);

            totalDecimal = createBase(wb, "E9EDF4", true, 10, IndexedColors.BLACK.getIndex(), HorizontalAlignment.RIGHT);
            totalDecimal.setDataFormat(df.getFormat("0.00"));

            totalInt = createBase(wb, "E9EDF4", true, 10, IndexedColors.BLACK.getIndex(), HorizontalAlignment.RIGHT);
            totalInt.setDataFormat(df.getFormat("0"));
        }

        private CellStyle createBase(
                XSSFWorkbook wb,
                String hexBg,
                boolean bold,
                int fontSize,
                short fontColor,
                HorizontalAlignment align) {

            CellStyle style = wb.createCellStyle();
            byte[] rgb = new byte[]{
                    (byte) Integer.parseInt(hexBg.substring(0, 2), 16),
                    (byte) Integer.parseInt(hexBg.substring(2, 4), 16),
                    (byte) Integer.parseInt(hexBg.substring(4, 6), 16)
            };
            style.setFillForegroundColor(new XSSFColor(rgb, null));
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            Font font = wb.createFont();
            font.setFontName("Calibri");
            font.setBold(bold);
            font.setFontHeightInPoints((short) fontSize);
            font.setColor(fontColor);
            style.setFont(font);

            style.setAlignment(align);
            style.setVerticalAlignment(VerticalAlignment.CENTER);
            style.setBorderTop(BorderStyle.THIN);
            style.setBorderBottom(BorderStyle.THIN);
            style.setBorderLeft(BorderStyle.THIN);
            style.setBorderRight(BorderStyle.THIN);
            return style;
        }
    }
}
