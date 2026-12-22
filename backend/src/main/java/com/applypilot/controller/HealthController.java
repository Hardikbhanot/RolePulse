package com.applypilot.controller;

import com.applypilot.security.AuthService;
import com.applypilot.service.AiProviderService;
import com.applypilot.service.GmailIntegrationService;
import com.applypilot.service.ScheduledDiscoveryService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/health")
public class HealthController {

    private final AiProviderService aiProviderService;
    private final GmailIntegrationService gmailService;
    private final ScheduledDiscoveryService scheduledDiscoveryService;
    private final AuthService authService;

    public HealthController(AiProviderService aiProviderService,
                            GmailIntegrationService gmailService,
                            ScheduledDiscoveryService scheduledDiscoveryService,
                            AuthService authService) {
        this.aiProviderService = aiProviderService;
        this.gmailService = gmailService;
        this.scheduledDiscoveryService = scheduledDiscoveryService;
        this.authService = authService;
    }

    @GetMapping
    public Map<String, Object> health(@RequestHeader(value = "Authorization", required = false) String authHeader) {
        Long userId = null;
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            userId = authService.verifyToken(authHeader.substring(7).trim())
                    .map(AuthService.TokenClaims::userId)
                    .orElse(null);
        }
        return Map.of(
                "status", "UP",
                "app", "RolePulse",
                "database", "PostgreSQL",
                "ai", aiProviderService.getProviderStatus(),
                "gmail", gmailService.getStatus(userId),
                "scheduler", scheduledDiscoveryService.getStatus()
        );
    }

    @PostMapping("/ai-mode")
    public Map<String, Object> setAiMode(@RequestBody Map<String, String> body) {
        aiProviderService.setRuntimeProviderOverride(body.getOrDefault("mode", "auto"));
        return aiProviderService.getProviderStatus();
    }
}
