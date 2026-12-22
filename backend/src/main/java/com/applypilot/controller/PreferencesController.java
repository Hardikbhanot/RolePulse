package com.applypilot.controller;

import com.applypilot.model.JobPreference;
import com.applypilot.repository.JobPreferenceRepository;
import com.applypilot.security.AuthContext;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/preferences")
public class PreferencesController {

    private final JobPreferenceRepository preferenceRepository;

    public PreferencesController(JobPreferenceRepository preferenceRepository) {
        this.preferenceRepository = preferenceRepository;
    }

    @GetMapping
    public JobPreference getPreferences() {
        Long userId = AuthContext.requireUserId();
        return preferenceRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(() -> {
                    JobPreference pref = new JobPreference();
                    pref.setUserId(userId);
                    pref.setTargetTitles("Software Engineer, Backend Engineer, Full Stack Engineer");
                    pref.setLocation("India");
                    pref.setCurrency("INR");
                    pref.setMinSalary(800000);
                    pref.setMaxSalary(2500000);
                    pref.setMinExperienceYears(1);
                    pref.setMaxPostedHoursAgo(24);
                    pref.setEnabledPortals("PUBLIC_FEED,LINKEDIN,NAUKRI,FOUNDIT,INDEED");
                    return pref;
                });
    }

    @PutMapping
    public JobPreference updatePreferences(@RequestBody JobPreference incoming) {
        Long userId = AuthContext.requireUserId();
        JobPreference pref = preferenceRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(() -> {
                    JobPreference p = new JobPreference();
                    p.setUserId(userId);
                    return p;
                });
        pref.setUserId(userId);
        pref.setTargetTitles(incoming.getTargetTitles());
        pref.setLocation(incoming.getLocation());
        pref.setCurrency(incoming.getCurrency() != null ? incoming.getCurrency() : "INR");
        pref.setMinSalary(incoming.getMinSalary());
        pref.setMaxSalary(incoming.getMaxSalary());
        pref.setMinExperienceYears(incoming.getMinExperienceYears());
        pref.setMaxPostedHoursAgo(incoming.getMaxPostedHoursAgo());
        pref.setEnabledPortals(incoming.getEnabledPortals());
        pref.setPreferredVoice(incoming.getPreferredVoice());
        return preferenceRepository.save(pref);
    }
}
