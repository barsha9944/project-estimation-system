package com.projectestimation.backend.projectschedule.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.projectestimation.backend.projectschedule.model.ProjectSchedule;

public interface ProjectScheduleRepository
        extends JpaRepository<ProjectSchedule, Long> {

    @Query("SELECT ps FROM ProjectSchedule ps WHERE ps.opportunity.id = :opportunityId AND (ps.recordStatus = 'ACTIVE' OR ps.recordStatus IS NULL) ORDER BY ps.id DESC LIMIT 1")
    Optional<ProjectSchedule> findByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT ps FROM ProjectSchedule ps WHERE ps.opportunity.id = :opportunityId AND (ps.recordStatus = 'ACTIVE' OR ps.recordStatus IS NULL) ORDER BY ps.id DESC")
    List<ProjectSchedule> findAllActiveByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT ps FROM ProjectSchedule ps WHERE ps.opportunity.id = :opportunityId ORDER BY COALESCE(ps.versionNumber, 1) DESC, ps.id DESC")
    List<ProjectSchedule> findHistoryByOpportunityId(@Param("opportunityId") Long opportunityId);
    
    @Query("""
    	    SELECT DISTINCT ps
    	    FROM ProjectSchedule ps
    	    LEFT JOIN FETCH ps.tasks
    	    WHERE ps.opportunity.id = :opportunityId
    	      AND (ps.recordStatus = 'ACTIVE' OR ps.recordStatus IS NULL)
    	""")
    	Optional<ProjectSchedule> findByOpportunityIdWithTasks(
    	        @Param("opportunityId") Long opportunityId
    	);

    @Query("SELECT COUNT(ps) > 0 FROM ProjectSchedule ps WHERE ps.opportunity.id = :opportunityId AND (ps.recordStatus = 'ACTIVE' OR ps.recordStatus IS NULL)")
    boolean existsByOpportunityId(@Param("opportunityId") Long opportunityId);
}
