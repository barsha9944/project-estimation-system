package com.projectestimation.backend.document.upload;

import java.time.LocalDateTime;

public record DocumentVersionHistoryDto(
        Long recordId,
        Long opportunityId,
        String module,
        Integer versionNumber,
        String recordStatus,
        String fileName,
        String relativePath,
        String fileHash,
        LocalDateTime lastModified,
        boolean active
) {}
