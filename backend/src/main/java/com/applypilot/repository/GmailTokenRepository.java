package com.applypilot.repository;

import com.applypilot.model.GmailToken;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface GmailTokenRepository extends JpaRepository<GmailToken, Long> {
    Optional<GmailToken> findTopByUserIdOrderByIdDesc(Long userId);
}
