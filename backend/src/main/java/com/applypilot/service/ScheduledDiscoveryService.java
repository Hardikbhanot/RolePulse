package com.applypilot.service;

import com.applypilot.model.AppUser;
import com.applypilot.model.CandidateProfile;
import com.applypilot.model.JobPreference;
import com.applypilot.repository.AppUserRepository;
import com.applypilot.repository.CandidateProfileRepository;
import com.applypilot.repository.JobPreferenceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ScheduledDiscoveryService {

    private final PortalDiscoveryService discoveryService;
    private final JobMatchingService matchingService;
    private final GmailIntegrationService gmailService;
    private final AppUserRepository userRepository;
    private final JobPreferenceRepository preferenceRepository;
    private final CandidateProfileRepository profileRepository;

    @Value("${rolepulse.scheduler.enabled:true}")
    private boolean schedulerEnabled;

    private volatile Instant lastRunAt;
    private volatile String lastRunSummary = "Not triggered yet";

    public ScheduledDiscoveryService(PortalDiscoveryService discoveryService,
                                     JobMatchingService matchingService,
                                     GmailIntegrationService gmailService,
                                     AppUserRepository userRepository,
                                     JobPreferenceRepository preferenceRepository,
                                     CandidateProfileRepository profileRepository) {
        this.discoveryService = discoveryService;
        this.matchingService = matchingService;
        this.gmailService = gmailService;
        this.userRepository = userRepository;
        this.preferenceRepository = preferenceRepository;
        this.profileRepository = profileRepository;
    }

    @Scheduled(cron = "0 0 */4 * * *")
    public void scheduledRun() {
        if (!schedulerEnabled) return;
        List<AppUser> users = userRepository.findAll();
        for (AppUser user : users) {
            try {
                runAutomatedPipelineForUser(user.getId());
            } catch (Exception ignored) {
            }
        }
    }

    public Map<String, Object> runAutomatedPipelineForUser(Long userId) {
        JobPreference prefs = preferenceRepository.findTopByUserIdOrderByIdDesc(userId).orElseGet(JobPreference::new);
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId).orElseGet(CandidateProfile::new);

        discoveryService.discoverAndGroupByPortal(userId, prefs, profile, true);

        int gmailImported = 0;
        String gmailNote = "Gmail alerts not connected";
        if (Boolean.TRUE.equals(gmailService.getStatus(userId).get("connected"))) {
            try {
                GmailIntegrationService.SyncResult sync = gmailService.sync24hJobAlertEmails(userId);
                gmailImported = sync.jobsImported();
                gmailNote = "Synced " + sync.emailsScanned() + " alert email(s), imported " + gmailImported + " job(s)";
            } catch (Exception e) {
                gmailNote = "Gmail sync error: " + e.getMessage();
            }
        }

        JobMatchingService.MatchSummary summary = matchingService.evaluateAllJobs(userId, profile, prefs);
        this.lastRunAt = Instant.now();
        this.lastRunSummary = "Suitable: " + summary.suitableCount() + "/" + summary.totalEvaluated()
                + " within " + (prefs.getMaxPostedHoursAgo() != null ? prefs.getMaxPostedHoursAgo() : 24)
                + "h · " + gmailNote;

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("lastRunAt", lastRunAt.toString());
        res.put("summary", lastRunSummary);
        res.put("matchSummary", summary);
        res.put("gmailImported", gmailImported);
        return res;
    }

    public Map<String, Object> getStatus() {
        return Map.of(
                "enabled", schedulerEnabled,
                "cron", "Every 4 hours (0 0 */4 * * *)",
                "lastRunAt", lastRunAt != null ? lastRunAt.toString() : "",
                "lastRunSummary", lastRunSummary
        );
    }
}
