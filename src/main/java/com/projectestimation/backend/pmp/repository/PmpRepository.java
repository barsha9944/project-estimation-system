package com.projectestimation.backend.pmp.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.projectestimation.backend.pmp.model.Pmp;

public interface PmpRepository extends JpaRepository<Pmp, Long> {

    @Query("SELECT p FROM Pmp p WHERE p.opportunity.id = :opportunityId AND (p.recordStatus = 'ACTIVE' OR p.recordStatus IS NULL) ORDER BY p.id DESC LIMIT 1")
    Optional<Pmp> findByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT p FROM Pmp p WHERE p.opportunity.id = :opportunityId AND (p.recordStatus = 'ACTIVE' OR p.recordStatus IS NULL) ORDER BY p.id DESC")
    List<Pmp> findAllActiveByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT p FROM Pmp p WHERE p.opportunity.id = :opportunityId ORDER BY COALESCE(p.versionNumber, 1) DESC, p.id DESC")
    List<Pmp> findHistoryByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT COUNT(p) > 0 FROM Pmp p WHERE p.opportunity.id = :opportunityId AND (p.recordStatus = 'ACTIVE' OR p.recordStatus IS NULL)")
    boolean existsByOpportunityId(@Param("opportunityId") Long opportunityId);

}