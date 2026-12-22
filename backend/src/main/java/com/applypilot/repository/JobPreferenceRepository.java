package com.applypilot.repository;

import com.applypilot.model.JobPreference;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface JobPreferenceRepository extends JpaRepository<JobPreference, Long> {
    Optional<JobPreference> findTopByUserIdOrderByIdDesc(Long userId);
}
