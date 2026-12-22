package com.applypilot.repository;

import com.applypilot.model.CandidateProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CandidateProfileRepository extends JpaRepository<CandidateProfile, Long> {
    Optional<CandidateProfile> findTopByUserIdOrderByIdDesc(Long userId);
}
