package com.projectestimation.backend.review.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.projectestimation.backend.review.model.DocumentReview;
import com.projectestimation.backend.review.model.DocumentReviewType;
import com.projectestimation.backend.review.model.ReviewStatus;

@Repository
public interface DocumentReviewRepository extends JpaRepository<DocumentReview, Long> {

    @EntityGraph(attributePaths = {"opportunity"})
    @Query("SELECT dr FROM DocumentReview dr WHERE dr.opportunity.id = :opportunityId AND dr.documentType = :documentType AND (dr.recordStatus = 'ACTIVE' OR dr.recordStatus IS NULL) ORDER BY dr.id DESC LIMIT 1")
    Optional<DocumentReview> findByOpportunityIdAndDocumentType(
            @Param("opportunityId") Long opportunityId,
            @Param("documentType") DocumentReviewType documentType
    );

    @EntityGraph(attributePaths = {"opportunity"})
    @Query("SELECT dr FROM DocumentReview dr WHERE dr.opportunity.id = :opportunityId AND dr.documentType = :documentType AND (dr.recordStatus = 'ACTIVE' OR dr.recordStatus IS NULL) ORDER BY dr.id DESC")
    List<DocumentReview> findAllActiveByOpportunityIdAndDocumentType(
            @Param("opportunityId") Long opportunityId,
            @Param("documentType") DocumentReviewType documentType
    );

    @EntityGraph(attributePaths = {"opportunity"})
    @Query("SELECT dr FROM DocumentReview dr WHERE dr.opportunity.id = :opportunityId AND dr.documentType = :documentType ORDER BY COALESCE(dr.versionNumber, 1) DESC, dr.id DESC")
    List<DocumentReview> findHistoryByOpportunityIdAndDocumentType(
            @Param("opportunityId") Long opportunityId,
            @Param("documentType") DocumentReviewType documentType
    );

    @EntityGraph(attributePaths = {"opportunity"})
    List<DocumentReview> findByCycle1StatusAndOriginalGeneratedAtLessThanEqual(
            ReviewStatus cycle1Status,
            LocalDateTime currentTime
    );

    @EntityGraph(attributePaths = {"opportunity"})
    List<DocumentReview> findByCycle1StatusAndCycle2StatusAndCycle2ScheduledAtLessThanEqual(
            ReviewStatus cycle1Status,
            ReviewStatus cycle2Status,
            LocalDateTime currentTime
    );
    
    @EntityGraph(attributePaths = {"opportunity"})
    List<DocumentReview> findByCycle1StatusAndCycle1ScheduledAtLessThanEqual(
            ReviewStatus cycle1Status,
            LocalDateTime currentTime
    );

    @EntityGraph(attributePaths = {"opportunity"})
    List<DocumentReview> findByCycle1StatusInAndCycle1ScheduledAtLessThanEqual(
            List<ReviewStatus> cycle1Statuses,
            LocalDateTime currentTime
    );

    @EntityGraph(attributePaths = {"opportunity"})
    List<DocumentReview> findByCycle1StatusAndCycle2StatusInAndCycle2ScheduledAtLessThanEqual(
            ReviewStatus cycle1Status,
            List<ReviewStatus> cycle2Statuses,
            LocalDateTime currentTime
    );

    @EntityGraph(attributePaths = {"opportunity"})
    @Query("SELECT dr FROM DocumentReview dr WHERE dr.opportunity.id = :opportunityId AND (dr.recordStatus = 'ACTIVE' OR dr.recordStatus IS NULL)")
    List<DocumentReview> findByOpportunityId(@Param("opportunityId") Long opportunityId);
}
