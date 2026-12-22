package com.applypilot.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "job_postings", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"userId", "portal", "externalKey"})
})
public class JobPosting {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false)
    private String externalKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JobPortal portal;

    private String portalDomain;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private String company;

    private String location;
    private Integer salaryMin;
    private Integer salaryMax;
    private String salaryDisplay;
    private Integer postedHoursAgo;
    private Integer requiredExperienceYears;

    @Column(nullable = false, length = 1000)
    private String applyUrl;

    private String sourceMethod;

    @Enumerated(EnumType.STRING)
    private PortalSafetyMode safetyMode;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(columnDefinition = "TEXT")
    private String requiredSkills;

    private Integer matchScore;

    @Column(columnDefinition = "TEXT")
    private String matchReason;

    @Column(columnDefinition = "TEXT")
    private String matchedSkills;

    @Column(columnDefinition = "TEXT")
    private String missingSkills;

    private String recommendedAction;
    private Boolean suitable;
    private String recipientEmail;
    private Instant discoveredAt;

    @PrePersist
    public void onCreate() {
        if (this.discoveredAt == null) {
            this.discoveredAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getExternalKey() { return externalKey; }
    public void setExternalKey(String externalKey) { this.externalKey = externalKey; }

    public JobPortal getPortal() { return portal; }
    public void setPortal(JobPortal portal) { this.portal = portal; }

    public String getPortalDomain() { return portalDomain; }
    public void setPortalDomain(String portalDomain) { this.portalDomain = portalDomain; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getCompany() { return company; }
    public void setCompany(String company) { this.company = company; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public Integer getSalaryMin() { return salaryMin; }
    public void setSalaryMin(Integer salaryMin) { this.salaryMin = salaryMin; }

    public Integer getSalaryMax() { return salaryMax; }
    public void setSalaryMax(Integer salaryMax) { this.salaryMax = salaryMax; }

    public String getSalaryDisplay() { return salaryDisplay; }
    public void setSalaryDisplay(String salaryDisplay) { this.salaryDisplay = salaryDisplay; }

    public Integer getPostedHoursAgo() { return postedHoursAgo; }
    public void setPostedHoursAgo(Integer postedHoursAgo) { this.postedHoursAgo = postedHoursAgo; }

    public Integer getRequiredExperienceYears() { return requiredExperienceYears; }
    public void setRequiredExperienceYears(Integer requiredExperienceYears) { this.requiredExperienceYears = requiredExperienceYears; }

    public String getApplyUrl() { return applyUrl; }
    public void setApplyUrl(String applyUrl) { this.applyUrl = applyUrl; }

    public String getSourceMethod() { return sourceMethod; }
    public void setSourceMethod(String sourceMethod) { this.sourceMethod = sourceMethod; }

    public PortalSafetyMode getSafetyMode() { return safetyMode; }
    public void setSafetyMode(PortalSafetyMode safetyMode) { this.safetyMode = safetyMode; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getRequiredSkills() { return requiredSkills; }
    public void setRequiredSkills(String requiredSkills) { this.requiredSkills = requiredSkills; }

    public Integer getMatchScore() { return matchScore; }
    public void setMatchScore(Integer matchScore) { this.matchScore = matchScore; }

    public String getMatchReason() { return matchReason; }
    public void setMatchReason(String matchReason) { this.matchReason = matchReason; }

    public String getMatchedSkills() { return matchedSkills; }
    public void setMatchedSkills(String matchedSkills) { this.matchedSkills = matchedSkills; }

    public String getMissingSkills() { return missingSkills; }
    public void setMissingSkills(String missingSkills) { this.missingSkills = missingSkills; }

    public String getRecommendedAction() { return recommendedAction; }
    public void setRecommendedAction(String recommendedAction) { this.recommendedAction = recommendedAction; }

    public Boolean getSuitable() { return suitable; }
    public void setSuitable(Boolean suitable) { this.suitable = suitable; }

    public String getRecipientEmail() { return recipientEmail; }
    public void setRecipientEmail(String recipientEmail) { this.recipientEmail = recipientEmail; }

    public Instant getDiscoveredAt() { return discoveredAt; }
    public void setDiscoveredAt(Instant discoveredAt) { this.discoveredAt = discoveredAt; }
}
