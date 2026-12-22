package com.applypilot.service;

import com.applypilot.model.ApplicationRecord;
import com.applypilot.model.CandidateProfile;
import com.applypilot.repository.ApplicationRecordRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class ExtensionAutofillService {

    private final AiProviderService aiProviderService;
    private final NaturalVoiceAuditService voiceAuditService;
    private final ApplicationRecordRepository applicationRecordRepository;
    private final ObjectMapper objectMapper;

    public ExtensionAutofillService(AiProviderService aiProviderService,
                                    NaturalVoiceAuditService voiceAuditService,
                                    ApplicationRecordRepository applicationRecordRepository,
                                    ObjectMapper objectMapper) {
        this.aiProviderService = aiProviderService;
        this.voiceAuditService = voiceAuditService;
        this.applicationRecordRepository = applicationRecordRepository;
        this.objectMapper = objectMapper;
    }

    public record DomField(
            String fieldId,
            String tagName,
            String inputType,
            String name,
            String label,
            String placeholder,
            boolean required,
            List<String> options
    ) {}

    public record FilledFieldPlan(
            String fieldId,
            String label,
            String value,
            String status, // FILLED_PROFILE, FILLED_AI, NEEDS_USER_INPUT, FILE_MANUAL_PDF
            String reason
    ) {}

    public record AutofillPlanResponse(
            String pageUrl,
            String pageTitle,
            String providerUsed,
            Long matchedApplicationId,
            String resumePdfDownloadUrl,
            List<FilledFieldPlan> fields
    ) {}

    public AutofillPlanResponse planAutofill(Long userId, String pageUrl, String pageTitle,
                                             List<DomField> domFields, CandidateProfile profile) {
        Optional<ApplicationRecord> matchingApp = findMatchingApplication(userId, pageUrl);
        String coverLetter = matchingApp.map(ApplicationRecord::getCoverLetterText).orElse("");
        Long appId = matchingApp.map(ApplicationRecord::getId).orElse(null);

        List<FilledFieldPlan> results = new ArrayList<>();
        List<DomField> aiCandidates = new ArrayList<>();

        for (DomField field : domFields) {
            if ("file".equalsIgnoreCase(field.inputType())) {
                results.add(new FilledFieldPlan(
                        field.fieldId(),
                        displayLabel(field),
                        "",
                        "FILE_MANUAL_PDF",
                        appId != null
                                ? "Browsers block extensions from setting file inputs automatically — click 'Download Tailored PDF' in popup and drop it here."
                                : "Attach your tailored resume PDF manually (browser security blocks silent file uploads)."
                ));
                continue;
            }

            Optional<FilledFieldPlan> direct = tryDeterministicMatch(field, profile, coverLetter, pageTitle);
            if (direct.isPresent()) {
                results.add(direct.get());
            } else {
                aiCandidates.add(field);
            }
        }

        String providerUsed = "DETERMINISTIC";
        if (!aiCandidates.isEmpty()) {
            AiBatchResult batch = resolveWithAiAndKnowledge(pageUrl, pageTitle, aiCandidates, profile, coverLetter);
            providerUsed = batch.providerUsed();
            results.addAll(batch.plans());
        }

        return new AutofillPlanResponse(
                pageUrl,
                pageTitle,
                providerUsed,
                appId,
                appId != null ? "http://localhost:8080/api/applications/" + appId + "/resume-pdf" : null,
                results
        );
    }

    private Optional<FilledFieldPlan> tryDeterministicMatch(DomField f, CandidateProfile p,
                                                            String tailoredCoverLetter, String pageTitle) {
        String key = (safe(f.label()) + " " + safe(f.name()) + " " + safe(f.placeholder())).toLowerCase();
        String fullName = safe(p.getFullName());
        String[] parts = fullName.isBlank() ? new String[0] : fullName.split("\\s+");
        String firstName = parts.length > 0 ? parts[0] : "";
        String lastName = parts.length > 1 ? String.join(" ", Arrays.copyOfRange(parts, 1, parts.length)) : "";

        if (matchesAny(key, "first name", "first_name", "firstname", "given name", "given-name")) {
            return presentOrSkip(f, firstName, "Matched First Name from profile");
        }
        if (matchesAny(key, "last name", "last_name", "lastname", "family name", "family-name", "surname")) {
            return presentOrSkip(f, lastName, "Matched Last Name from profile");
        }
        if (matchesAny(key, "full name", "your name", "candidate name") || key.trim().equals("name")) {
            return presentOrSkip(f, fullName, "Matched Full Name from profile");
        }
        if (matchesAny(key, "email", "e-mail")) {
            return presentOrSkip(f, safe(p.getEmail()), "Matched Email from profile");
        }
        if (matchesAny(key, "phone", "mobile", "telephone", "contact number")) {
            return presentOrSkip(f, safe(p.getPhone()), "Matched Phone from profile");
        }
        if (matchesAny(key, "linkedin")) {
            return presentOrSkip(f, safe(p.getLinkedinUrl()), "Matched LinkedIn URL from profile");
        }
        if (matchesAny(key, "github")) {
            return presentOrSkip(f, safe(p.getGithubUrl()), "Matched GitHub URL from profile");
        }
        if (matchesAny(key, "portfolio", "personal site", "website", "blog")) {
            return presentOrSkip(f, safe(p.getPortfolioUrl(), safe(p.getGithubUrl())), "Matched Portfolio/GitHub URL");
        }
        if (matchesAny(key, "city", "location", "current address", "where are you based", "country")) {
            return presentOrOption(f, safe(p.getLocation()), "Matched Location from profile");
        }
        if (matchesAny(key, "expected salary", "salary expectation", "desired salary", "compensation")) {
            return presentOrSkip(f, safe(p.getExpectedSalary()), "Matched Expected Salary from profile");
        }
        if (matchesAny(key, "notice period", "when can you start", "earliest start", "availability")) {
            return presentOrOption(f, safe(p.getNoticePeriod()), "Matched Notice Period from profile");
        }
        if (matchesAny(key, "years of experience", "total experience", "how many years")) {
            String yrs = p.getYearsOfExperience() != null ? String.valueOf(p.getYearsOfExperience()) : "";
            return presentOrOption(f, yrs, "Matched Years of Experience from profile");
        }
        if (matchesAny(key, "relocat")) {
            return presentOrOption(f, safe(p.getWillingToRelocate()), "Matched Relocation preference");
        }
        if (matchesAny(key, "authorized", "authorised", "work authorization", "visa", "sponsorship", "right to work")) {
            return presentOrOption(f, safe(p.getWorkAuthorization()), "Matched Work Authorization from profile");
        }
        if (matchesAny(key, "cover letter", "cover_letter")) {
            String letter = !tailoredCoverLetter.isBlank()
                    ? tailoredCoverLetter
                    : buildGroundedSummary(p, pageTitle);
            return presentOrSkip(f, letter, "Filled natural cover letter grounded in your real experience");
        }
        return Optional.empty();
    }

    private record AiBatchResult(String providerUsed, List<FilledFieldPlan> plans) {}

    private AiBatchResult resolveWithAiAndKnowledge(String pageUrl, String pageTitle,
                                                    List<DomField> fields, CandidateProfile p,
                                                    String coverLetter) {
        String systemPrompt = """
                You are ApplyPilot's form-filling assistant running inside the user's own browser.
                Given a list of unrecognized job application form fields and the candidate's real knowledge base,
                return a JSON array of objects: [{"fieldId": "...", "value": "...", "status": "FILLED_AI" | "NEEDS_USER_INPUT", "reason": "..."}].
                STRICT RULES:
                1. NEVER invent personal facts (citizenship IDs, dates of birth, exact GPA, non-existent skills). If the profile does not contain the answer, set status="NEEDS_USER_INPUT" and value="".
                2. For <select> fields with options, pick ONLY one of the exact strings in "options" if confident, else NEEDS_USER_INPUT.
                3. For open-ended engineering/motivation textareas, write concise, natural human prose grounded strictly in the candidate's real experience notes (no AI clichés like spearheaded, leveraged, cutting-edge, delve).
                4. Return ONLY valid JSON array, no markdown fences.
                """;

        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("Page Title: ").append(safe(pageTitle)).append("\n");
        userPrompt.append("Page URL: ").append(safe(pageUrl)).append("\n\n");
        userPrompt.append("Candidate Knowledge Base:\n");
        userPrompt.append("- Name: ").append(safe(p.getFullName())).append("\n");
        userPrompt.append("- Location: ").append(safe(p.getLocation())).append("\n");
        userPrompt.append("- Years of experience: ").append(p.getYearsOfExperience()).append("\n");
        userPrompt.append("- Work authorization: ").append(safe(p.getWorkAuthorization())).append("\n");
        userPrompt.append("- Notice period: ").append(safe(p.getNoticePeriod())).append("\n");
        userPrompt.append("- Expected salary: ").append(safe(p.getExpectedSalary())).append("\n");
        userPrompt.append("- Willing to relocate: ").append(safe(p.getWillingToRelocate())).append("\n");
        userPrompt.append("- Skills: ").append(safe(p.getExtractedSkills())).append("\n");
        userPrompt.append("- Additional context about user: ").append(safe(p.getAdditionalContext())).append("\n");
        userPrompt.append("- Raw work experience notes:\n").append(safe(p.getRawExperienceDump())).append("\n");
        if (!coverLetter.isBlank()) {
            userPrompt.append("- Tailored cover letter:\n").append(coverLetter).append("\n");
        }
        userPrompt.append("\nForm Fields JSON:\n");
        try {
            userPrompt.append(objectMapper.writeValueAsString(fields));
        } catch (Exception e) {
            userPrompt.append("[]");
        }

        AiProviderService.AiGeneration gen = aiProviderService.generateText(
                systemPrompt,
                userPrompt.toString(),
                () -> offlineAiFieldMappingJson(fields, p, pageTitle)
        );

        List<FilledFieldPlan> parsed = parseAiResponse(gen.text(), fields);
        return new AiBatchResult(gen.providerUsed(), parsed);
    }

    private List<FilledFieldPlan> parseAiResponse(String rawJson, List<DomField> fields) {
        Map<String, DomField> byId = new HashMap<>();
        for (DomField f : fields) byId.put(f.fieldId(), f);

        List<FilledFieldPlan> out = new ArrayList<>();
        try {
            String cleaned = rawJson.trim()
                    .replaceFirst("^```json\\s*", "")
                    .replaceFirst("^```\\s*", "")
                    .replaceFirst("```$", "")
                    .trim();
            JsonNode arr = objectMapper.readTree(cleaned);
            if (arr.isArray()) {
                for (JsonNode item : arr) {
                    String id = item.path("fieldId").asText("");
                    DomField orig = byId.get(id);
                    if (orig == null) continue;
                    String val = item.path("value").asText("");
                    String status = item.path("status").asText("NEEDS_USER_INPUT");
                    String reason = item.path("reason").asText("");
                    if (!val.isBlank() && "textarea".equalsIgnoreCase(orig.tagName())) {
                        val = voiceAuditService.auditAndHumanize(val).deClichedText();
                    }
                    out.add(new FilledFieldPlan(id, displayLabel(orig), val, status, reason));
                    byId.remove(id);
                }
            }
        } catch (Exception ignored) {
        }

        // Any remaining fields not returned by AI
        for (DomField remaining : byId.values()) {
            out.add(new FilledFieldPlan(
                    remaining.fieldId(),
                    displayLabel(remaining),
                    "",
                    "NEEDS_USER_INPUT",
                    "Custom question — please review and answer manually."
            ));
        }
        return out;
    }

    private String offlineAiFieldMappingJson(List<DomField> fields, CandidateProfile p, String pageTitle) {
        List<Map<String, String>> plans = new ArrayList<>();
        for (DomField f : fields) {
            String q = (safe(f.label()) + " " + safe(f.placeholder()) + " " + safe(f.name())).toLowerCase();
            String val = "";
            String status = "NEEDS_USER_INPUT";
            String reason = "No direct match in knowledge base — review manually.";

            if ("textarea".equalsIgnoreCase(f.tagName()) && matchesAny(q, "why", "interest", "about yourself", "summary", "additional", "project", "experience", "note")) {
                val = buildGroundedSummary(p, pageTitle);
                status = "FILLED_AI";
                reason = "Drafted grounded human summary from your experience notes & additional context.";
            } else if (f.options() != null && !f.options().isEmpty()) {
                Optional<String> opt = bestOptionMatch(f.options(), q, p);
                if (opt.isPresent()) {
                    val = opt.get();
                    status = "FILLED_AI";
                    reason = "Matched dropdown option against your profile.";
                }
            } else if (matchesAny(q, "pronoun", "how did you hear")) {
                if (matchesAny(q, "how did you hear")) {
                    val = "Company Careers Page";
                    status = "FILLED_AI";
                    reason = "Default source attribution.";
                }
            }

            plans.add(Map.of(
                    "fieldId", f.fieldId(),
                    "value", val,
                    "status", status,
                    "reason", reason
            ));
        }
        try {
            return objectMapper.writeValueAsString(plans);
        } catch (Exception e) {
            return "[]";
        }
    }

    private Optional<String> bestOptionMatch(List<String> options, String q, CandidateProfile p) {
        String candidateText = (safe(p.getWorkAuthorization()) + " " + safe(p.getWillingToRelocate()) + " "
                + safe(p.getLocation()) + " " + safe(p.getNoticePeriod())).toLowerCase();
        if (matchesAny(q, "authorized", "authorised", "legally", "relocat", "singapore")) {
            for (String opt : options) {
                if (opt.trim().equalsIgnoreCase("yes") && candidateText.contains("yes") || candidateText.contains("citizen") || candidateText.contains("pass")) {
                    return Optional.of(opt);
                }
            }
        }
        for (String opt : options) {
            String low = opt.trim().toLowerCase();
            if (!low.isBlank() && !low.contains("select") && candidateText.contains(low)) {
                return Optional.of(opt);
            }
        }
        return Optional.empty();
    }

    private Optional<FilledFieldPlan> presentOrSkip(DomField f, String val, String reason) {
        if (val == null || val.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new FilledFieldPlan(f.fieldId(), displayLabel(f), val, "FILLED_PROFILE", reason));
    }

    private Optional<FilledFieldPlan> presentOrOption(DomField f, String val, String reason) {
        if (val == null || val.isBlank()) return Optional.empty();
        if (f.options() != null && !f.options().isEmpty()) {
            for (String opt : f.options()) {
                if (opt.toLowerCase().contains(val.toLowerCase()) || val.toLowerCase().contains(opt.toLowerCase())) {
                    return Optional.of(new FilledFieldPlan(f.fieldId(), displayLabel(f), opt, "FILLED_PROFILE", reason));
                }
            }
            return Optional.empty();
        }
        return Optional.of(new FilledFieldPlan(f.fieldId(), displayLabel(f), val, "FILLED_PROFILE", reason));
    }

    private String buildGroundedSummary(CandidateProfile p, String pageTitle) {
        StringBuilder sb = new StringBuilder();
        int yrs = p.getYearsOfExperience() != null ? p.getYearsOfExperience() : 4;
        sb.append("I have ").append(yrs).append(" years of backend and platform engineering experience");
        if (!safe(p.getExtractedSkills()).isBlank()) {
            sb.append(" working with ").append(p.getExtractedSkills());
        }
        sb.append(". ");
        if (!safe(p.getAdditionalContext()).isBlank()) {
            sb.append(safe(p.getAdditionalContext())).append(" ");
        }
        String firstBullet = Arrays.stream(safe(p.getRawExperienceDump()).split("\\r?\\n"))
                .map(String::trim)
                .map(s -> s.replaceFirst("^[-*•]\\s*", ""))
                .filter(s -> s.length() > 30 && !s.startsWith("#"))
                .findFirst()
                .orElse("");
        if (!firstBullet.isBlank()) {
            sb.append("Recently, ").append(Character.toLowerCase(firstBullet.charAt(0)))
                    .append(firstBullet.substring(1)).append(".");
        }
        return voiceAuditService.auditAndHumanize(sb.toString()).deClichedText();
    }

    private Optional<ApplicationRecord> findMatchingApplication(Long userId, String pageUrl) {
        if (pageUrl == null || pageUrl.isBlank() || userId == null) return Optional.empty();
        String lower = pageUrl.toLowerCase();
        return applicationRecordRepository.findByUserIdOrderByUpdatedAtDesc(userId).stream()
                .filter(a -> a.getApplyUrl() != null && (lower.contains(a.getApplyUrl().toLowerCase())
                        || a.getApplyUrl().toLowerCase().contains(lower)
                        || sharesJobId(lower, a.getApplyUrl().toLowerCase())))
                .findFirst();
    }

    private boolean sharesJobId(String u1, String u2) {
        int idx1 = u1.indexOf("gh_jid=");
        int idx2 = u2.indexOf("gh_jid=");
        if (idx1 >= 0 && idx2 >= 0) {
            String id1 = u1.substring(idx1 + 7).split("&")[0];
            String id2 = u2.substring(idx2 + 7).split("&")[0];
            return !id1.isBlank() && id1.equals(id2);
        }
        return false;
    }

    private boolean matchesAny(String text, String... needles) {
        for (String n : needles) {
            if (text.contains(n)) return true;
        }
        return false;
    }

    private String displayLabel(DomField f) {
        if (!safe(f.label()).isBlank()) return f.label().trim();
        if (!safe(f.placeholder()).isBlank()) return f.placeholder().trim();
        if (!safe(f.name()).isBlank()) return f.name().trim();
        return f.fieldId();
    }

    private String safe(String v) {
        return v == null ? "" : v.trim();
    }

    private String safe(String v, String fallback) {
        return (v == null || v.isBlank()) ? fallback : v.trim();
    }
}
