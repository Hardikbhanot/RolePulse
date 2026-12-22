package com.applypilot.controller;

import com.applypilot.model.AppUser;
import com.applypilot.model.CandidateProfile;
import com.applypilot.model.JobPreference;
import com.applypilot.repository.AppUserRepository;
import com.applypilot.repository.CandidateProfileRepository;
import com.applypilot.repository.JobPreferenceRepository;
import com.applypilot.security.AuthService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final long SEVEN_DAYS_SECONDS = 7 * 24 * 3600L;

    private final AppUserRepository userRepository;
    private final CandidateProfileRepository profileRepository;
    private final JobPreferenceRepository preferenceRepository;
    private final AuthService authService;

    public AuthController(AppUserRepository userRepository,
                          CandidateProfileRepository profileRepository,
                          JobPreferenceRepository preferenceRepository,
                          AuthService authService) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.preferenceRepository = preferenceRepository;
        this.authService = authService;
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody RegisterRequest req) {
        String email = req.email() == null ? "" : req.email().trim().toLowerCase();
        String name = req.name() == null ? "" : req.name().trim();
        String password = req.password() == null ? "" : req.password();

        if (name.isBlank() || email.isBlank() || !email.contains("@") || password.length() < 6) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Provide your name, a valid email, and a password of at least 6 characters."
            ));
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            return ResponseEntity.badRequest().body(Map.of("error", "An account with that email already exists."));
        }

        AppUser user = new AppUser();
        user.setName(name);
        user.setEmail(email);
        user.setPasswordHash(authService.hashPassword(password));
        AppUser savedUser = userRepository.save(user);

        // Initialize isolated empty profile & default preferences for this new user
        CandidateProfile profile = new CandidateProfile();
        profile.setUserId(savedUser.getId());
        profile.setFullName(savedUser.getName());
        profile.setEmail(savedUser.getEmail());
        profile.setYearsOfExperience(1);
        profileRepository.save(profile);

        JobPreference prefs = new JobPreference();
        prefs.setUserId(savedUser.getId());
        prefs.setTargetTitles("Software Engineer, Backend Engineer, Full Stack Engineer");
        prefs.setLocation("India");
        prefs.setCurrency("INR");
        prefs.setMinSalary(800000);
        prefs.setMaxSalary(2500000);
        prefs.setMinExperienceYears(1);
        prefs.setMaxPostedHoursAgo(24);
        prefs.setEnabledPortals("PUBLIC_FEED,LINKEDIN,NAUKRI,FOUNDIT,INDEED");
        prefs.setPreferredVoice("CONCISE_ENGINEERING");
        preferenceRepository.save(prefs);

        String token = authService.issueToken(savedUser, SEVEN_DAYS_SECONDS);
        return ResponseEntity.ok(Map.of(
                "token", token,
                "user", Map.of("id", savedUser.getId(), "name", savedUser.getName(), "email", savedUser.getEmail())
        ));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest req) {
        String email = req.email() == null ? "" : req.email().trim().toLowerCase();
        String password = req.password() == null ? "" : req.password();

        var userOpt = userRepository.findByEmailIgnoreCase(email);
        if (userOpt.isEmpty() || !authService.verifyPassword(password, userOpt.get().getPasswordHash())) {
            return ResponseEntity.status(401).body(Map.of("error", "Invalid email or password."));
        }
        AppUser user = userOpt.get();
        String token = authService.issueToken(user, SEVEN_DAYS_SECONDS);
        return ResponseEntity.ok(Map.of(
                "token", token,
                "user", Map.of("id", user.getId(), "name", user.getName(), "email", user.getEmail())
        ));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(@RequestHeader(value = "Authorization", required = false) String authHeader) {
        String token = (authHeader != null && authHeader.startsWith("Bearer ")) ? authHeader.substring(7).trim() : null;
        return authService.verifyToken(token)
                .<ResponseEntity<?>>map(c -> ResponseEntity.ok(Map.of("id", c.userId(), "name", c.name(), "email", c.email())))
                .orElseGet(() -> ResponseEntity.status(401).body(Map.of("error", "Not signed in.")));
    }

    public record RegisterRequest(String name, String email, String password) {}
    public record LoginRequest(String email, String password) {}
}
