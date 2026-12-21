package com.projectestimation.backend.sdd.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.projectestimation.backend.sdd.model.Sdd;

public interface SddRepository extends JpaRepository<Sdd, Long> {

    @Query("SELECT s FROM Sdd s WHERE s.opportunity.id = :opportunityId AND (s.recordStatus = 'ACTIVE' OR s.recordStatus IS NULL) ORDER BY s.id DESC LIMIT 1")
    Optional<Sdd> findByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT s FROM Sdd s WHERE s.opportunity.id = :opportunityId AND (s.recordStatus = 'ACTIVE' OR s.recordStatus IS NULL) ORDER BY s.id DESC")
    List<Sdd> findAllActiveByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT s FROM Sdd s WHERE s.opportunity.id = :opportunityId ORDER BY COALESCE(s.versionNumber, 1) DESC, s.id DESC")
    List<Sdd> findHistoryByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT COUNT(s) > 0 FROM Sdd s WHERE s.opportunity.id = :opportunityId AND (s.recordStatus = 'ACTIVE' OR s.recordStatus IS NULL)")
    boolean existsByOpportunityId(@Param("opportunityId") Long opportunityId);
}