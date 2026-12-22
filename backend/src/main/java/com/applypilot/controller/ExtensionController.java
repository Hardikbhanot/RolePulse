package com.applypilot.controller;

import com.applypilot.model.ApplicationRecord;
import com.applypilot.model.ApplicationStatus;
import com.applypilot.model.CandidateProfile;
import com.applypilot.model.JobPosting;
import com.applypilot.repository.CandidateProfileRepository;
import com.applypilot.security.AuthContext;
import com.applypilot.service.ApplicationWorkflowService;
import com.applypilot.service.ExtensionAutofillService;
import com.applypilot.service.LinkedInPostDraftService;
import com.applypilot.service.PortalDiscoveryService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/extension")
public class ExtensionController {

    private final ExtensionAutofillService autofillService;
    private final CandidateProfileRepository profileRepository;
    private final PortalDiscoveryService discoveryService;
    private final ApplicationWorkflowService workflowService;
    private final LinkedInPostDraftService linkedInPostDraftService;

    public ExtensionController(ExtensionAutofillService autofillService,
                               CandidateProfileRepository profileRepository,
                               PortalDiscoveryService discoveryService,
                               ApplicationWorkflowService workflowService,
                               LinkedInPostDraftService linkedInPostDraftService) {
        this.autofillService = autofillService;
        this.profileRepository = profileRepository;
        this.discoveryService = discoveryService;
        this.workflowService = workflowService;
        this.linkedInPostDraftService = linkedInPostDraftService;
    }

    @PostMapping("/plan-autofill")
    public ExtensionAutofillService.AutofillPlanResponse planAutofill(@RequestBody AutofillPlanRequest req) {
        Long userId = AuthContext.requireUserId();
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);
        return autofillService.planAutofill(
                userId,
                req.pageUrl(),
                req.pageTitle(),
                req.fields() != null ? req.fields() : List.of(),
                profile
        );
    }

    @PostMapping("/log-applied")
    public Map<String, Object> logAppliedFromExtension(@RequestBody LogAppliedRequest req) {
        Long userId = AuthContext.requireUserId();
        JobPosting job = discoveryService.importManualUrl(
                userId,
                req.pageUrl(),
                req.roleTitle() != null && !req.roleTitle().isBlank() ? req.roleTitle() : req.pageTitle(),
                req.company() != null && !req.company().isBlank() ? req.company() : "External Career Page",
                "India",
                null,
                null,
                1,
                req.notes() != null ? req.notes() : "Logged via RolePulse Chrome Extension"
        );
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);
        ApplicationRecord record = workflowService.prepareTailoredApplication(userId, job.getId(), profile, false);
        ApplicationRecord updated = workflowService.updateStatus(
                userId,
                record.getId(),
                ApplicationStatus.APPLIED,
                "Applied manually in browser via RolePulse Chrome Extension."
        );
        return Map.of(
                "logged", true,
                "portal", updated.getPortal(),
                "applicationId", updated.getId(),
                "status", updated.getStatus()
        );
    }

    @PostMapping("/linkedin-post-draft")
    public LinkedInPostDraftService.LinkedInPostDraftResponse draftFromLinkedInPost(
            @RequestBody LinkedInPostDraftService.LinkedInPostRequest req) {
        Long userId = AuthContext.requireUserId();
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);
        return linkedInPostDraftService.analyzeAndDraft(userId, req, profile);
    }

    public record AutofillPlanRequest(
            String pageUrl,
            String pageTitle,
            List<ExtensionAutofillService.DomField> fields
    ) {}

    public record LogAppliedRequest(
            String pageUrl,
            String pageTitle,
            String company,
            String roleTitle,
            String notes
    ) {}
}
