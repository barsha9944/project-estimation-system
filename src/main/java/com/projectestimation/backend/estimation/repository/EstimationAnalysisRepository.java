package com.projectestimation.backend.estimation.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.projectestimation.backend.estimation.model.EstimationAnalysis;

@Repository
public interface EstimationAnalysisRepository
        extends JpaRepository<EstimationAnalysis, Long> {

    @Query("SELECT e FROM EstimationAnalysis e WHERE e.opportunity.id = :opportunityId AND (e.recordStatus = 'ACTIVE' OR e.recordStatus IS NULL) ORDER BY e.id DESC LIMIT 1")
    Optional<EstimationAnalysis> findByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT e FROM EstimationAnalysis e WHERE e.opportunity.id = :opportunityId AND (e.recordStatus = 'ACTIVE' OR e.recordStatus IS NULL) ORDER BY e.id DESC")
    List<EstimationAnalysis> findAllActiveByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT e FROM EstimationAnalysis e WHERE e.opportunity.id = :opportunityId ORDER BY COALESCE(e.versionNumber, 1) DESC, e.id DESC")
    List<EstimationAnalysis> findHistoryByOpportunityId(@Param("opportunityId") Long opportunityId);
}
