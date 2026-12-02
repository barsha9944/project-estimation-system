package com.projectestimation.backend.teamorganization.excel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import org.apache.poi.hssf.usermodel.HSSFCell;
import org.apache.poi.hssf.usermodel.HSSFCellStyle;
import org.apache.poi.hssf.usermodel.HSSFRow;
import org.apache.poi.hssf.usermodel.HSSFSheet;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.model.ProjectTeam;
import com.projectestimation.backend.projectschedule.model.ProjectSchedule;

/**
 * Populates ONLY the Phase-I worksheet of the Project Team Organization .xls template
 * using Apache POI HSSF while preserving all original layout, styles, borders,
 * merged regions, column widths, and date formatting.
 */
@Service
public class ProjectTeamOrganizationExcelService {

    public static final String TEMPLATE_CLASSPATH = "teamorganization/Project Team Organization.xls";
    public static final String PHASE_I_SHEET = "Phase-I";

    private static final int DEV_TEAM_START_ROW = 9;
    private static final int DEV_TEAM_TEMPLATE_ROWS = 4;
    private static final int DEV_TEAM_STYLE_ROW = 11; // Developer row style

    private static final int REQM_ROW_1 = 17;
    private static final int REQM_ROW_2 = 18;

    private static final int DAR_ROW_1 = 23;
    private static final int DAR_ROW_2 = 24;
    private static final int DAR_ROW_3 = 25;

    private static final int AUDIT_ROW_1 = 31;
    private static final int AUDIT_ROW_2 = 32;

    private static final int INFRA_ROW_1 = 37;
    private static final int INFRA_ROW_2 = 38;

    private static final String AUDIT_LEAD_NAME = "Ujjwal Sinha";
    private static final String AUDIT_MEMBER_NAME = "Snehasish Roy";
    private static final String INFRA_ADMIN_NAME = "Debabrata Roy";

    public byte[] generatePhaseOneWorkbook(
            Opportunity opportunity,
            ProjectTeam projectTeam,
            ProjectSchedule projectSchedule
    ) throws IOException {
        ClassPathResource resource = new ClassPathResource(TEMPLATE_CLASSPATH);
        if (!resource.exists()) {
            throw new IllegalStateException("Project Team Organization template not found at classpath: " + TEMPLATE_CLASSPATH);
        }

        try (InputStream is = resource.getInputStream();
             HSSFWorkbook workbook = new HSSFWorkbook(is);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            // Generate Phase-I only: remove Phase-II and Phase-III sheets
            for (int i = workbook.getNumberOfSheets() - 1; i >= 0; i--) {
                if (!PHASE_I_SHEET.equalsIgnoreCase(workbook.getSheetName(i))) {
                    workbook.removeSheetAt(i);
                }
            }

            HSSFSheet sheet = workbook.getSheet(PHASE_I_SHEET);
            if (sheet == null) {
                throw new IllegalStateException("Worksheet '" + PHASE_I_SHEET + "' not found in template.");
            }

            LocalDate startDate = projectSchedule.getProjectStartDate();
            LocalDate endDate = projectSchedule.getProjectEndDate();

            // Header metadata (preserving existing cell styles)
            setStringPreservingStyle(sheet, 0, 0,
                    "Project Team Organisation as on " + LocalDate.now()
                            .format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)));
            setStringPreservingStyle(sheet, 3, 0,
                    "Project Name: " + safeText(opportunity.getOpportunityName()) + " Phase-I");
            setStringPreservingStyle(sheet, 4, 0,
                    "Project Code: OPP-" + opportunity.getId());
            setStringPreservingStyle(sheet, 5, 0,
                    "Customer: " + safeText(opportunity.getClientName()));

            // A. Development & Testing Team (dynamic rows from ProjectTeam)
            List<TeamRowData> devRows = buildDevelopmentTeamRows(projectTeam);
            int shift = devRows.size() - DEV_TEAM_TEMPLATE_ROWS;
            if (shift > 0) {
                HSSFRow styleTemplateRow = sheet.getRow(DEV_TEAM_STYLE_ROW);
                sheet.shiftRows(13, sheet.getLastRowNum(), shift, true, false);
                for (int r = DEV_TEAM_START_ROW + DEV_TEAM_TEMPLATE_ROWS; r < DEV_TEAM_START_ROW + devRows.size(); r++) {
                    HSSFRow newRow = sheet.createRow(r);
                    copyRowStyles(styleTemplateRow, newRow, 6);
                }
            }

            for (int i = 0; i < devRows.size(); i++) {
                TeamRowData data = devRows.get(i);
                int rowIdx = DEV_TEAM_START_ROW + i;
                setNumericPreservingStyle(sheet, rowIdx, 0, i + 1);
                setStringPreservingStyle(sheet, rowIdx, 1, data.resourceName());
                setStringPreservingStyle(sheet, rowIdx, 2, data.role());
                setDatePreservingStyle(sheet, rowIdx, 3, startDate);
                setDatePreservingStyle(sheet, rowIdx, 4, endDate);
                setStringPreservingStyle(sheet, rowIdx, 5, data.responsibility());
            }

            if (shift < 0) {
                for (int r = DEV_TEAM_START_ROW + devRows.size(); r < DEV_TEAM_START_ROW + DEV_TEAM_TEMPLATE_ROWS; r++) {
                    clearRowValues(sheet, r, 6);
                }
            }

            int offset = Math.max(0, shift);

            // B. REQM Team (Team Lead from ProjectTeam)
            String teamLead = safeText(projectTeam.getTeamLead());
            populateTimedRow(sheet, REQM_ROW_1 + offset, 1, teamLead, "Project Lead",
                    startDate, endDate, "Project Management");
            populateTimedRow(sheet, REQM_ROW_2 + offset, 2, teamLead, "Project Lead",
                    startDate, endDate, "MRC");

            // C. DAR Team (Project Manager from ProjectTeam, no date columns)
            String projectManager = safeText(projectTeam.getProjectManager());
            populateUntimedRow(sheet, DAR_ROW_1 + offset, 1, projectManager, "PM", "DAR Decision");
            populateUntimedRow(sheet, DAR_ROW_2 + offset, 2, projectManager, "PM", "Technical Evaluation");
            clearRowValues(sheet, DAR_ROW_3 + offset, 4);

            // D. Audit/Review Team (hardcoded Ujjwal Sinha & Snehasish Roy)
            populateTimedRow(sheet, AUDIT_ROW_1 + offset, 1, AUDIT_LEAD_NAME, "QAG Head",
                    startDate, endDate, "Review");
            populateTimedRow(sheet, AUDIT_ROW_2 + offset, 2, AUDIT_MEMBER_NAME, "QAG Member",
                    startDate, endDate, "Audit");

            // E. Beas Infra-support Team (hardcoded Debabrata Roy, no date columns)
            populateUntimedRow(sheet, INFRA_ROW_1 + offset, 1, INFRA_ADMIN_NAME, "System Admin", "System Admin");
            clearRowValues(sheet, INFRA_ROW_2 + offset, 4);

            workbook.setActiveSheet(0);
            sheet.setSelected(true);

            workbook.write(out);
            return out.toByteArray();
        }
    }

    private List<TeamRowData> buildDevelopmentTeamRows(ProjectTeam team) {
        List<TeamRowData> rows = new ArrayList<>();
        if (hasText(team.getProjectManager())) {
            rows.add(new TeamRowData(team.getProjectManager().trim(), "PM", "Project Management"));
        }
        if (hasText(team.getTeamLead())) {
            rows.add(new TeamRowData(team.getTeamLead().trim(), "Project Lead", "Server side developer"));
        }
        if (team.getDevelopers() != null) {
            for (String dev : team.getDevelopers()) {
                if (hasText(dev)) {
                    rows.add(new TeamRowData(dev.trim(), "Developer", "Server side developer"));
                }
            }
        }
        if (hasText(team.getDatabaseDevelopers())) {
            rows.add(new TeamRowData(team.getDatabaseDevelopers().trim(), "Database Developer", "Server side developer"));
        }
        if (hasText(team.getTester())) {
            rows.add(new TeamRowData(team.getTester().trim(), "Tester", "System and integration testing"));
        }
        return rows;
    }

    private void populateTimedRow(
            HSSFSheet sheet,
            int rowIdx,
            int srNo,
            String resourceName,
            String role,
            LocalDate fromDate,
            LocalDate toDate,
            String responsibility
    ) {
        setNumericPreservingStyle(sheet, rowIdx, 0, srNo);
        setStringPreservingStyle(sheet, rowIdx, 1, resourceName);
        setStringPreservingStyle(sheet, rowIdx, 2, role);
        setDatePreservingStyle(sheet, rowIdx, 3, fromDate);
        setDatePreservingStyle(sheet, rowIdx, 4, toDate);
        setStringPreservingStyle(sheet, rowIdx, 5, responsibility);
    }

    private void populateUntimedRow(
            HSSFSheet sheet,
            int rowIdx,
            int srNo,
            String resourceName,
            String role,
            String responsibility
    ) {
        setNumericPreservingStyle(sheet, rowIdx, 0, srNo);
        setStringPreservingStyle(sheet, rowIdx, 1, resourceName);
        setStringPreservingStyle(sheet, rowIdx, 2, role);
        setStringPreservingStyle(sheet, rowIdx, 3, responsibility);
    }

    private void copyRowStyles(HSSFRow sourceRow, HSSFRow targetRow, int colCount) {
        if (sourceRow == null || targetRow == null) return;
        targetRow.setHeight(sourceRow.getHeight());
        for (int c = 0; c < colCount; c++) {
            HSSFCell srcCell = sourceRow.getCell(c);
            HSSFCell dstCell = targetRow.createCell(c);
            if (srcCell != null && srcCell.getCellStyle() != null) {
                dstCell.setCellStyle(srcCell.getCellStyle());
            }
        }
    }

    private void clearRowValues(HSSFSheet sheet, int rowIdx, int colCount) {
        HSSFRow row = sheet.getRow(rowIdx);
        if (row == null) return;
        for (int c = 0; c < colCount; c++) {
            HSSFCell cell = row.getCell(c);
            if (cell != null) {
                cell.setBlank();
            }
        }
    }

    private void setStringPreservingStyle(HSSFSheet sheet, int rowIdx, int colIdx, String value) {
        HSSFRow row = getOrCreateRow(sheet, rowIdx);
        HSSFCell cell = getOrCreateCell(row, colIdx);
        HSSFCellStyle style = cell.getCellStyle();
        cell.setCellValue(value != null ? value : "");
        if (style != null) {
            cell.setCellStyle(style);
        }
    }

    private void setNumericPreservingStyle(HSSFSheet sheet, int rowIdx, int colIdx, double value) {
        HSSFRow row = getOrCreateRow(sheet, rowIdx);
        HSSFCell cell = getOrCreateCell(row, colIdx);
        HSSFCellStyle style = cell.getCellStyle();
        cell.setCellValue(value);
        if (style != null) {
            cell.setCellStyle(style);
        }
    }

    private void setDatePreservingStyle(HSSFSheet sheet, int rowIdx, int colIdx, LocalDate localDate) {
        HSSFRow row = getOrCreateRow(sheet, rowIdx);
        HSSFCell cell = getOrCreateCell(row, colIdx);
        HSSFCellStyle style = cell.getCellStyle();
        if (localDate != null) {
            Date date = Date.from(localDate.atStartOfDay(ZoneId.systemDefault()).toInstant());
            cell.setCellValue(date);
        } else {
            cell.setBlank();
        }
        if (style != null) {
            cell.setCellStyle(style);
        }
    }

    private HSSFRow getOrCreateRow(HSSFSheet sheet, int rowIdx) {
        HSSFRow row = sheet.getRow(rowIdx);
        return row != null ? row : sheet.createRow(rowIdx);
    }

    private HSSFCell getOrCreateCell(HSSFRow row, int colIdx) {
        HSSFCell cell = row.getCell(colIdx);
        return cell != null ? cell : row.createCell(colIdx);
    }

    private boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private String safeText(String s) {
        return s != null ? s.trim() : "";
    }

    private record TeamRowData(String resourceName, String role, String responsibility) {}
}
