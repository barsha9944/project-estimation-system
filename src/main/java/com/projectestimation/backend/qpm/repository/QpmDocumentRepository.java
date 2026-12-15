package com.projectestimation.backend.qpm.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.projectestimation.backend.qpm.model.QpmDocument;
import com.projectestimation.backend.qpm.model.QpmStatus;

public interface QpmDocumentRepository extends JpaRepository<QpmDocument, Long> {

    List<QpmDocument> findByOpportunityIdOrderByGeneratedAtDescIdDesc(Long opportunityId);

    Optional<QpmDocument> findTopByOpportunityIdOrderByGeneratedAtDescIdDesc(Long opportunityId);

    Optional<QpmDocument> findTopByOpportunityIdAndStatusOrderByGeneratedAtDescIdDesc(
            Long opportunityId, QpmStatus status);

    Optional<QpmDocument> findByIdAndOpportunityId(Long id, Long opportunityId);

    @Query("SELECT COALESCE(MAX(q.documentSequence), 0) FROM QpmDocument q WHERE q.opportunity.id = :opportunityId")
    Integer findMaxDocumentSequenceByOpportunityId(@Param("opportunityId") Long opportunityId);
}
