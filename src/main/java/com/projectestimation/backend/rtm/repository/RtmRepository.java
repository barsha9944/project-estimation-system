package com.projectestimation.backend.rtm.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.projectestimation.backend.rtm.model.Rtm;

@Repository
public interface RtmRepository extends JpaRepository<Rtm, Long> {

    @Query("SELECT r FROM Rtm r WHERE r.opportunity.id = :opportunityId AND (r.recordStatus = 'ACTIVE' OR r.recordStatus IS NULL) ORDER BY r.id DESC LIMIT 1")
    Optional<Rtm> findByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT r FROM Rtm r WHERE r.opportunity.id = :opportunityId AND (r.recordStatus = 'ACTIVE' OR r.recordStatus IS NULL) ORDER BY r.id DESC")
    List<Rtm> findAllActiveByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT r FROM Rtm r WHERE r.opportunity.id = :opportunityId ORDER BY COALESCE(r.versionNumber, 1) DESC, r.id DESC")
    List<Rtm> findHistoryByOpportunityId(@Param("opportunityId") Long opportunityId);

    @Query("SELECT COUNT(r) > 0 FROM Rtm r WHERE r.opportunity.id = :opportunityId AND (r.recordStatus = 'ACTIVE' OR r.recordStatus IS NULL)")
    boolean existsByOpportunityId(@Param("opportunityId") Long opportunityId);
}
