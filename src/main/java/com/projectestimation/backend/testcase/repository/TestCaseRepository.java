package com.projectestimation.backend.testcase.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.projectestimation.backend.testcase.model.TestCase;

@Repository
public interface TestCaseRepository extends JpaRepository<TestCase, Long> {

    void deleteByOpportunityId(Long opportunityId);

    @Query("SELECT tc FROM TestCase tc WHERE tc.opportunity.id = :opportunityId AND (tc.recordStatus = 'ACTIVE' OR tc.recordStatus IS NULL)")
    List<TestCase> findByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT tc FROM TestCase tc WHERE tc.opportunity.id = :opportunityId ORDER BY COALESCE(tc.versionNumber, 1) DESC, tc.id DESC")
    List<TestCase> findHistoryByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT tc FROM TestCase tc WHERE tc.opportunity.id = :opportunityId AND tc.testCaseId = :testCaseId AND (tc.recordStatus = 'ACTIVE' OR tc.recordStatus IS NULL) ORDER BY tc.id DESC LIMIT 1")
    Optional<TestCase> findByOpportunityIdAndTestCaseId(
            @Param("opportunityId") Long opportunityId,
            @Param("testCaseId") String testCaseId
    );
    
    @Query("SELECT COUNT(tc) > 0 FROM TestCase tc WHERE tc.opportunity.id = :opportunityId AND (tc.recordStatus = 'ACTIVE' OR tc.recordStatus IS NULL)")
    boolean existsByOpportunityId(@Param("opportunityId") Long opportunityId);
}