package com.projectestimation.backend.document.upload;

import java.time.LocalDateTime;

public record ReviewVersionHistoryDto(
        Long recordId,
        Long opportunityId,
        String module,
        String reviewType,
        Integer versionNumber,
        String recordStatus,
        Long documentRecordId,
        Integer documentVersion,
        String fileName,
        String relativePath,
        LocalDateTime lastModified,
        boolean active
) {}
