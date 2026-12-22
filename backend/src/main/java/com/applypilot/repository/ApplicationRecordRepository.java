package com.applypilot.repository;

import com.applypilot.model.ApplicationRecord;
import com.applypilot.model.JobPortal;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ApplicationRecordRepository extends JpaRepository<ApplicationRecord, Long> {
    Optional<ApplicationRecord> findByUserIdAndJobPostingId(Long userId, Long jobPostingId);
    Optional<ApplicationRecord> findByIdAndUserId(Long id, Long userId);
    List<ApplicationRecord> findByUserIdAndPortalOrderByUpdatedAtDesc(Long userId, JobPortal portal);
    List<ApplicationRecord> findByUserIdOrderByUpdatedAtDesc(Long userId);
}
