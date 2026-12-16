package com.projectestimation.backend.document.upload;

import java.time.LocalDateTime;

public record CurrentDocumentInfoDto(
        Long opportunityId,
        String module,
        Long recordId,
        boolean singleDocumentModule,
        boolean uploadedCurrent,
        boolean hasFile,
        String fileName,
        String relativePath,
        String fileExtension,
        String fileHash,
        LocalDateTime lastModified
) {}
