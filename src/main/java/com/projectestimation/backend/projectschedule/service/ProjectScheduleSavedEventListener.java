package com.projectestimation.backend.projectschedule.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.projectestimation.backend.mom.dto.MomGenerateRequest;
import com.projectestimation.backend.mom.service.MomService;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class ProjectScheduleSavedEventListener {

    private final MomService momService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handle(ProjectScheduleSavedEvent event) {
        if (event.regenerateMoms()
                && event.projectStartDate() != null
                && event.projectEndDate() != null) {
            try {
                momService.generateAllMoms(
                        event.opportunityId(),
                        new MomGenerateRequest(event.projectStartDate(), event.projectEndDate())
                );
            } catch (Exception ex) {
                System.err.println("Error regenerating MOMs for opportunity " + event.opportunityId() + ": " + ex.getMessage());
            }
        }
    }
}