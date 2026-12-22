package com.applypilot.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "job_preferences")
public class JobPreference {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(columnDefinition = "TEXT")
    private String targetTitles;

    private String location;
    private String currency;
    private Integer minSalary;
    private Integer maxSalary;
    private Integer minExperienceYears;
    private Integer maxPostedHoursAgo;

    @Column(columnDefinition = "TEXT")
    private String enabledPortals;

    private String preferredVoice;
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

    public String getTargetTitles() { return targetTitles; }
    public void setTargetTitles(String targetTitles) { this.targetTitles = targetTitles; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }

    public Integer getMinSalary() { return minSalary; }
    public void setMinSalary(Integer minSalary) { this.minSalary = minSalary; }

    public Integer getMaxSalary() { return maxSalary; }
    public void setMaxSalary(Integer maxSalary) { this.maxSalary = maxSalary; }

    public Integer getMinExperienceYears() { return minExperienceYears; }
    public void setMinExperienceYears(Integer minExperienceYears) { this.minExperienceYears = minExperienceYears; }

    public Integer getMaxPostedHoursAgo() { return maxPostedHoursAgo; }
    public void setMaxPostedHoursAgo(Integer maxPostedHoursAgo) { this.maxPostedHoursAgo = maxPostedHoursAgo; }

    public String getEnabledPortals() { return enabledPortals; }
    public void setEnabledPortals(String enabledPortals) { this.enabledPortals = enabledPortals; }

    public String getPreferredVoice() { return preferredVoice; }
    public void setPreferredVoice(String preferredVoice) { this.preferredVoice = preferredVoice; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
