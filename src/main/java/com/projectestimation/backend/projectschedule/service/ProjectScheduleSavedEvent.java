package com.projectestimation.backend.projectschedule.service;

import java.time.LocalDate;
import java.util.Set;

public record ProjectScheduleSavedEvent(
        Long opportunityId,
        Set<Integer> affectedPsrVersions,
        boolean regenerateMoms,
        LocalDate projectStartDate,
        LocalDate projectEndDate
) {
    public ProjectScheduleSavedEvent(Long opportunityId, Set<Integer> affectedPsrVersions) {
        this(opportunityId, affectedPsrVersions, false, null, null);
    }
}
