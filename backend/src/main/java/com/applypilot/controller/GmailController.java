package com.applypilot.controller;

import com.applypilot.model.JobPreference;
import com.applypilot.repository.CandidateProfileRepository;
import com.applypilot.repository.JobPreferenceRepository;
import com.applypilot.security.AuthContext;
import com.applypilot.service.GmailIntegrationService;
import com.applypilot.service.PortalDiscoveryService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/gmail")
public class GmailController {

    private final GmailIntegrationService gmailService;
    private final PortalDiscoveryService discoveryService;
    private final JobPreferenceRepository preferenceRepository;
    private final CandidateProfileRepository profileRepository;

    @Value("${rolepulse.frontend.url:http://localhost:5173}")
    private String frontendUrl;

    public GmailController(GmailIntegrationService gmailService,
                           PortalDiscoveryService discoveryService,
                           JobPreferenceRepository preferenceRepository,
                           CandidateProfileRepository profileRepository) {
        this.gmailService = gmailService;
        this.discoveryService = discoveryService;
        this.preferenceRepository = preferenceRepository;
        this.profileRepository = profileRepository;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Long userId = AuthContext.requireUserId();
        return gmailService.getStatus(userId);
    }

    @GetMapping("/auth-url")
    public Map<String, String> authUrl() {
        Long userId = AuthContext.requireUserId();
        return Map.of("url", gmailService.buildAuthUrl(userId));
    }

    @GetMapping(value = "/oauth/callback", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> callback(@RequestParam(required = false) String code,
                                           @RequestParam(required = false) String state,
                                           @RequestParam(required = false) String error) {
        if (error != null) {
            return ResponseEntity.badRequest().body("<h3>Gmail OAuth cancelled: " + error + "</h3>");
        }
        try {
            var tok = gmailService.exchangeCodeAndSave(code, state);
            return ResponseEntity.ok("""
                    <html><body style="font-family:sans-serif;background:#0b101b;color:#e8eef8;padding:30px;">
                    <h2>Gmail Connected (%s)</h2>
                    <p>RolePulse can now sync your 24h job alerts and save server-side Gmail drafts.</p>
                    <a href="%s" style="color:#60a5fa;">Return to RolePulse Dashboard →</a>
                    </body></html>
                    """.formatted(tok.getUserEmail(), frontendUrl));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("<h3>OAuth error: " + e.getMessage() + "</h3>");
        }
    }

    @PostMapping("/sync-alerts")
    public Map<String, Object> syncAlerts() throws Exception {
        Long userId = AuthContext.requireUserId();
        GmailIntegrationService.SyncResult sync = gmailService.sync24hJobAlertEmails(userId);
        JobPreference prefs = preferenceRepository.findTopByUserIdOrderByIdDesc(userId).orElse(null);
        var profile = profileRepository.findTopByUserIdOrderByIdDesc(userId).orElse(null);
        return Map.of(
                "sync", sync,
                "portals", discoveryService.getGroupedByPortal(userId, prefs, profile),
                "gmailStatus", gmailService.getStatus(userId)
        );
    }
}
