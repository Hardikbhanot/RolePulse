package com.applypilot.controller;

import com.applypilot.model.CandidateProfile;
import com.applypilot.repository.CandidateProfileRepository;
import com.applypilot.security.AuthContext;
import com.applypilot.service.ExperienceBuilderService;
import com.applypilot.service.NaturalVoiceAuditService;
import com.applypilot.service.ResumeParserService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/profile")
public class ProfileController {

    private final CandidateProfileRepository profileRepository;
    private final ResumeParserService resumeParserService;
    private final ExperienceBuilderService experienceBuilderService;
    private final NaturalVoiceAuditService voiceAuditService;

    public ProfileController(CandidateProfileRepository profileRepository,
                             ResumeParserService resumeParserService,
                             ExperienceBuilderService experienceBuilderService,
                             NaturalVoiceAuditService voiceAuditService) {
        this.profileRepository = profileRepository;
        this.resumeParserService = resumeParserService;
        this.experienceBuilderService = experienceBuilderService;
        this.voiceAuditService = voiceAuditService;
    }

    @GetMapping
    public CandidateProfile getProfile() {
        Long userId = AuthContext.requireUserId();
        return profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(() -> {
                    CandidateProfile p = new CandidateProfile();
                    p.setUserId(userId);
                    var claims = AuthContext.get();
                    if (claims != null) {
                        p.setFullName(claims.name());
                        p.setEmail(claims.email());
                    }
                    return p;
                });
    }

    @PutMapping
    public CandidateProfile saveProfile(@RequestBody CandidateProfile incoming) {
        Long userId = AuthContext.requireUserId();
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(() -> {
                    CandidateProfile p = new CandidateProfile();
                    p.setUserId(userId);
                    return p;
                });

        profile.setUserId(userId);
        profile.setFullName(incoming.getFullName());
        profile.setEmail(incoming.getEmail());
        profile.setPhone(incoming.getPhone());
        profile.setLocation(incoming.getLocation());
        profile.setYearsOfExperience(incoming.getYearsOfExperience());
        if (incoming.getRawCvText() != null) {
            profile.setRawCvText(incoming.getRawCvText());
        }
        if (incoming.getRawExperienceDump() != null) {
            profile.setRawExperienceDump(incoming.getRawExperienceDump());
        }
        if (incoming.getFormulatedResumeMarkdown() != null) {
            profile.setFormulatedResumeMarkdown(incoming.getFormulatedResumeMarkdown());
        }
        profile.setLinkedinUrl(incoming.getLinkedinUrl());
        profile.setGithubUrl(incoming.getGithubUrl());
        profile.setPortfolioUrl(incoming.getPortfolioUrl());
        profile.setWorkAuthorization(incoming.getWorkAuthorization());
        profile.setNoticePeriod(incoming.getNoticePeriod());
        profile.setExpectedSalary(incoming.getExpectedSalary());
        profile.setWillingToRelocate(incoming.getWillingToRelocate());
        if (incoming.getAdditionalContext() != null) {
            profile.setAdditionalContext(incoming.getAdditionalContext());
        }
        String combined = (nonNull(profile.getRawCvText()) + "\n"
                + nonNull(profile.getRawExperienceDump()) + "\n"
                + nonNull(profile.getFormulatedResumeMarkdown()));
        List<String> skills = resumeParserService.extractSkills(combined);
        profile.setExtractedSkills(String.join(", ", skills));
        return profileRepository.save(profile);
    }

    @PostMapping(value = "/upload-cv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadCv(@RequestParam("file") MultipartFile file) throws IOException {
        Long userId = AuthContext.requireUserId();
        String extractedText = resumeParserService.extractText(file);
        List<String> skills = resumeParserService.extractSkills(extractedText);
        int estYears = resumeParserService.estimateYearsExperience(extractedText);

        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(() -> {
                    CandidateProfile p = new CandidateProfile();
                    p.setUserId(userId);
                    return p;
                });
        profile.setUserId(userId);
        profile.setRawCvFilename(file.getOriginalFilename());
        profile.setRawCvText(extractedText);
        if (file.getOriginalFilename() != null && file.getOriginalFilename().toLowerCase().endsWith(".pdf")) {
            profile.setOriginalCvPdf(file.getBytes());
        }
        if (profile.getYearsOfExperience() == null && estYears > 0) {
            profile.setYearsOfExperience(estYears);
        }
        profile.setExtractedSkills(String.join(", ", skills));
        CandidateProfile saved = profileRepository.save(profile);

        return Map.of(
                "profile", saved,
                "extractedSkills", skills,
                "estimatedYears", estYears
        );
    }

    @PostMapping("/formulate-from-experience")
    public Map<String, Object> formulateFromExperience(@RequestBody(required = false) CandidateProfile incoming) {
        Long userId = AuthContext.requireUserId();
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(() -> {
                    CandidateProfile p = new CandidateProfile();
                    p.setUserId(userId);
                    return p;
                });
        profile.setUserId(userId);
        if (incoming != null) {
            if (incoming.getFullName() != null) profile.setFullName(incoming.getFullName());
            if (incoming.getEmail() != null) profile.setEmail(incoming.getEmail());
            if (incoming.getPhone() != null) profile.setPhone(incoming.getPhone());
            if (incoming.getLocation() != null) profile.setLocation(incoming.getLocation());
            if (incoming.getYearsOfExperience() != null) profile.setYearsOfExperience(incoming.getYearsOfExperience());
            if (incoming.getRawExperienceDump() != null) profile.setRawExperienceDump(incoming.getRawExperienceDump());
            if (incoming.getRawCvText() != null) profile.setRawCvText(incoming.getRawCvText());
        }

        ExperienceBuilderService.FormulatedResumeResult result =
                experienceBuilderService.formulateFromRawExperience(profile);
        profile.setFormulatedResumeMarkdown(result.markdown());
        profile.setExtractedSkills(String.join(", ", result.extractedSkills()));
        CandidateProfile saved = profileRepository.save(profile);

        return Map.of(
                "profile", saved,
                "naturalnessScore", result.naturalnessScore(),
                "flaggedCliches", result.flaggedCliches(),
                "providerUsed", result.providerUsed()
        );
    }

    @PostMapping("/audit-naturalness")
    public NaturalVoiceAuditService.AuditResult auditText(@RequestBody Map<String, String> payload) {
        return voiceAuditService.auditAndHumanize(payload.getOrDefault("text", ""));
    }

    private String nonNull(String s) {
        return s == null ? "" : s;
    }
}
