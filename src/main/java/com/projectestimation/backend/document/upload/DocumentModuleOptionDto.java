package com.projectestimation.backend.document.upload;

import java.util.Set;

public record DocumentModuleOptionDto(
        String module,
        String displayName,
        String relativeFolder,
        String multiplicity,
        boolean singleDocument,
        Set<String> allowedExtensions,
        String behaviorDescription
) {}

