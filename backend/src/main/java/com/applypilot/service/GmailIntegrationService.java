package com.applypilot.service;

import com.applypilot.model.*;
import com.applypilot.repository.CandidateProfileRepository;
import com.applypilot.repository.GmailTokenRepository;
import com.applypilot.repository.JobPostingRepository;
import com.applypilot.repository.JobPreferenceRepository;
import com.applypilot.security.AuthService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class GmailIntegrationService {

    private static final Pattern ANCHOR_PATTERN =
            Pattern.compile("<a[^>]+href=[\"'](https?://[^\"']+)[\"'][^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern RAW_URL_PATTERN =
            Pattern.compile("https?://(?:www\\.|in\\.)?(?:linkedin\\.com/(?:comm/)?jobs/view/[^\\s\"'<>]+|naukri\\.com/job-listings[^\\s\"'<>]+|indeed\\.com/(?:viewjob|rc/clk)[^\\s\"'<>]+|foundit\\.in/job[^\\s\"'<>]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LINKEDIN_JOB_ID_PATTERN =
            Pattern.compile("linkedin\\.com/(?:comm/)?jobs/view/(\\d+)", Pattern.CASE_INSENSITIVE);

    private final GmailTokenRepository tokenRepository;
    private final JobPostingRepository jobPostingRepository;
    private final CandidateProfileRepository profileRepository;
    private final JobPreferenceRepository preferenceRepository;
    private final JobMatchingService matchingService;
    private final ResumeParserService resumeParserService;
    private final ResumePdfService resumePdfService;
    private final AuthService authService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Value("${rolepulse.gmail.client-id:}")
    private String clientId;

    @Value("${rolepulse.gmail.client-secret:}")
    private String clientSecret;

    @Value("${rolepulse.gmail.redirect-uri:http://localhost:8080/api/gmail/oauth/callback}")
    private String redirectUri;

    public GmailIntegrationService(GmailTokenRepository tokenRepository,
                                   JobPostingRepository jobPostingRepository,
                                   CandidateProfileRepository profileRepository,
                                   JobPreferenceRepository preferenceRepository,
                                   JobMatchingService matchingService,
                                   ResumeParserService resumeParserService,
                                   ResumePdfService resumePdfService,
                                   AuthService authService,
                                   ObjectMapper objectMapper) {
        this.tokenRepository = tokenRepository;
        this.jobPostingRepository = jobPostingRepository;
        this.profileRepository = profileRepository;
        this.preferenceRepository = preferenceRepository;
        this.matchingService = matchingService;
        this.resumeParserService = resumeParserService;
        this.resumePdfService = resumePdfService;
        this.authService = authService;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    public Map<String, Object> getStatus(Long userId) {
        boolean configured = clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
        Optional<GmailToken> tok = userId != null ? tokenRepository.findTopByUserIdOrderByIdDesc(userId) : Optional.empty();
        return Map.of(
                "oauthConfigured", configured,
                "connected", tok.isPresent() && tok.get().getRefreshToken() != null && !tok.get().getRefreshToken().isBlank(),
                "userEmail", tok.map(GmailToken::getUserEmail).orElse(""),
                "lastSyncedAt", tok.map(GmailToken::getLastSyncedAt).map(Instant::toString).orElse(""),
                "lastImportedCount", tok.map(GmailToken::getLastImportedCount).orElse(0),
                "redirectUri", redirectUri
        );
    }

    public String buildAuthUrl(Long userId) {
        if (clientId == null || clientId.isBlank()) {
            throw new IllegalStateException("GOOGLE_CLIENT_ID is not configured on the backend.");
        }
        String scope = URLEncoder.encode(
                "https://www.googleapis.com/auth/gmail.readonly https://www.googleapis.com/auth/gmail.compose",
                StandardCharsets.UTF_8);
        String state = authService.issueOAuthState(userId);
        return "https://accounts.google.com/o/oauth2/v2/auth"
                + "?client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8)
                + "&redirect_uri=" + URLEncoder.encode(redirectUri, StandardCharsets.UTF_8)
                + "&response_type=code"
                + "&scope=" + scope
                + "&access_type=offline"
                + "&prompt=consent"
                + "&state=" + URLEncoder.encode(state, StandardCharsets.UTF_8);
    }

    public GmailToken exchangeCodeAndSave(String code, String state) throws Exception {
        Long userId = authService.verifyToken(state)
                .map(AuthService.TokenClaims::userId)
                .orElseThrow(() -> new IllegalStateException("Invalid or expired OAuth state."));

        String form = "code=" + enc(code)
                + "&client_id=" + enc(clientId)
                + "&client_secret=" + enc(clientSecret)
                + "&redirect_uri=" + enc(redirectUri)
                + "&grant_type=authorization_code";

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("https://oauth2.googleapis.com/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("Google OAuth token exchange failed: " + resp.body());
        }
        JsonNode json = objectMapper.readTree(resp.body());
        String accessToken = json.path("access_token").asText();
        String refreshToken = json.path("refresh_token").asText("");
        long expiresIn = json.path("expires_in").asLong(3600);

        GmailToken entity = tokenRepository.findTopByUserIdOrderByIdDesc(userId).orElseGet(GmailToken::new);
        entity.setUserId(userId);
        entity.setAccessToken(accessToken);
        if (!refreshToken.isBlank()) {
            entity.setRefreshToken(refreshToken);
        }
        entity.setExpiresAt(Instant.now().plusSeconds(expiresIn - 60));
        entity.setUserEmail(fetchGmailProfileEmail(accessToken));
        return tokenRepository.save(entity);
    }

    public record SyncResult(int emailsScanned, int jobsImported, Map<JobPortal, Integer> perPortal) {}

    public SyncResult sync24hJobAlertEmails(Long userId) throws Exception {
        String accessToken = getValidAccessToken(userId);
        String query = URLEncoder.encode(
                "newer_than:1d (from:linkedin.com OR from:naukri.com OR from:indeed.com OR from:foundit.in)",
                StandardCharsets.UTF_8);
        String listUrl = "https://gmail.googleapis.com/gmail/v1/users/me/messages?maxResults=25&q=" + query;
        JsonNode listJson = gmailGet(listUrl, accessToken);
        JsonNode messages = listJson.path("messages");

        int emailsScanned = 0;
        int imported = 0;
        Map<JobPortal, Integer> perPortal = new EnumMap<>(JobPortal.class);

        if (messages.isArray()) {
            for (JsonNode msgRef : messages) {
                String msgId = msgRef.path("id").asText("");
                if (msgId.isBlank()) continue;
                JsonNode msg = gmailGet("https://gmail.googleapis.com/gmail/v1/users/me/messages/" + msgId + "?format=full", accessToken);
                emailsScanned++;

                String from = headerValue(msg, "From");
                String subject = headerValue(msg, "Subject");
                long internalDateMs = msg.path("internalDate").asLong(System.currentTimeMillis());
                int hoursAgo = (int) Math.max(1, Math.min(48, (System.currentTimeMillis() - internalDateMs) / 3600000L));
                String body = extractBodyText(msg.path("payload"));

                List<JobPosting> saved = parseAndSaveAlertEmailJobs(userId, from, subject, body, hoursAgo);
                imported += saved.size();
                for (JobPosting j : saved) {
                    perPortal.merge(j.getPortal(), 1, Integer::sum);
                }
            }
        }

        GmailToken tok = tokenRepository.findTopByUserIdOrderByIdDesc(userId).orElse(null);
        if (tok != null) {
            tok.setLastSyncedAt(Instant.now());
            tok.setLastImportedCount(imported);
            tokenRepository.save(tok);
        }

        CandidateProfile profile = profileRepository.findTopByUserIdOrderByIdDesc(userId).orElseGet(CandidateProfile::new);
        JobPreference prefs = preferenceRepository.findTopByUserIdOrderByIdDesc(userId).orElseGet(JobPreference::new);
        matchingService.evaluateAllJobs(userId, profile, prefs);

        return new SyncResult(emailsScanned, imported, perPortal);
    }

    public List<JobPosting> parseAndSaveAlertEmailJobs(Long userId, String fromHeader, String subject, String htmlOrText, int hoursAgo) {
        if (htmlOrText == null || htmlOrText.isBlank()) {
            return List.of();
        }
        Map<String, String> urlToTitle = new LinkedHashMap<>();

        Matcher am = ANCHOR_PATTERN.matcher(htmlOrText);
        while (am.find()) {
            String rawHref = am.group(1).replace("&amp;", "&");
            String anchorText = am.group(2).replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
            String normalized = normalizeJobAlertUrl(rawHref);
            if (normalized != null && !anchorText.toLowerCase().contains("unsubscribe")
                    && !anchorText.toLowerCase().contains("settings")) {
                urlToTitle.putIfAbsent(normalized, anchorText.length() > 4 ? anchorText : subject);
            }
        }

        Matcher rm = RAW_URL_PATTERN.matcher(htmlOrText);
        while (rm.find()) {
            String normalized = normalizeJobAlertUrl(rm.group().replace("&amp;", "&"));
            if (normalized != null) {
                urlToTitle.putIfAbsent(normalized, subject);
            }
        }

        List<JobPosting> saved = new ArrayList<>();
        for (Map.Entry<String, String> entry : urlToTitle.entrySet()) {
            String url = entry.getKey();
            JobPortal portal = detectPortal(url, fromHeader);
            if (portal == null) continue;

            String extKey = "gmail-" + Integer.toHexString(url.hashCode());
            JobPosting job = jobPostingRepository.findByUserIdAndPortalAndExternalKey(userId, portal, extKey)
                    .orElseGet(JobPosting::new);
            job.setUserId(userId);
            job.setExternalKey(extKey);
            job.setPortal(portal);
            job.setPortalDomain(extractHost(url));
            String title = cleanRoleTitle(entry.getValue(), subject);
            job.setTitle(title);
            job.setCompany(inferCompanyFromTitleOrSender(title, portal));
            job.setLocation("India");
            job.setSalaryDisplay("See " + portal.getDisplayName() + " alert");
            job.setPostedHoursAgo(hoursAgo);
            job.setRequiredExperienceYears(1);
            job.setApplyUrl(url);
            job.setSourceMethod("Gmail 24h Alert (" + portal.getDisplayName() + ")");
            job.setSafetyMode(portal.getDefaultSafetyMode());
            job.setDescription("Imported automatically from your 24h email alert (" + subject + ").");
            List<String> skills = resumeParserService.extractSkills(title + " " + subject);
            job.setRequiredSkills(skills.isEmpty() ? "Java, Spring Boot, Node.js, React.js, PostgreSQL" : String.join(", ", skills));
            saved.add(jobPostingRepository.save(job));
        }
        return saved;
    }

    public Map<String, Object> createServerSideGmailDraft(Long userId, ApplicationRecord record, String recipientEmail, CandidateProfile profile) throws Exception {
        String targetEmail = nonBlank(recipientEmail, nonBlank(record.getRecipientEmail(), ""));
        if (targetEmail.isBlank() || !targetEmail.contains("@")) {
            throw new IllegalArgumentException("No recipient email available for this job — cannot create Gmail draft.");
        }
        String accessToken = getValidAccessToken(userId);
        byte[] pdfBytes = resumePdfService.isUseOriginalForAll()
                ? resumePdfService.getUserOriginalPdfBytes(profile).orElse(record.getStoredResumePdf())
                : record.getStoredResumePdf();
        if (pdfBytes == null || pdfBytes.length == 0) {
            pdfBytes = resumePdfService.renderPdfBytes(record.getTailoredResumeMarkdown());
        }

        String candidateName = nonBlank(profile != null ? profile.getFullName() : null, "Candidate");
        String subject = "Application for " + nonBlank(record.getRoleTitle(), "Software Engineer")
                + " - " + candidateName;
        String bodyText = nonBlank(record.getCoverLetterText(),
                "Hi hiring team,\n\nPlease find my resume attached for the " + record.getRoleTitle() + " role.\n\nBest,\n" + candidateName);

        String pdfFilename = candidateName.replaceAll("[^a-zA-Z0-9_-]", "_") + "_Resume.pdf";
        String rawBase64Url = buildMimeBase64Url(
                targetEmail,
                subject,
                bodyText,
                pdfFilename,
                pdfBytes
        );

        String payload = objectMapper.writeValueAsString(Map.of("message", Map.of("raw", rawBase64Url)));
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("https://gmail.googleapis.com/gmail/v1/users/me/drafts"))
                .header("Authorization", "Bearer " + accessToken)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("Gmail Draft creation failed: " + resp.body());
        }
        JsonNode res = objectMapper.readTree(resp.body());
        return Map.of(
                "created", true,
                "draftId", res.path("id").asText(""),
                "subject", subject
        );
    }

    private String getValidAccessToken(Long userId) throws Exception {
        GmailToken tok = tokenRepository.findTopByUserIdOrderByIdDesc(userId)
                .orElseThrow(() -> new IllegalStateException("Gmail is not connected yet. Click 'Connect Gmail Alerts' first."));
        if (tok.getAccessToken() != null && tok.getExpiresAt() != null && tok.getExpiresAt().isAfter(Instant.now())) {
            return tok.getAccessToken();
        }
        if (tok.getRefreshToken() == null || tok.getRefreshToken().isBlank()) {
            throw new IllegalStateException("Gmail refresh token missing. Reconnect Gmail.");
        }
        String form = "client_id=" + enc(clientId)
                + "&client_secret=" + enc(clientSecret)
                + "&refresh_token=" + enc(tok.getRefreshToken())
                + "&grant_type=refresh_token";
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("https://oauth2.googleapis.com/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("Failed to refresh Gmail token: " + resp.body());
        }
        JsonNode json = objectMapper.readTree(resp.body());
        tok.setAccessToken(json.path("access_token").asText());
        tok.setExpiresAt(Instant.now().plusSeconds(json.path("expires_in").asLong(3600) - 60));
        tokenRepository.save(tok);
        return tok.getAccessToken();
    }

    private String fetchGmailProfileEmail(String accessToken) {
        try {
            JsonNode n = gmailGet("https://gmail.googleapis.com/gmail/v1/users/me/profile", accessToken);
            return n.path("emailAddress").asText("");
        } catch (Exception e) {
            return "";
        }
    }

    private JsonNode gmailGet(String url, String accessToken) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Bearer " + accessToken)
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("Gmail API HTTP " + resp.statusCode() + ": " + resp.body());
        }
        return objectMapper.readTree(resp.body());
    }

    private String headerValue(JsonNode msg, String name) {
        for (JsonNode h : msg.path("payload").path("headers")) {
            if (name.equalsIgnoreCase(h.path("name").asText())) {
                return h.path("value").asText("");
            }
        }
        return "";
    }

    private String extractBodyText(JsonNode part) {
        StringBuilder sb = new StringBuilder();
        String data = part.path("body").path("data").asText("");
        if (!data.isBlank()) {
            try {
                byte[] decoded = Base64.getUrlDecoder().decode(data);
                sb.append(new String(decoded, StandardCharsets.UTF_8)).append("\n");
            } catch (IllegalArgumentException ignored) {
            }
        }
        for (JsonNode child : part.path("parts")) {
            sb.append(extractBodyText(child));
        }
        return sb.toString();
    }

    private String normalizeJobAlertUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) return null;
        String lower = rawUrl.toLowerCase();
        Matcher lm = LINKEDIN_JOB_ID_PATTERN.matcher(rawUrl);
        if (lm.find()) {
            return "https://www.linkedin.com/jobs/view/" + lm.group(1);
        }
        if (lower.contains("naukri.com/job-listings") || lower.contains("indeed.com/viewjob")
                || lower.contains("indeed.com/rc/clk") || lower.contains("foundit.in/job")) {
            int qIdx = rawUrl.indexOf("utm_");
            return qIdx > 0 ? rawUrl.substring(0, qIdx - 1) : rawUrl;
        }
        return null;
    }

    private JobPortal detectPortal(String url, String fromHeader) {
        String lower = (url + " " + nonBlank(fromHeader, "")).toLowerCase();
        if (lower.contains("linkedin.com")) return JobPortal.LINKEDIN;
        if (lower.contains("naukri.com")) return JobPortal.NAUKRI;
        if (lower.contains("indeed.com")) return JobPortal.INDEED;
        if (lower.contains("foundit.in")) return JobPortal.FOUNDIT;
        return null;
    }

    private String cleanRoleTitle(String candidate, String fallbackSubject) {
        String c = nonBlank(candidate, fallbackSubject).replaceAll("\\s+", " ").trim();
        return c.length() > 110 ? c.substring(0, 110) : c;
    }

    private String inferCompanyFromTitleOrSender(String title, JobPortal portal) {
        int atIdx = title.toLowerCase().lastIndexOf(" at ");
        if (atIdx > 0 && atIdx + 4 < title.length()) {
            return title.substring(atIdx + 4).trim();
        }
        return portal.getDisplayName() + " Alert";
    }

    private String buildMimeBase64Url(String to, String subject, String bodyText,
                                        String pdfFilename, byte[] pdfBytes) {
        String boundary = "----=_ApplyPilotServer_" + System.currentTimeMillis();
        String b64Pdf = Base64.getMimeEncoder(76, "\r\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(pdfBytes);

        StringBuilder mime = new StringBuilder();
        if (!to.isBlank()) {
            mime.append("To: ").append(to).append("\r\n");
        }
        mime.append("Subject: ").append(subject.replaceAll("[\\r\\n]+", " ")).append("\r\n");
        mime.append("MIME-Version: 1.0\r\n");
        mime.append("Content-Type: multipart/mixed; boundary=\"").append(boundary).append("\"\r\n\r\n");
        mime.append("--").append(boundary).append("\r\n");
        mime.append("Content-Type: text/plain; charset=\"UTF-8\"\r\n");
        mime.append("Content-Transfer-Encoding: 7bit\r\n\r\n");
        mime.append(bodyText).append("\r\n\r\n");
        mime.append("--").append(boundary).append("\r\n");
        mime.append("Content-Type: application/pdf; name=\"").append(pdfFilename).append("\"\r\n");
        mime.append("Content-Transfer-Encoding: base64\r\n");
        mime.append("Content-Disposition: attachment; filename=\"").append(pdfFilename).append("\"\r\n\r\n");
        mime.append(b64Pdf).append("\r\n\r\n");
        mime.append("--").append(boundary).append("--");

        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mime.toString().getBytes(StandardCharsets.UTF_8));
    }

    private String extractHost(String url) {
        try {
            return Objects.requireNonNullElse(URI.create(url).getHost(), "");
        } catch (Exception e) {
            return "";
        }
    }

    private String enc(String s) {
        return URLEncoder.encode(nonBlank(s, ""), StandardCharsets.UTF_8);
    }

    private String nonBlank(String v, String fallback) {
        return (v == null || v.isBlank()) ? fallback : v.trim();
    }
}
