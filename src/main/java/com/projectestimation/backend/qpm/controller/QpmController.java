package com.projectestimation.backend.qpm.controller;

import java.io.IOException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.projectestimation.backend.common.response.ApiResponse;
import com.projectestimation.backend.qpm.dto.QpmGenerationResponse;
import com.projectestimation.backend.qpm.service.QpmService;

@RestController
@RequestMapping("/api/v1/opportunities/{opportunityId}/qpm")
public class QpmController {

    private final QpmService qpmService;

    public QpmController(QpmService qpmService) {
        this.qpmService = qpmService;
    }

    @PostMapping("/generate")
    public ResponseEntity<ApiResponse<QpmGenerationResponse>> generateQpm(
            @PathVariable Long opportunityId,
            @RequestParam Integer startSprint,
            @RequestParam Integer endSprint) {

        QpmGenerationResponse response =
                qpmService.generateQpm(opportunityId, startSprint, endSprint);

        return ResponseEntity.ok(
                ApiResponse.success("QPM workbook generated successfully", response));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<QpmGenerationResponse>> getQpmStatus(
            @PathVariable Long opportunityId) {

        QpmGenerationResponse response = qpmService.getQpmStatus(opportunityId);
        return ResponseEntity.ok(
                ApiResponse.success("QPM status retrieved successfully", response));
    }

    @GetMapping("/download")
    public ResponseEntity<byte[]> downloadQpm(
            @PathVariable Long opportunityId) throws IOException {

        byte[] excelBytes = qpmService.downloadQpm(opportunityId);
        String fileName = qpmService.getQpmFileName(opportunityId);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(excelBytes);
    }
}
