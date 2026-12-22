package com.applypilot.controller;

import com.applypilot.model.ApplicationRecord;
import com.applypilot.model.ApplicationStatus;
import com.applypilot.model.CandidateProfile;
import com.applypilot.model.JobPortal;
import com.applypilot.repository.ApplicationRecordRepository;
import com.applypilot.repository.CandidateProfileRepository;
import com.applypilot.security.AuthContext;
import com.applypilot.service.ApplicationWorkflowService;
import com.applypilot.service.GmailIntegrationService;
import com.applypilot.service.ResumePdfService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/applications")
public class ApplicationController {

    private final ApplicationRecordRepository applicationRecordRepository;
    private final CandidateProfileRepository profileRepository;
    private final ApplicationWorkflowService workflowService;
    private final ResumePdfService resumePdfService;
    private final GmailIntegrationService gmailService;

    public ApplicationController(ApplicationRecordRepository applicationRecordRepository,
                                 CandidateProfileRepository profileRepository,
                                 ApplicationWorkflowService workflowService,
                                 ResumePdfService resumePdfService,
                                 GmailIntegrationService gmailService) {
        this.applicationRecordRepository = applicationRecordRepository;
        this.profileRepository = profileRepository;
        this.workflowService = workflowService;
        this.resumePdfService = resumePdfService;
        this.gmailService = gmailService;
    }

    @GetMapping
    public List<ApplicationRecord> listAll() {
        Long userId = AuthContext.requireUserId();
        return applicationRecordRepository.findByUserIdOrderByUpdatedAtDesc(userId);
    }

    @GetMapping("/by-portal")
    public Map<JobPortal, List<ApplicationRecord>> listGroupedByPortal() {
        Long userId = AuthContext.requireUserId();
        List<ApplicationRecord> all = applicationRecordRepository.findByUserIdOrderByUpdatedAtDesc(userId);
        Map<JobPortal, List<ApplicationRecord>> grouped = new LinkedHashMap<>();
        for (JobPortal portal : JobPortal.values()) {
            grouped.put(portal, new ArrayList<>());
        }
        for (ApplicationRecord rec : all) {
            grouped.computeIfAbsent(rec.getPortal(), k -> new ArrayList<>()).add(rec);
        }
        return grouped;
    }

    @PostMapping("/prepare/{jobId}")
    public ApplicationRecord prepareOne(@PathVariable Long jobId,
                                        @RequestParam(defaultValue = "false") boolean autoSubmitIfPermitted) {
        Long userId = AuthContext.requireUserId();
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);
        return workflowService.prepareTailoredApplication(userId, jobId, profile, autoSubmitIfPermitted);
    }

    @PostMapping("/prepare-batch")
    public List<ApplicationRecord> prepareBatch(@RequestBody BatchPrepareRequest req) {
        Long userId = AuthContext.requireUserId();
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);
        return req.jobIds().stream()
                .map(id -> workflowService.prepareTailoredApplication(userId, id, profile, req.autoSubmitIfPermitted()))
                .collect(Collectors.toList());
    }

    @PatchMapping("/{id}/status")
    public ApplicationRecord updateStatus(@PathVariable Long id, @RequestBody StatusUpdateRequest req) {
        Long userId = AuthContext.requireUserId();
        return workflowService.updateStatus(userId, id, req.status(), req.userNotes());
    }

    @PutMapping("/{id}/draft")
    public ApplicationRecord editDraft(@PathVariable Long id, @RequestBody DraftUpdateRequest req) {
        Long userId = AuthContext.requireUserId();
        ApplicationRecord record = applicationRecordRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + id));
        if (req.tailoredResumeMarkdown() != null) {
            record.setTailoredResumeMarkdown(req.tailoredResumeMarkdown());
        }
        if (req.coverLetterText() != null) {
            record.setCoverLetterText(req.coverLetterText());
        }
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);
        ApplicationRecord saved = applicationRecordRepository.save(record);
        return workflowService.persistStoredResumeFiles(saved, profile);
    }

    @GetMapping("/{id}/resume-pdf")
    public ResponseEntity<Resource> downloadResumePdf(@PathVariable Long id) throws IOException {
        Long userId = AuthContext.requireUserId();
        ApplicationRecord record = applicationRecordRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + id));
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);

        byte[] pdfBytes = (resumePdfService.isUseOriginalForAll() && resumePdfService.getUserOriginalPdfBytes(profile).isPresent())
                ? resumePdfService.getUserOriginalPdfBytes(profile).get()
                : record.getStoredResumePdf();
        if (pdfBytes == null || pdfBytes.length == 0) {
            record = workflowService.persistStoredResumeFiles(record, profile);
            pdfBytes = record.getStoredResumePdf();
        }
        if (pdfBytes == null || pdfBytes.length == 0) {
            pdfBytes = resumePdfService.renderPdfBytes(record.getTailoredResumeMarkdown());
        }

        String safeName = Optional.ofNullable(profile.getFullName()).filter(s -> !s.isBlank()).orElse("Candidate")
                .replaceAll("[^a-zA-Z0-9_-]", "_");
        String safeCompany = Optional.ofNullable(record.getCompany()).orElse("Company").replaceAll("[^a-zA-Z0-9_-]", "_");
        String filename = (resumePdfService.isUseOriginalForAll() && resumePdfService.getUserOriginalPdfBytes(profile).isPresent())
                ? safeName + "_Resume.pdf"
                : safeName + "_" + safeCompany + "_Resume.pdf";

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(new ByteArrayResource(pdfBytes));
    }

    @PostMapping("/{id}/gmail-draft")
    public ResponseEntity<Map<String, Object>> createServerSideGmailDraft(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body) throws Exception {
        Long userId = AuthContext.requireUserId();
        ApplicationRecord record = applicationRecordRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + id));
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);
        String recipientEmail = body != null ? body.getOrDefault("recipientEmail", "") : "";
        try {
            return ResponseEntity.ok(gmailService.createServerSideGmailDraft(userId, record, recipientEmail, profile));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("created", false, "error", e.getMessage()));
        }
    }

    @GetMapping("/{id}/resume-md")
    public ResponseEntity<Resource> downloadResumeMarkdown(@PathVariable Long id) {
        Long userId = AuthContext.requireUserId();
        ApplicationRecord record = applicationRecordRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + id));
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);
        byte[] mdBytes = Optional.ofNullable(record.getTailoredResumeMarkdown())
                .orElse("")
                .getBytes(StandardCharsets.UTF_8);

        String safeName = Optional.ofNullable(profile.getFullName()).filter(s -> !s.isBlank()).orElse("Candidate")
                .replaceAll("[^a-zA-Z0-9_-]", "_");
        String safeCompany = Optional.ofNullable(record.getCompany()).orElse("Company").replaceAll("[^a-zA-Z0-9_-]", "_");
        String filename = safeName + "_" + safeCompany + "_Resume.md";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.TEXT_MARKDOWN)
                .body(new ByteArrayResource(mdBytes));
    }

    @PostMapping("/{id}/launch-assist")
    public Map<String, Object> launchPlaywrightAssist(@PathVariable Long id) throws IOException {
        Long userId = AuthContext.requireUserId();
        ApplicationRecord record = applicationRecordRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + id));
        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseGet(CandidateProfile::new);

        record = workflowService.persistStoredResumeFiles(record, profile);
        Path pdfPath = record.getStoredResumePdfPath() != null
                ? Path.of(record.getStoredResumePdfPath())
                : resumePdfService.exportTailoredResumePdf(record.getId(), record.getCompany(), record.getTailoredResumeMarkdown(), profile);
        Path coverPath = pdfPath.getParent().resolve("cover-" + record.getId() + ".txt");
        Files.writeString(coverPath, Optional.ofNullable(record.getCoverLetterText()).orElse(""), StandardCharsets.UTF_8);

        Path workerDir = resolvePlaywrightWorkerDir();
        Path scriptPath = workerDir.resolve("assist-apply.mjs");
        if (!Files.exists(scriptPath)) {
            return Map.of(
                    "launched", false,
                    "error", "Playwright worker script not found at " + scriptPath
            );
        }

        List<String> cmd = new ArrayList<>(List.of(
                "node",
                scriptPath.toString(),
                "--url", record.getApplyUrl(),
                "--portal", record.getPortal().name(),
                "--resumePdf", pdfPath.toString(),
                "--coverFile", coverPath.toString(),
                "--name", Optional.ofNullable(profile.getFullName()).orElse(""),
                "--email", Optional.ofNullable(profile.getEmail()).orElse(""),
                "--phone", Optional.ofNullable(profile.getPhone()).orElse("")
        ));

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(workerDir.toFile());
        pb.redirectErrorStream(true);
        Path logFile = pdfPath.getParent().resolve("assist-" + record.getId() + ".log");
        pb.redirectOutput(logFile.toFile());
        pb.start();

        return Map.of(
                "launched", true,
                "portal", record.getPortal().name(),
                "applyUrl", record.getApplyUrl(),
                "resumePdfPath", pdfPath.toString(),
                "logFile", logFile.toString(),
                "message", "Chrome launched via Playwright in isolated " + record.getPortal().name()
                        + " profile. Standard fields & PDF will pre-fill if detected; review & click Submit manually."
        );
    }

    private Path resolvePlaywrightWorkerDir() {
        Path direct = Path.of("playwright-worker").toAbsolutePath().normalize();
        if (Files.exists(direct.resolve("assist-apply.mjs"))) {
            return direct;
        }
        return Path.of("..").resolve("playwright-worker").toAbsolutePath().normalize();
    }

    public record BatchPrepareRequest(List<Long> jobIds, boolean autoSubmitIfPermitted) {}
    public record StatusUpdateRequest(ApplicationStatus status, String userNotes) {}
    public record DraftUpdateRequest(String tailoredResumeMarkdown, String coverLetterText) {}
}
