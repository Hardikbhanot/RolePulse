package com.applypilot.service;

import com.applypilot.model.CandidateProfile;
import com.applypilot.model.JobPortal;
import com.applypilot.model.JobPosting;
import com.applypilot.model.JobPreference;
import com.applypilot.repository.JobPostingRepository;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class JobMatchingService {

    private static final List<String> INDIA_CITIES = List.of(
            "india", "bengaluru", "bangalore", "hyderabad", "pune", "gurugram",
            "gurgaon", "noida", "delhi", "ncr", "mumbai", "chennai", "remote",
            "anywhere", "worldwide", "apac"
    );

    private final JobPostingRepository jobPostingRepository;
    private final ResumeParserService resumeParserService;

    public JobMatchingService(JobPostingRepository jobPostingRepository,
                              ResumeParserService resumeParserService) {
        this.jobPostingRepository = jobPostingRepository;
        this.resumeParserService = resumeParserService;
    }

    public record MatchSummary(
            int totalEvaluated,
            int suitableCount,
            int filteredOutByHours,
            Map<JobPortal, Integer> suitablePerPortal
    ) {}

    public MatchSummary evaluateAllJobs(Long userId, CandidateProfile profile, JobPreference prefs) {
        String candidateSource = String.join("\n",
                safe(profile.getFormulatedResumeMarkdown()),
                safe(profile.getRawCvText()),
                safe(profile.getRawExperienceDump()),
                safe(profile.getExtractedSkills())
        );

        Set<String> candidateSkills = resumeParserService.extractSkills(candidateSource)
                .stream()
                .map(String::toLowerCase)
                .collect(Collectors.toSet());

        int candidateYears = profile.getYearsOfExperience() != null
                ? profile.getYearsOfExperience()
                : resumeParserService.estimateYearsExperience(candidateSource);

        List<String> targetTitles = Arrays.stream(safe(prefs.getTargetTitles()).split(","))
                .map(String::trim)
                .map(String::toLowerCase)
                .filter(s -> !s.isBlank())
                .toList();

        String prefLocation = safe(prefs.getLocation()).toLowerCase();
        int minSalary = prefs.getMinSalary() != null ? prefs.getMinSalary() : 0;
        int maxSalary = prefs.getMaxSalary() != null ? prefs.getMaxSalary() : Integer.MAX_VALUE;
        int maxHours = prefs.getMaxPostedHoursAgo() != null ? prefs.getMaxPostedHoursAgo() : 24;

        List<JobPosting> all = jobPostingRepository.findByUserId(userId);
        int suitableCount = 0;
        int filteredByHours = 0;
        Map<JobPortal, Integer> suitablePerPortal = new EnumMap<>(JobPortal.class);

        for (JobPosting job : all) {
            int score = 0;
            List<String> reasons = new ArrayList<>();

            // 1. Hours-based recency gate
            boolean withinHours = job.getPostedHoursAgo() == null || job.getPostedHoursAgo() <= maxHours;
            if (withinHours) {
                score += 18;
                reasons.add("Posted " + job.getPostedHoursAgo() + "h ago (within " + maxHours + "h)");
            } else {
                filteredByHours++;
                reasons.add("Older than " + maxHours + "h (" + job.getPostedHoursAgo() + "h ago)");
            }

            // 2. Title relevance (22 pts)
            String titleLower = safe(job.getTitle()).toLowerCase();
            boolean titleMatch = targetTitles.isEmpty() || targetTitles.stream().anyMatch(t ->
                    titleLower.contains(t) || Arrays.stream(t.split("\\s+")).filter(w -> w.length() > 2).anyMatch(titleLower::contains)
            );
            if (titleMatch) {
                score += 22;
                reasons.add("Role fits target positions");
            }

            // 3. Location match (15 pts)
            String jobLoc = safe(job.getLocation()).toLowerCase();
            boolean locMatch = prefLocation.isBlank() || jobLoc.contains(prefLocation)
                    || (prefLocation.contains("india") && INDIA_CITIES.stream().anyMatch(jobLoc::contains));
            if (locMatch) {
                score += 15;
            } else {
                reasons.add("Location outside India/Remote (" + job.getLocation() + ")");
            }

            // 4. Salary overlap (10 pts — undisclosed salary does not penalize live ATS postings)
            boolean salaryOk = true;
            if (job.getSalaryMax() != null && job.getSalaryMax() > 0 && job.getSalaryMax() < minSalary) {
                salaryOk = false;
                reasons.add("Below target min salary");
            } else if (job.getSalaryMin() != null && job.getSalaryMin() > maxSalary) {
                score += 8;
            } else {
                score += 10;
            }

            // 5. Experience fit (10 pts)
            if (job.getRequiredExperienceYears() == null || candidateYears >= job.getRequiredExperienceYears()) {
                score += 10;
            } else {
                reasons.add("Asks ~" + job.getRequiredExperienceYears() + "y exp");
            }

            // 6. Skill overlap against uploaded PDF resume (25 pts)
            List<String> reqSkills = Arrays.stream(safe(job.getRequiredSkills()).split(","))
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .toList();
            List<String> matched = new ArrayList<>();
            List<String> missing = new ArrayList<>();
            for (String rs : reqSkills) {
                if (candidateSkills.contains(rs.toLowerCase())) {
                    matched.add(rs);
                } else {
                    missing.add(rs);
                }
            }
            if (!reqSkills.isEmpty()) {
                int skillPts = (int) Math.round(25.0 * matched.size() / reqSkills.size());
                score += skillPts;
            } else {
                score += 12;
            }

            score = Math.max(0, Math.min(100, score));
            boolean isSuitable = withinHours && salaryOk && score >= 60;

            job.setMatchScore(score);
            job.setMatchedSkills(String.join(", ", matched));
            job.setMissingSkills(String.join(", ", missing));
            job.setMatchReason(String.join(" · ", reasons));
            job.setSuitable(isSuitable);

            if (isSuitable) {
                suitableCount++;
                suitablePerPortal.merge(job.getPortal(), 1, Integer::sum);
                job.setRecommendedAction(job.getPortal() == JobPortal.PUBLIC_FEED
                        ? "Tailor resume & autofill via Chrome Extension"
                        : "Tailor resume & open " + job.getPortal().getDisplayName());
            } else {
                job.setRecommendedAction("Outside " + maxHours + "h window or low skill match");
            }

            jobPostingRepository.save(job);
        }

        return new MatchSummary(all.size(), suitableCount, filteredByHours, suitablePerPortal);
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }
}
