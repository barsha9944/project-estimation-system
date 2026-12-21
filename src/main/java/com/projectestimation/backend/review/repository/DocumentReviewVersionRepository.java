package com.projectestimation.backend.review.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.projectestimation.backend.review.model.DocumentReviewVersion;

@Repository
public interface DocumentReviewVersionRepository extends JpaRepository<DocumentReviewVersion, Long> {

    @Query("SELECT v FROM DocumentReviewVersion v WHERE v.opportunityId = :opportunityId AND v.documentModule = :module AND v.reviewType = :reviewType AND v.recordStatus = 'ACTIVE' ORDER BY v.id DESC LIMIT 1")
    Optional<DocumentReviewVersion> findActive(
            @Param("opportunityId") Long opportunityId,
            @Param("module") String module,
            @Param("reviewType") String reviewType);

    @Query("SELECT v FROM DocumentReviewVersion v WHERE v.opportunityId = :opportunityId AND v.documentModule = :module AND v.recordStatus = 'ACTIVE'")
    List<DocumentReviewVersion> findAllActiveByOpportunityAndModule(
            @Param("opportunityId") Long opportunityId,
            @Param("module") String module);

    @Query("SELECT v FROM DocumentReviewVersion v WHERE v.opportunityId = :opportunityId AND v.documentModule = :module AND v.reviewType = :reviewType AND v.recordStatus = 'ACTIVE'")
    List<DocumentReviewVersion> findAllActiveByOpportunityModuleAndType(
            @Param("opportunityId") Long opportunityId,
            @Param("module") String module,
            @Param("reviewType") String reviewType);

    @Query("SELECT v FROM DocumentReviewVersion v WHERE v.opportunityId = :opportunityId AND v.documentModule = :module AND (:reviewType IS NULL OR v.reviewType = :reviewType) ORDER BY v.versionNumber DESC, v.id DESC")
    List<DocumentReviewVersion> findHistory(
            @Param("opportunityId") Long opportunityId,
            @Param("module") String module,
            @Param("reviewType") String reviewType);
}
