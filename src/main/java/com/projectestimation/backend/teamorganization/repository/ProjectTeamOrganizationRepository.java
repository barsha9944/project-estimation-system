package com.projectestimation.backend.teamorganization.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.projectestimation.backend.teamorganization.entity.ProjectTeamOrganization;

public interface ProjectTeamOrganizationRepository extends JpaRepository<ProjectTeamOrganization, Long> {

    Optional<ProjectTeamOrganization> findByOpportunityId(Long opportunityId);

    boolean existsByOpportunityId(Long opportunityId);
}
