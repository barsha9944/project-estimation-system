package com.projectestimation.backend.pmp.review.repository;

import com.projectestimation.backend.pmp.review.entity.PmpReview;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PmpReviewRepository
        extends JpaRepository<PmpReview, Long> {

    @Query("SELECT pr FROM PmpReview pr WHERE pr.opportunityId = :opportunityId AND (pr.recordStatus = 'ACTIVE' OR pr.recordStatus IS NULL) ORDER BY pr.id DESC LIMIT 1")
    Optional<PmpReview> findByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT pr FROM PmpReview pr WHERE pr.opportunityId = :opportunityId AND (pr.recordStatus = 'ACTIVE' OR pr.recordStatus IS NULL) ORDER BY pr.id DESC")
    List<PmpReview> findAllActiveByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT pr FROM PmpReview pr WHERE pr.opportunityId = :opportunityId ORDER BY COALESCE(pr.versionNumber, 1) DESC, pr.id DESC")
    List<PmpReview> findHistoryByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT pr FROM PmpReview pr WHERE pr.status IN :statuses AND (pr.recordStatus = 'ACTIVE' OR pr.recordStatus IS NULL)")
    List<PmpReview> findByStatusIn(@Param("statuses") List<String> statuses);
}
