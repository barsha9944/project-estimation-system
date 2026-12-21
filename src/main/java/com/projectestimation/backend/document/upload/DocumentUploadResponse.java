package com.projectestimation.backend.document.upload;

import java.time.LocalDateTime;

public record DocumentUploadResponse(
        Long recordId,
        Long opportunityId,
        String module,
        String operation,
        boolean singleDocumentModule,
        String originalFileName,
        String storedFileName,
        String relativePath,
        String filePath,
        String backupFilePath,
        String fileExtension,
        Long fileSize,
        String fileHash,
        LocalDateTime uploadedAt,
        String message
) {}

