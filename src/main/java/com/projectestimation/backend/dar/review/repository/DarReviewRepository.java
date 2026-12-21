package com.projectestimation.backend.dar.review.repository;

import com.projectestimation.backend.dar.review.entity.DarReview;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DarReviewRepository
        extends JpaRepository<DarReview, Long> {

    @Query("SELECT dr FROM DarReview dr WHERE dr.opportunityId = :opportunityId AND (dr.recordStatus = 'ACTIVE' OR dr.recordStatus IS NULL) ORDER BY dr.id DESC LIMIT 1")
    Optional<DarReview> findByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT dr FROM DarReview dr WHERE dr.opportunityId = :opportunityId AND (dr.recordStatus = 'ACTIVE' OR dr.recordStatus IS NULL) ORDER BY dr.id DESC")
    List<DarReview> findAllActiveByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT dr FROM DarReview dr WHERE dr.opportunityId = :opportunityId ORDER BY COALESCE(dr.versionNumber, 1) DESC, dr.id DESC")
    List<DarReview> findHistoryByOpportunityId(@Param("opportunityId") Long opportunityId);
}
