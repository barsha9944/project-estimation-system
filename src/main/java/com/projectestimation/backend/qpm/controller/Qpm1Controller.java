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
import com.projectestimation.backend.qpm.service.Qpm1Service;

/** Separate endpoints for the independent OPM1 -> QPM1 workflow. */
@RestController
@RequestMapping("/api/v1/opportunities/{opportunityId}/qpm1")
public class Qpm1Controller {

    private final Qpm1Service qpm1Service;

    public Qpm1Controller(Qpm1Service qpm1Service) {
        this.qpm1Service = qpm1Service;
    }

    @PostMapping("/generate")
    public ResponseEntity<ApiResponse<QpmGenerationResponse>> generateQpm1(
            @PathVariable Long opportunityId,
            @RequestParam Integer startSprint,
            @RequestParam Integer endSprint) {

        QpmGenerationResponse response = qpm1Service.generateQpm1(
                opportunityId, startSprint, endSprint);

        return ResponseEntity.ok(
                ApiResponse.success("QPM1 workbook generated successfully", response));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<QpmGenerationResponse>> getQpm1Status(
            @PathVariable Long opportunityId) {

        QpmGenerationResponse response = qpm1Service.getQpm1Status(opportunityId);
        return ResponseEntity.ok(
                ApiResponse.success("QPM1 status retrieved successfully", response));
    }

    @GetMapping("/download")
    public ResponseEntity<byte[]> downloadQpm1(
            @PathVariable Long opportunityId) throws IOException {

        byte[] excelBytes = qpm1Service.downloadQpm1(opportunityId);
        String fileName = qpm1Service.getQpm1FileName(opportunityId);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + fileName + "\"")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(excelBytes);
    }
}
