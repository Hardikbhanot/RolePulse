package com.applypilot.repository;

import com.applypilot.model.JobPortal;
import com.applypilot.model.JobPosting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface JobPostingRepository extends JpaRepository<JobPosting, Long> {
    Optional<JobPosting> findByUserIdAndPortalAndExternalKey(Long userId, JobPortal portal, String externalKey);
    List<JobPosting> findByUserIdAndPortalOrderByPostedHoursAgoAsc(Long userId, JobPortal portal);
    List<JobPosting> findByUserId(Long userId);
}
