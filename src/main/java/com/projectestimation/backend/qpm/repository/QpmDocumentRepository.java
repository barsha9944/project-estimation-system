package com.projectestimation.backend.qpm.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.projectestimation.backend.qpm.model.QpmDocument;

public interface QpmDocumentRepository extends JpaRepository<QpmDocument, Long> {

    Optional<QpmDocument> findByOpportunityId(Long opportunityId);
}
