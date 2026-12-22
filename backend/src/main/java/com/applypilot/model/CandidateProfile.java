package com.applypilot.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "candidate_profiles")
public class CandidateProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    private String fullName;
    private String email;
    private String phone;
    private String location;
    private Integer yearsOfExperience;
    private String rawCvFilename;

    @Column(columnDefinition = "TEXT")
    private String rawCvText;

    @Column(columnDefinition = "TEXT")
    private String rawExperienceDump;

    @Column(columnDefinition = "TEXT")
    private String formulatedResumeMarkdown;

    @Column(columnDefinition = "TEXT")
    private String extractedSkills;

    private String linkedinUrl;
    private String githubUrl;
    private String portfolioUrl;
    private String workAuthorization;
    private String noticePeriod;
    private String expectedSalary;
    private String willingToRelocate;

    @Column(columnDefinition = "TEXT")
    private String additionalContext;

    @JsonIgnore
    @Column(columnDefinition = "BYTEA")
    private byte[] originalCvPdf;

    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    public void touch() {
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public Integer getYearsOfExperience() { return yearsOfExperience; }
    public void setYearsOfExperience(Integer yearsOfExperience) { this.yearsOfExperience = yearsOfExperience; }

    public String getRawCvFilename() { return rawCvFilename; }
    public void setRawCvFilename(String rawCvFilename) { this.rawCvFilename = rawCvFilename; }

    public String getRawCvText() { return rawCvText; }
    public void setRawCvText(String rawCvText) { this.rawCvText = rawCvText; }

    public String getRawExperienceDump() { return rawExperienceDump; }
    public void setRawExperienceDump(String rawExperienceDump) { this.rawExperienceDump = rawExperienceDump; }

    public String getFormulatedResumeMarkdown() { return formulatedResumeMarkdown; }
    public void setFormulatedResumeMarkdown(String formulatedResumeMarkdown) { this.formulatedResumeMarkdown = formulatedResumeMarkdown; }

    public String getExtractedSkills() { return extractedSkills; }
    public void setExtractedSkills(String extractedSkills) { this.extractedSkills = extractedSkills; }

    public String getLinkedinUrl() { return linkedinUrl; }
    public void setLinkedinUrl(String linkedinUrl) { this.linkedinUrl = linkedinUrl; }

    public String getGithubUrl() { return githubUrl; }
    public void setGithubUrl(String githubUrl) { this.githubUrl = githubUrl; }

    public String getPortfolioUrl() { return portfolioUrl; }
    public void setPortfolioUrl(String portfolioUrl) { this.portfolioUrl = portfolioUrl; }

    public String getWorkAuthorization() { return workAuthorization; }
    public void setWorkAuthorization(String workAuthorization) { this.workAuthorization = workAuthorization; }

    public String getNoticePeriod() { return noticePeriod; }
    public void setNoticePeriod(String noticePeriod) { this.noticePeriod = noticePeriod; }

    public String getExpectedSalary() { return expectedSalary; }
    public void setExpectedSalary(String expectedSalary) { this.expectedSalary = expectedSalary; }

    public String getWillingToRelocate() { return willingToRelocate; }
    public void setWillingToRelocate(String willingToRelocate) { this.willingToRelocate = willingToRelocate; }

    public String getAdditionalContext() { return additionalContext; }
    public void setAdditionalContext(String additionalContext) { this.additionalContext = additionalContext; }

    public byte[] getOriginalCvPdf() { return originalCvPdf; }
    public void setOriginalCvPdf(byte[] originalCvPdf) { this.originalCvPdf = originalCvPdf; }

    public boolean isHasOriginalCvPdf() { return originalCvPdf != null && originalCvPdf.length > 0; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
