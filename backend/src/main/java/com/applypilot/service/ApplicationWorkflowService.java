package com.applypilot.service;

import com.applypilot.model.*;
import com.applypilot.repository.ApplicationRecordRepository;
import com.applypilot.repository.JobPostingRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

@Service
public class ApplicationWorkflowService {

    private final ApplicationRecordRepository applicationRecordRepository;
    private final JobPostingRepository jobPostingRepository;
    private final AiProviderService aiProviderService;
    private final NaturalVoiceAuditService voiceAuditService;
    private final ResumePdfService resumePdfService;

    public ApplicationWorkflowService(ApplicationRecordRepository applicationRecordRepository,
                                      JobPostingRepository jobPostingRepository,
                                      AiProviderService aiProviderService,
                                      NaturalVoiceAuditService voiceAuditService,
                                      ResumePdfService resumePdfService) {
        this.applicationRecordRepository = applicationRecordRepository;
        this.jobPostingRepository = jobPostingRepository;
        this.aiProviderService = aiProviderService;
        this.voiceAuditService = voiceAuditService;
        this.resumePdfService = resumePdfService;
    }

    public ApplicationRecord prepareTailoredApplication(Long userId, Long jobPostingId, CandidateProfile profile, boolean autoSubmitIfPermitted) {
        JobPosting job = jobPostingRepository.findById(jobPostingId)
                .filter(j -> userId.equals(j.getUserId()))
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobPostingId));

        String baseResume = firstNonBlank(
                profile.getFormulatedResumeMarkdown(),
                profile.getRawCvText(),
                profile.getRawExperienceDump(),
                "Software Engineer."
        );

        String finalResumeText;
        String providerUsed;
        int resumeNaturalness;
        List<String> allFlags = new ArrayList<>();

        if (resumePdfService.isUseOriginalForAll() && resumePdfService.getUserOriginalPdfBytes(profile).isPresent()) {
            finalResumeText = firstNonBlank(profile.getRawCvText(), baseResume);
            providerUsed = "ORIGINAL_PDF";
            resumeNaturalness = 100;
        } else {
            AiProviderService.AiGeneration tailoredGen = generateTailoredResume(profile, baseResume, job);
            NaturalVoiceAuditService.AuditResult resumeAudit = voiceAuditService.auditAndHumanize(tailoredGen.text());
            finalResumeText = resumeAudit.deClichedText();
            providerUsed = tailoredGen.providerUsed();
            resumeNaturalness = resumeAudit.naturalnessScore();
            allFlags.addAll(resumeAudit.flaggedPhrases());
        }

        AiProviderService.AiGeneration coverGen = generateNaturalCoverLetter(profile, job);
        NaturalVoiceAuditService.AuditResult coverAudit = voiceAuditService.auditAndHumanize(coverGen.text());

        int combinedNaturalness = Math.round((resumeNaturalness + coverAudit.naturalnessScore()) / 2.0f);
        allFlags.addAll(coverAudit.flaggedPhrases());

        boolean safeAuto = autoSubmitIfPermitted && job.getPortal() == JobPortal.PUBLIC_FEED;

        ApplicationRecord record = applicationRecordRepository.findByUserIdAndJobPostingId(userId, job.getId())
                .orElseGet(ApplicationRecord::new);

        record.setUserId(userId);
        record.setJobPostingId(job.getId());
        record.setPortal(job.getPortal());
        record.setCompany(job.getCompany());
        record.setRoleTitle(job.getTitle());
        record.setRecipientEmail(resolveRecipientEmail(job));
        record.setApplyUrl(job.getApplyUrl());
        record.setMatchScore(job.getMatchScore() != null ? job.getMatchScore() : 75);
        record.setTailoredResumeMarkdown(finalResumeText);
        record.setCoverLetterText(coverAudit.deClichedText());
        record.setNaturalnessScore(combinedNaturalness);
        record.setAiClicheFlags(allFlags.isEmpty() ? "None (passed natural voice check)" : String.join(", ", allFlags));
        record.setTailoringNotes("ORIGINAL_PDF".equals(providerUsed)
                ? "Using uploaded PDF (" + firstNonBlank(profile.getRawCvFilename(), "resume.pdf") + ") unchanged."
                : "Provider: " + providerUsed + " · Grounded strictly in candidate's uploaded CV & experience notes.");
        record.setAutoSubmitPermitted(job.getPortal() == JobPortal.PUBLIC_FEED);

        if (safeAuto) {
            record.setStatus(ApplicationStatus.APPLIED);
            record.setAppliedAt(Instant.now());
        } else {
            record.setStatus(ApplicationStatus.PENDING_APPROVAL);
        }

        ApplicationRecord saved = applicationRecordRepository.save(record);
        return persistStoredResumeFiles(saved, profile);
    }

    public ApplicationRecord persistStoredResumeFiles(ApplicationRecord record, CandidateProfile profile) {
        try {
            ResumePdfService.StoredResumeFiles files = resumePdfService.exportAndStoreResume(
                    record.getId(), record.getCompany(), record.getTailoredResumeMarkdown(), profile);
            record.setStoredResumePdfPath(files.pdfPath().toString());
            record.setStoredResumeMdPath(files.mdPath().toString());
            record.setStoredResumePdf(files.pdfBytes());
            return applicationRecordRepository.save(record);
        } catch (Exception e) {
            return record;
        }
    }

    public ApplicationRecord updateStatus(Long userId, Long applicationId, ApplicationStatus status, String userNotes) {
        ApplicationRecord record = applicationRecordRepository.findByIdAndUserId(applicationId, userId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + applicationId));
        record.setStatus(status);
        if (status == ApplicationStatus.APPLIED && record.getAppliedAt() == null) {
            record.setAppliedAt(Instant.now());
        }
        if (userNotes != null) {
            record.setUserNotes(userNotes);
        }
        return applicationRecordRepository.save(record);
    }

    private AiProviderService.AiGeneration generateTailoredResume(CandidateProfile profile, String baseResume, JobPosting job) {
        String systemPrompt = """
                Tailor the candidate's existing resume for the target job while preserving its exact structure and facts.
                Rules:
                - Preserve all real companies, dates, titles, projects, and education from the candidate's CV.
                - Only adjust experience bullet emphasis and bold highlights to align with the job requirements.
                - Format cleanly in Markdown (# Name, Contact line, ## EXPERIENCE, ## SKILLS, ## PROJECTS, ## EDUCATION).
                - NEVER fabricate skills, numbers, or accomplishments.
                - NEVER use AI clichés (spearheaded, leveraged, utilized, cutting-edge, robust, seamless, delve).
                """;

        String userPrompt = "Target Role: " + job.getTitle() + " at " + job.getCompany() + "\n"
                + "Required Skills: " + firstNonBlank(job.getRequiredSkills(), "") + "\n"
                + "Job Description:\n" + firstNonBlank(job.getDescription(), "") + "\n\n"
                + "Candidate Resume / CV:\n" + firstNonBlank(profile.getRawCvText(), baseResume) + "\n\n"
                + "Candidate Raw Notes:\n" + firstNonBlank(profile.getRawExperienceDump(), "(none)");

        return aiProviderService.generateText(
                systemPrompt,
                userPrompt,
                () -> buildOfflineTailoredResume(profile, baseResume, job)
        );
    }

    private AiProviderService.AiGeneration generateNaturalCoverLetter(CandidateProfile profile, JobPosting job) {
        String systemPrompt = """
                Write a short, natural 3-paragraph cover letter from one human candidate to a hiring manager.
                Strict rules:
                - Do NOT open with "I am writing to express my keen interest" or "I am excited to apply".
                - Start directly with the role and 1-2 concrete accomplishments present in the candidate's CV or notes.
                - Keep it under 165 words. Plain, conversational, confident, zero corporate fluff.
                - Only mention technologies and work actually present in the candidate's CV.
                """;

        String userPrompt = "Candidate: " + firstNonBlank(profile.getFullName(), "Candidate") + "\n"
                + "Role: " + job.getTitle() + " at " + job.getCompany() + "\n"
                + "Matched skills: " + firstNonBlank(job.getMatchedSkills(), "") + "\n"
                + "CV / Experience:\n" + firstNonBlank(profile.getRawCvText(), profile.getRawExperienceDump(), profile.getFormulatedResumeMarkdown());

        return aiProviderService.generateText(
                systemPrompt,
                userPrompt,
                () -> buildOfflineCoverLetter(profile, job)
        );
    }

    private String buildOfflineTailoredResume(CandidateProfile profile, String baseResume, JobPosting job) {
        if (!firstNonBlank(profile.getFormulatedResumeMarkdown()).isBlank()) {
            return profile.getFormulatedResumeMarkdown();
        }
        String name = firstNonBlank(profile.getFullName(), "Candidate");
        String email = firstNonBlank(profile.getEmail(), "candidate@example.com");
        String phone = firstNonBlank(profile.getPhone(), "");
        String skills = firstNonBlank(profile.getExtractedSkills(), job.getMatchedSkills(), "Software Engineering");

        StringBuilder out = new StringBuilder();
        out.append("# ").append(name).append("\n");
        out.append("E: ").append(email);
        if (!phone.isBlank()) out.append(" | M: ").append(phone);
        out.append("\n\n## SKILLS\n");
        out.append("**Core Skills:** ").append(skills).append("\n\n");
        out.append("## EXPERIENCE\n");
        out.append(firstNonBlank(profile.getRawCvText(), profile.getRawExperienceDump(), baseResume));
        return out.toString().trim();
    }

    private String buildOfflineCoverLetter(CandidateProfile profile, JobPosting job) {
        String name = firstNonBlank(profile.getFullName(), "Candidate");
        String matched = firstNonBlank(job.getMatchedSkills(), profile.getExtractedSkills(), "the required stack");
        String bullet = extractConcreteLine(firstNonBlank(profile.getRawExperienceDump(), profile.getRawCvText(), profile.getAdditionalContext()));

        return "Hi " + job.getCompany() + " hiring team,\n\n"
                + "I'm applying for the " + job.getTitle() + " position. My background lines up closely with what you're looking for, especially around " + matched + ".\n\n"
                + bullet + "\n\n"
                + "Happy to walk through my work in more detail and see how I can help your team.\n\n"
                + "Best,\n" + name;
    }

    private String extractConcreteLine(String text) {
        if (text == null || text.isBlank()) {
            return "In my recent roles, I've focused on building reliable production software and shipping measurable improvements.";
        }
        return Arrays.stream(text.split("\\r?\\n"))
                .map(String::trim)
                .map(s -> s.replaceFirst("^[-*•]\\s*", ""))
                .filter(s -> s.length() > 35 && !s.startsWith("#") && !s.toLowerCase().startsWith("e:"))
                .findFirst()
                .map(s -> "Most recently, " + Character.toLowerCase(s.charAt(0)) + s.substring(1) + (s.endsWith(".") ? "" : "."))
                .orElse("In my recent roles, I've focused on building reliable production software and shipping measurable improvements.");
    }

    private String resolveRecipientEmail(JobPosting job) {
        if (job.getRecipientEmail() != null && !job.getRecipientEmail().isBlank()) {
            return job.getRecipientEmail().trim();
        }
        String text = firstNonBlank(job.getSourceMethod(), "") + " " + firstNonBlank(job.getDescription(), "");
        var m = java.util.regex.Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}").matcher(text);
        return m.find() ? m.group() : null;
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v.trim();
        }
        return "";
    }
}
