package com.applypilot.service;

import com.applypilot.model.CandidateProfile;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class ExperienceBuilderService {

    private final AiProviderService aiProviderService;
    private final NaturalVoiceAuditService voiceAuditService;
    private final ResumeParserService resumeParserService;

    public ExperienceBuilderService(AiProviderService aiProviderService,
                                    NaturalVoiceAuditService voiceAuditService,
                                    ResumeParserService resumeParserService) {
        this.aiProviderService = aiProviderService;
        this.voiceAuditService = voiceAuditService;
        this.resumeParserService = resumeParserService;
    }

    public record FormulatedResumeResult(
            String markdown,
            int naturalnessScore,
            List<String> flaggedCliches,
            List<String> extractedSkills,
            String providerUsed
    ) {}

    /**
     * Bonus feature: turns raw brain-dump notes ("what I actually worked on") into a structured,
     * human-sounding resume without AI clichés or fabricated metrics.
     */
    public FormulatedResumeResult formulateFromRawExperience(CandidateProfile profile) {
        String systemPrompt = """
                You are an experienced technical editor helping an engineer turn raw work notes into a clean Markdown resume.
                Rules:
                1. Write like a real human engineer — direct, concrete, varied sentence lengths.
                2. NEVER use AI buzzwords: spearheaded, leveraged, utilized, orchestrated, cutting-edge, robust, seamless, holistic, delve, results-driven, proven track record.
                3. NEVER invent metrics, job titles, companies, or skills not present in the user's notes or existing CV.
                4. Keep bullet points grounded in what they actually built, fixed, or shipped.
                """;

        String userPrompt = "Candidate Name: " + safe(profile.getFullName(), "Candidate") + "\n"
                + "Location: " + safe(profile.getLocation(), "Singapore") + "\n"
                + "Email: " + safe(profile.getEmail(), "") + "\n"
                + "Phone: " + safe(profile.getPhone(), "") + "\n"
                + "Existing CV Text:\n" + safe(profile.getRawCvText(), "(none uploaded)") + "\n\n"
                + "Raw Work Experience Notes:\n" + safe(profile.getRawExperienceDump(), "(none provided)") + "\n\n"
                + "Format as clean Markdown with Summary, Skills, and Experience sections.";

        AiProviderService.AiGeneration generated = aiProviderService.generateText(
                systemPrompt,
                userPrompt,
                () -> buildOfflineNaturalResume(profile)
        );

        NaturalVoiceAuditService.AuditResult audit = voiceAuditService.auditAndHumanize(generated.text());
        String combinedSource = safe(profile.getRawCvText(), "") + "\n" + safe(profile.getRawExperienceDump(), "") + "\n" + audit.deClichedText();
        List<String> skills = resumeParserService.extractSkills(combinedSource);

        return new FormulatedResumeResult(
                audit.deClichedText(),
                audit.naturalnessScore(),
                audit.flaggedPhrases(),
                skills,
                generated.providerUsed()
        );
    }

    private String buildOfflineNaturalResume(CandidateProfile profile) {
        String name = safe(profile.getFullName(), "Candidate");
        String location = safe(profile.getLocation(), "India");
        String email = safe(profile.getEmail(), "candidate@example.com");
        String phone = safe(profile.getPhone(), "");

        String rawNotes = safe(profile.getRawExperienceDump(), "");
        String rawCv = safe(profile.getRawCvText(), "");
        String combined = (rawNotes + "\n" + rawCv).trim();
        List<String> skills = resumeParserService.extractSkills(combined);
        int years = profile.getYearsOfExperience() != null && profile.getYearsOfExperience() > 0
                ? profile.getYearsOfExperience()
                : Math.max(3, resumeParserService.estimateYearsExperience(combined));

        StringBuilder md = new StringBuilder();
        md.append("# ").append(name).append("\n");
        md.append(location).append(" | ").append(email).append(" | ").append(phone).append("\n\n");

        md.append("## Summary\n");
        md.append("Software engineer with ").append(years)
                .append(" years of hands-on experience building and maintaining production services");
        if (!skills.isEmpty()) {
            md.append(" using ").append(skills.stream().limit(6).collect(Collectors.joining(", ")));
        }
        md.append(". Focused on reliable backend systems, practical architecture, and measurable latency or reliability improvements.\n\n");

        if (!skills.isEmpty()) {
            md.append("## Core Skills\n");
            md.append(String.join(" · ", skills)).append("\n\n");
        }

        md.append("## Experience\n");
        if (!rawNotes.isBlank()) {
            List<String> lines = Arrays.stream(rawNotes.split("\\r?\\n"))
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .toList();

            boolean sawHeader = false;
            for (String line : lines) {
                if (line.startsWith("#") || line.matches("^[A-Z][^\\n]{2,60}\\s*(\\||@|—|-).*\\d{4}.*")) {
                    md.append("\n### ").append(line.replaceFirst("^#+\\s*", "")).append("\n");
                    sawHeader = true;
                } else {
                    if (!sawHeader) {
                        md.append("### Recent Engineering Work\n");
                        sawHeader = true;
                    }
                    String cleanLine = line.replaceFirst("^[-*•]\\s*", "");
                    cleanLine = capitalizeFirst(cleanLine);
                    if (!cleanLine.endsWith(".")) {
                        cleanLine += ".";
                    }
                    md.append("- ").append(cleanLine).append("\n");
                }
            }
        } else if (!rawCv.isBlank()) {
            md.append(rawCv).append("\n");
        } else {
            md.append("- Add your raw work notes above so ApplyPilot can structure your real projects and outcomes.\n");
        }

        return md.toString().trim();
    }

    private String capitalizeFirst(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private String safe(String v, String fallback) {
        return (v == null || v.isBlank()) ? fallback : v.trim();
    }
}
