package com.applypilot.controller;

import com.applypilot.model.CandidateProfile;
import com.applypilot.model.JobPortal;
import com.applypilot.model.JobPosting;
import com.applypilot.model.JobPreference;
import com.applypilot.repository.CandidateProfileRepository;
import com.applypilot.repository.JobPreferenceRepository;
import com.applypilot.security.AuthContext;
import com.applypilot.service.JobMatchingService;
import com.applypilot.service.PortalDiscoveryService;
import com.applypilot.service.ScheduledDiscoveryService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/jobs")
public class JobDiscoveryController {

    private final PortalDiscoveryService discoveryService;
    private final JobMatchingService matchingService;
    private final JobPreferenceRepository preferenceRepository;
    private final CandidateProfileRepository profileRepository;
    private final ScheduledDiscoveryService scheduledDiscoveryService;

    public JobDiscoveryController(PortalDiscoveryService discoveryService,
                                  JobMatchingService matchingService,
                                  JobPreferenceRepository preferenceRepository,
                                  CandidateProfileRepository profileRepository,
                                  ScheduledDiscoveryService scheduledDiscoveryService) {
        this.discoveryService = discoveryService;
        this.matchingService = matchingService;
        this.preferenceRepository = preferenceRepository;
        this.profileRepository = profileRepository;
        this.scheduledDiscoveryService = scheduledDiscoveryService;
    }

    @GetMapping("/by-portal")
    public Map<JobPortal, PortalDiscoveryService.PortalBucket> getJobsByPortal() {
        Long userId = AuthContext.requireUserId();
        JobPreference prefs = preferenceRepository.findTopByUserIdOrderByIdDesc(userId).orElse(null);
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId).orElse(null);
        return discoveryService.getGroupedByPortal(userId, prefs, profile);
    }

    @PostMapping("/discover")
    public Map<String, Object> discoverJobs(@RequestParam(defaultValue = "true") boolean includeLivePublicFeed) {
        Long userId = AuthContext.requireUserId();
        JobPreference prefs = preferenceRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(JobPreference::new);
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);

        discoveryService.discoverAndGroupByPortal(userId, prefs, profile, includeLivePublicFeed);
        JobMatchingService.MatchSummary matchSummary = matchingService.evaluateAllJobs(userId, profile, prefs);

        return Map.of(
                "portals", discoveryService.getGroupedByPortal(userId, prefs, profile),
                "matchSummary", matchSummary
        );
    }

    @PostMapping("/match")
    public Map<String, Object> runMatching() {
        Long userId = AuthContext.requireUserId();
        JobPreference prefs = preferenceRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(JobPreference::new);
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);

        JobMatchingService.MatchSummary summary = matchingService.evaluateAllJobs(userId, profile, prefs);
        return Map.of(
                "matchSummary", summary,
                "portals", discoveryService.getGroupedByPortal(userId, prefs, profile)
        );
    }

    @PostMapping("/run-scheduled-now")
    public Map<String, Object> runScheduledPipelineNow() {
        Long userId = AuthContext.requireUserId();
        Map<String, Object> run = scheduledDiscoveryService.runAutomatedPipelineForUser(userId);
        JobPreference prefs = preferenceRepository.findTopByUserIdOrderByIdDesc(userId).orElse(null);
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId).orElse(null);
        run.put("portals", discoveryService.getGroupedByPortal(userId, prefs, profile));
        return run;
    }

    @PostMapping("/import-url")
    public Map<String, Object> importJobUrl(@RequestBody ImportJobRequest req) {
        Long userId = AuthContext.requireUserId();
        JobPosting saved = discoveryService.importManualUrl(
                userId,
                req.applyUrl(),
                req.title(),
                req.company(),
                req.location(),
                req.salaryMin(),
                req.salaryMax(),
                req.postedHoursAgo(),
                req.description()
        );
        JobPreference prefs = preferenceRepository.findTopByUserIdOrderByIdDesc(userId).orElseGet(JobPreference::new);
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId).orElseGet(CandidateProfile::new);
        matchingService.evaluateAllJobs(userId, profile, prefs);

        return Map.of(
                "importedJob", saved,
                "assignedPortal", saved.getPortal(),
                "portals", discoveryService.getGroupedByPortal(userId, prefs, profile)
        );
    }

    @PostMapping("/extract-linkedin-posts")
    public Map<String, Object> extractLinkedInPosts(@RequestBody Map<String, String> payload) {
        Long userId = AuthContext.requireUserId();
        String rawText = payload.getOrDefault("rawText", "");
        List<JobPosting> extracted = discoveryService.extractAndSaveLinkedInPosts(userId, rawText);
        JobPreference prefs = preferenceRepository.findTopByUserIdOrderByIdDesc(userId).orElseGet(JobPreference::new);
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId).orElseGet(CandidateProfile::new);
        matchingService.evaluateAllJobs(userId, profile, prefs);

        return Map.of(
                "extractedCount", extracted.size(),
                "extractedJobs", extracted,
                "portals", discoveryService.getGroupedByPortal(userId, prefs, profile)
        );
    }

    public record ImportJobRequest(
            String applyUrl,
            String title,
            String company,
            String location,
            Integer salaryMin,
            Integer salaryMax,
            Integer postedHoursAgo,
            String description
    ) {}
}
