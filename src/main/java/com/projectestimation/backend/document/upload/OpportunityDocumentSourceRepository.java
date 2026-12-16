package com.projectestimation.backend.document.upload;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OpportunityDocumentSourceRepository extends JpaRepository<OpportunityDocumentSource, Long> {

    Optional<OpportunityDocumentSource> findByOpportunityIdAndModuleName(Long opportunityId, String moduleName);
}
