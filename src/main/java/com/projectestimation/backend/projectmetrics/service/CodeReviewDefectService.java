
package com.projectestimation.backend.projectmetrics.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Service;

import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;

@Service
public class CodeReviewDefectService {

    private final OpportunityDocumentStorageService documentStorageService;

    public CodeReviewDefectService(
            OpportunityDocumentStorageService documentStorageService) {
        this.documentStorageService = documentStorageService;
    }

    /**
     * Reads the Code Review workbook.
     * Each worksheet represents one coding sprint.
     * Each non-empty ID below the ID header counts as one defect.
     */
    public List<Integer> getSprintDefectCounts(Long opportunityId) {

        try {
            Path codeFolder = documentStorageService.getDocumentFolder(
                    opportunityId, "Code");

            List<Path> excelFiles;

            try (Stream<Path> files = Files.list(codeFolder)) {
                excelFiles = files
                        .filter(Files::isRegularFile)
                        .filter(this::isExcelFile)
                        .toList();
            }

            if (excelFiles.isEmpty()) {
                return List.of();
            }

            if (excelFiles.size() > 1) {
                throw new IllegalStateException(
                        "Multiple Excel files found in Code folder for opportunity "
                                + opportunityId);
            }

            return readWorkbook(excelFiles.get(0));

        } catch (IOException e) {
            throw new IllegalStateException(
                    "Unable to read Code Review Excel file for opportunity "
                            + opportunityId, e);
        }
    }

    private List<Integer> readWorkbook(Path filePath) throws IOException {

        List<Integer> sprintCounts = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();

        try (InputStream input = Files.newInputStream(filePath);
             Workbook workbook = WorkbookFactory.create(input)) {

            for (int i = 0; i < workbook.getNumberOfSheets(); i++) {

                Sheet sheet = workbook.getSheetAt(i);

                int defectCount = countSerialNumbers(sheet, formatter);

                sprintCounts.add(defectCount);
            }
        }

        return sprintCounts;
    }

    private int countSerialNumbers(
            Sheet sheet,
            DataFormatter formatter) {

        int headerRowIndex = -1;
        int idColumnIndex = -1;

        // Find the ID header within the first 30 rows.
        int rowsToInspect = Math.min(sheet.getLastRowNum() + 1, 30);

        for (int rowIndex = 0; rowIndex < rowsToInspect; rowIndex++) {

            Row row = sheet.getRow(rowIndex);

            if (row == null) {
                continue;
            }

            for (Cell cell : row) {

                String value = formatter.formatCellValue(cell).trim();

                if ("ID".equalsIgnoreCase(value)) {
                    headerRowIndex = rowIndex;
                    idColumnIndex = cell.getColumnIndex();
                    break;
                }
            }

            if (idColumnIndex >= 0) {
                break;
            }
        }

        if (idColumnIndex < 0) {
            return 0;
        }

        int count = 0;

        // Count every non-empty serial number below the ID header.
        for (int rowIndex = headerRowIndex + 1;
                rowIndex <= sheet.getLastRowNum();
                rowIndex++) {

            Row row = sheet.getRow(rowIndex);

            if (row == null) {
                continue;
            }

            Cell idCell = row.getCell(
                    idColumnIndex,
                    Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);

            if (idCell != null
                    && !formatter.formatCellValue(idCell).trim().isEmpty()) {
                count++;
            }
        }

        return count;
    }

    private boolean isExcelFile(Path path) {

        String fileName = path.getFileName()
                .toString()
                .toLowerCase(Locale.ROOT);

        return fileName.endsWith(".xls")
                || fileName.endsWith(".xlsx");
    }
}
