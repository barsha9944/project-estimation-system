package com.projectestimation.backend.teamorganization.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.projectestimation.backend.teamorganization.entity.ProjectTeamOrganization;

public interface ProjectTeamOrganizationRepository extends JpaRepository<ProjectTeamOrganization, Long> {

    @Query("SELECT t FROM ProjectTeamOrganization t WHERE t.opportunityId = :opportunityId AND (t.recordStatus = 'ACTIVE' OR t.recordStatus IS NULL) ORDER BY t.id DESC LIMIT 1")
    Optional<ProjectTeamOrganization> findByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT t FROM ProjectTeamOrganization t WHERE t.opportunityId = :opportunityId AND (t.recordStatus = 'ACTIVE' OR t.recordStatus IS NULL) ORDER BY t.id DESC")
    List<ProjectTeamOrganization> findAllActiveByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT t FROM ProjectTeamOrganization t WHERE t.opportunityId = :opportunityId ORDER BY COALESCE(t.versionNumber, 1) DESC, t.id DESC")
    List<ProjectTeamOrganization> findHistoryByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT COUNT(t) > 0 FROM ProjectTeamOrganization t WHERE t.opportunityId = :opportunityId AND (t.recordStatus = 'ACTIVE' OR t.recordStatus IS NULL)")
    boolean existsByOpportunityId(@Param("opportunityId") Long opportunityId);
}
