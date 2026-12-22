package com.applypilot.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "application_records")
public class ApplicationRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false)
    private Long jobPostingId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JobPortal portal;

    private String company;
    private String roleTitle;
    private String recipientEmail;

    @Column(length = 1000)
    private String applyUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApplicationStatus status;

    private Integer matchScore;

    @Column(columnDefinition = "TEXT")
    private String tailoredResumeMarkdown;

    @Column(columnDefinition = "TEXT")
    private String coverLetterText;

    private Integer naturalnessScore;

    @Column(columnDefinition = "TEXT")
    private String aiClicheFlags;

    @Column(columnDefinition = "TEXT")
    private String tailoringNotes;

    private Boolean autoSubmitPermitted;

    @Column(columnDefinition = "TEXT")
    private String userNotes;

    private String storedResumePdfPath;
    private String storedResumeMdPath;

    @JsonIgnore
    @Column(columnDefinition = "BYTEA")
    private byte[] storedResumePdf;

    private Instant createdAt;
    private Instant updatedAt;
    private Instant appliedAt;

    @PrePersist
    public void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getJobPostingId() { return jobPostingId; }
    public void setJobPostingId(Long jobPostingId) { this.jobPostingId = jobPostingId; }

    public JobPortal getPortal() { return portal; }
    public void setPortal(JobPortal portal) { this.portal = portal; }

    public String getCompany() { return company; }
    public void setCompany(String company) { this.company = company; }

    public String getRoleTitle() { return roleTitle; }
    public void setRoleTitle(String roleTitle) { this.roleTitle = roleTitle; }

    public String getRecipientEmail() { return recipientEmail; }
    public void setRecipientEmail(String recipientEmail) { this.recipientEmail = recipientEmail; }

    public String getApplyUrl() { return applyUrl; }
    public void setApplyUrl(String applyUrl) { this.applyUrl = applyUrl; }

    public ApplicationStatus getStatus() { return status; }
    public void setStatus(ApplicationStatus status) { this.status = status; }

    public Integer getMatchScore() { return matchScore; }
    public void setMatchScore(Integer matchScore) { this.matchScore = matchScore; }

    public String getTailoredResumeMarkdown() { return tailoredResumeMarkdown; }
    public void setTailoredResumeMarkdown(String tailoredResumeMarkdown) { this.tailoredResumeMarkdown = tailoredResumeMarkdown; }

    public String getCoverLetterText() { return coverLetterText; }
    public void setCoverLetterText(String coverLetterText) { this.coverLetterText = coverLetterText; }

    public Integer getNaturalnessScore() { return naturalnessScore; }
    public void setNaturalnessScore(Integer naturalnessScore) { this.naturalnessScore = naturalnessScore; }

    public String getAiClicheFlags() { return aiClicheFlags; }
    public void setAiClicheFlags(String aiClicheFlags) { this.aiClicheFlags = aiClicheFlags; }

    public String getTailoringNotes() { return tailoringNotes; }
    public void setTailoringNotes(String tailoringNotes) { this.tailoringNotes = tailoringNotes; }

    public Boolean getAutoSubmitPermitted() { return autoSubmitPermitted; }
    public void setAutoSubmitPermitted(Boolean autoSubmitPermitted) { this.autoSubmitPermitted = autoSubmitPermitted; }

    public String getUserNotes() { return userNotes; }
    public void setUserNotes(String userNotes) { this.userNotes = userNotes; }

    public String getStoredResumePdfPath() { return storedResumePdfPath; }
    public void setStoredResumePdfPath(String storedResumePdfPath) { this.storedResumePdfPath = storedResumePdfPath; }

    public String getStoredResumeMdPath() { return storedResumeMdPath; }
    public void setStoredResumeMdPath(String storedResumeMdPath) { this.storedResumeMdPath = storedResumeMdPath; }

    public byte[] getStoredResumePdf() { return storedResumePdf; }
    public void setStoredResumePdf(byte[] storedResumePdf) { this.storedResumePdf = storedResumePdf; }

    public boolean isHasStoredPdf() {
        return storedResumePdf != null && storedResumePdf.length > 0;
    }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    public Instant getAppliedAt() { return appliedAt; }
    public void setAppliedAt(Instant appliedAt) { this.appliedAt = appliedAt; }
}
