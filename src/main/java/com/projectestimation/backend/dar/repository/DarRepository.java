package com.projectestimation.backend.dar.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.projectestimation.backend.dar.model.Dar;

public interface DarRepository extends JpaRepository<Dar, Long> {

    @Query("SELECT d FROM Dar d WHERE d.opportunityId = :opportunityId AND (d.recordStatus = 'ACTIVE' OR d.recordStatus IS NULL) ORDER BY d.id DESC LIMIT 1")
    Optional<Dar> findByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT d FROM Dar d WHERE d.opportunityId = :opportunityId AND (d.recordStatus = 'ACTIVE' OR d.recordStatus IS NULL) ORDER BY d.id DESC")
    List<Dar> findAllActiveByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT d FROM Dar d WHERE d.opportunityId = :opportunityId ORDER BY COALESCE(d.versionNumber, 1) DESC, d.id DESC")
    List<Dar> findHistoryByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT COUNT(d) > 0 FROM Dar d WHERE d.opportunityId = :opportunityId AND (d.recordStatus = 'ACTIVE' OR d.recordStatus IS NULL)")
    boolean existsByOpportunityId(@Param("opportunityId") Long opportunityId);
}