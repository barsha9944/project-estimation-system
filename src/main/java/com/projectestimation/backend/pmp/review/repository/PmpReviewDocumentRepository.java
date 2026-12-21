package com.projectestimation.backend.pmp.review.repository;

import com.projectestimation.backend.pmp.review.entity.PmpReview;
import com.projectestimation.backend.pmp.review.entity.PmpReviewDocument;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PmpReviewDocumentRepository
        extends JpaRepository<PmpReviewDocument, Long> {

    List<PmpReviewDocument> findByReview(PmpReview review);

    List<PmpReviewDocument> findByReviewId(Long reviewId);

    @Query("SELECT d FROM PmpReviewDocument d WHERE d.review = :review AND d.documentType = :documentType AND (d.recordStatus = 'ACTIVE' OR d.recordStatus IS NULL) ORDER BY d.id DESC LIMIT 1")
    Optional<PmpReviewDocument> findByReviewAndDocumentType(
        @Param("review") PmpReview review,
        @Param("documentType") String documentType
    );

    @Query("SELECT d FROM PmpReviewDocument d WHERE d.status IN :statuses AND (d.recordStatus = 'ACTIVE' OR d.recordStatus IS NULL)")
    List<PmpReviewDocument> findByStatusIn(@Param("statuses") List<String> statuses);
    
    @Query("SELECT d FROM PmpReviewDocument d WHERE d.review = :review AND d.documentType = :documentType AND (d.recordStatus = 'ACTIVE' OR d.recordStatus IS NULL) ORDER BY d.generatedAt ASC")
    List<PmpReviewDocument> findByReviewAndDocumentTypeOrderByGeneratedAtAsc(
            @Param("review") PmpReview review,
            @Param("documentType") String documentType
    );
}