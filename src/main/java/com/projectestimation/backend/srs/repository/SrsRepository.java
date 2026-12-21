package com.projectestimation.backend.srs.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.projectestimation.backend.srs.model.Srs;

@Repository
public interface SrsRepository extends JpaRepository<Srs, Long> {

    @Query("SELECT s FROM Srs s WHERE s.opportunity.id = :opportunityId AND (s.recordStatus = 'ACTIVE' OR s.recordStatus IS NULL) ORDER BY s.id DESC LIMIT 1")
    Optional<Srs> findByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT s FROM Srs s WHERE s.opportunity.id = :opportunityId AND (s.recordStatus = 'ACTIVE' OR s.recordStatus IS NULL) ORDER BY s.id DESC")
    List<Srs> findAllActiveByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT s FROM Srs s WHERE s.opportunity.id = :opportunityId ORDER BY COALESCE(s.versionNumber, 1) DESC, s.id DESC")
    List<Srs> findHistoryByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT COUNT(s) > 0 FROM Srs s WHERE s.opportunity.id = :opportunityId AND (s.recordStatus = 'ACTIVE' OR s.recordStatus IS NULL)")
    boolean existsByOpportunityId(@Param("opportunityId") Long opportunityId);
}