package com.applypilot;

import com.applypilot.model.*;
import com.applypilot.repository.AppUserRepository;
import com.applypilot.repository.JobPostingRepository;
import com.applypilot.security.AuthService;
import com.applypilot.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class ApplyPilotCoreTests {

    @Autowired
    private PortalDiscoveryService discoveryService;

    @Autowired
    private NaturalVoiceAuditService voiceAuditService;

    @Autowired
    private ExperienceBuilderService experienceBuilderService;

    @Autowired
    private ExtensionAutofillService extensionAutofillService;

    @Autowired
    private ApplicationWorkflowService workflowService;

    @Autowired
    private JobPostingRepository jobPostingRepository;

    @Autowired
    private LinkedInPostDraftService linkedInPostDraftService;

    @Autowired
    private GmailIntegrationService gmailIntegrationService;

    @Autowired
    private AppUserRepository userRepository;

    @Autowired
    private AuthService authService;

    private AppUser ensureTestUser(String email, String name) {
        return userRepository.findByEmailIgnoreCase(email).orElseGet(() -> {
            AppUser u = new AppUser();
            u.setEmail(email);
            u.setName(name);
            u.setPasswordHash(authService.hashPassword("TestPass123!"));
            return userRepository.save(u);
        });
    }

    @Test
    void portalsAreStrictlySeparatedAndUsersAreIsolated() {
        AppUser userA = ensureTestUser("alice@example.com", "Alice");
        AppUser userB = ensureTestUser("bob@example.com", "Bob");

        JobPreference prefs = new JobPreference();
        prefs.setTargetTitles("Java Developer, Backend Engineer");
        prefs.setLocation("India");
        prefs.setMaxPostedHoursAgo(24);
        prefs.setEnabledPortals("NAUKRI,LINKEDIN,FOUNDIT,INDEED");

        Map<JobPortal, PortalDiscoveryService.PortalBucket> bucketsA =
                discoveryService.discoverAndGroupByPortal(userA.getId(), prefs, null, false);

        assertFalse(bucketsA.get(JobPortal.NAUKRI).jobs().isEmpty());
        assertFalse(bucketsA.get(JobPortal.LINKEDIN).jobs().isEmpty());

        bucketsA.get(JobPortal.NAUKRI).jobs().forEach(job -> {
            assertEquals(userA.getId(), job.getUserId());
            assertEquals(JobPortal.NAUKRI, job.getPortal());
            assertTrue(job.getApplyUrl().contains("naukri."), "Naukri lane must only hold Naukri links");
            assertFalse(job.getApplyUrl().contains("linkedin.com"), "Naukri lane must never contain LinkedIn links");
        });

        // Bob's workspace must remain empty until Bob discovers or imports jobs
        Map<JobPortal, PortalDiscoveryService.PortalBucket> bucketsB =
                discoveryService.getGroupedByPortal(userB.getId(), prefs, null);
        assertTrue(bucketsB.get(JobPortal.NAUKRI).jobs().isEmpty());
    }

    @Test
    void authTokenSigningAndPasswordHashingWork() {
        AppUser u = ensureTestUser("token-user@example.com", "Token User");
        assertTrue(authService.verifyPassword("TestPass123!", u.getPasswordHash()));
        assertFalse(authService.verifyPassword("WrongPass", u.getPasswordHash()));

        String token = authService.issueToken(u, 3600);
        var verified = authService.verifyToken(token);
        assertTrue(verified.isPresent());
        assertEquals(u.getId(), verified.get().userId());
        assertEquals("token-user@example.com", verified.get().email());
    }

    @Test
    void naturalVoiceAuditStripsAiCliches() {
        String aiSlop = "I am writing to express my keen interest in this role. I spearheaded and leveraged cutting-edge microservices.";
        NaturalVoiceAuditService.AuditResult result = voiceAuditService.auditAndHumanize(aiSlop);

        assertTrue(result.naturalnessScore() < 100);
        assertFalse(result.flaggedPhrases().isEmpty());
        assertFalse(result.deClichedText().toLowerCase().contains("spearheaded"));
        assertFalse(result.deClichedText().toLowerCase().contains("leveraged"));
        assertFalse(result.deClichedText().toLowerCase().contains("cutting-edge"));
    }

    @Test
    void experienceBuilderTurnsRawNotesIntoNaturalResume() {
        CandidateProfile p = new CandidateProfile();
        p.setFullName("Test Engineer");
        p.setLocation("India");
        p.setRawExperienceDump("- fixed kafka lag in java spring boot service\n- tuned postgresql indexes cutting query latency by 40%");

        ExperienceBuilderService.FormulatedResumeResult res = experienceBuilderService.formulateFromRawExperience(p);
        assertTrue(res.markdown().contains("Test Engineer"));
        assertTrue(res.markdown().contains("Fixed kafka lag in java spring boot service"));
        assertTrue(res.extractedSkills().contains("Java"));
        assertTrue(res.extractedSkills().contains("PostgreSQL"));
        assertTrue(res.naturalnessScore() >= 85);
    }

    @Test
    void extensionAutofillPlansProfileAndKnowledgeFieldsWithoutHallucinating() {
        AppUser u = ensureTestUser("ext-user@example.com", "Ext User");
        CandidateProfile p = new CandidateProfile();
        p.setUserId(u.getId());
        p.setFullName("Priya Nair");
        p.setEmail("priya@example.com");
        p.setLocation("Bengaluru, India");
        p.setYearsOfExperience(3);
        p.setWorkAuthorization("Indian Citizen");
        p.setNoticePeriod("30 days");
        p.setExtractedSkills("Java, Spring Boot, PostgreSQL");
        p.setRawExperienceDump("- built Java Spring Boot payment APIs");
        p.setAdditionalContext("Focused on backend reliability.");

        List<ExtensionAutofillService.DomField> fields = List.of(
                new ExtensionAutofillService.DomField("f1", "input", "text", "first_name", "First Name", "", true, List.of()),
                new ExtensionAutofillService.DomField("f2", "input", "email", "email", "Email Address", "", true, List.of()),
                new ExtensionAutofillService.DomField("f3", "textarea", "textarea", "why_us", "Tell us about your relevant experience and why you're interested", "", false, List.of()),
                new ExtensionAutofillService.DomField("f4", "input", "text", "passport_no", "Passport Number", "", false, List.of())
        );

        ExtensionAutofillService.AutofillPlanResponse plan =
                extensionAutofillService.planAutofill(u.getId(), "https://stripe.com/jobs/1", "Stripe Backend", fields, p);

        assertEquals(4, plan.fields().size());
        assertEquals("Priya", plan.fields().stream().filter(f -> f.fieldId().equals("f1")).findFirst().orElseThrow().value());
        assertEquals("priya@example.com", plan.fields().stream().filter(f -> f.fieldId().equals("f2")).findFirst().orElseThrow().value());
        var f3 = plan.fields().stream().filter(f -> f.fieldId().equals("f3")).findFirst().orElseThrow();
        assertEquals("FILLED_AI", f3.status());
        assertFalse(f3.value().isBlank());
        var f4 = plan.fields().stream().filter(f -> f.fieldId().equals("f4")).findFirst().orElseThrow();
        assertEquals("NEEDS_USER_INPUT", f4.status());
        assertEquals("", f4.value());
    }

    @Test
    void linkedInPostExtractorParsesPostUrlsAndRecruiterEmail() {
        AppUser u = ensureTestUser("li-user@example.com", "LI User");
        String pasted = """
                Hiring Java + Spring Boot Backend Engineer in Bengaluru (2h ago)
                Send CV to hiring@fintech-india.in
                https://www.linkedin.com/posts/fintech-india_hiring-java-springboot-activity-7290001
                """;
        var posts = discoveryService.extractAndSaveLinkedInPosts(u.getId(), pasted);
        assertEquals(1, posts.size());
        assertEquals(JobPortal.LINKEDIN, posts.get(0).getPortal());
        assertEquals(u.getId(), posts.get(0).getUserId());
        assertEquals(2, posts.get(0).getPostedHoursAgo());
        assertEquals("hiring@fintech-india.in", posts.get(0).getRecipientEmail());
    }

    @Test
    void applicationStoresTailoredPdfAndMarkdownPerApplication() throws Exception {
        AppUser u = ensureTestUser("pdf-user@example.com", "PDF User");
        JobPreference prefs = new JobPreference();
        prefs.setEnabledPortals("NAUKRI");
        discoveryService.discoverAndGroupByPortal(u.getId(), prefs, null, false);
        var job = jobPostingRepository.findByUserId(u.getId()).stream().findFirst().orElseThrow();

        CandidateProfile p = new CandidateProfile();
        p.setUserId(u.getId());
        p.setFullName("Rohan Mehta");
        p.setEmail("rohan@example.com");
        p.setLocation("India");
        p.setExtractedSkills("Java, Spring Boot, Node.js, PostgreSQL");

        ApplicationRecord rec = workflowService.prepareTailoredApplication(u.getId(), job.getId(), p, false);
        assertTrue(rec.isHasStoredPdf());
        assertNotNull(rec.getStoredResumePdfPath());
        assertNotNull(rec.getStoredResumeMdPath());
        assertTrue(Files.exists(Path.of(rec.getStoredResumePdfPath())));
        assertTrue(Files.exists(Path.of(rec.getStoredResumeMdPath())));
        byte[] bytes = rec.getStoredResumePdf();
        assertTrue(bytes.length > 500);
        assertEquals("%PDF", new String(bytes, 0, 4));
    }

    @Test
    void linkedInPostDraftDetectsHiringPostFiltersNewsletterAndAttachesPdf() {
        AppUser u = ensureTestUser("draft-user@example.com", "Draft User");
        CandidateProfile p = new CandidateProfile();
        p.setUserId(u.getId());
        p.setFullName("Rohan Mehta");
        p.setEmail("rohan@example.com");
        p.setExtractedSkills("Java, Spring Boot, Node.js, PostgreSQL, Kafka");

        var hiringRes = linkedInPostDraftService.analyzeAndDraft(
                u.getId(),
                new LinkedInPostDraftService.LinkedInPostRequest(
                        "urn:li:activity:999111",
                        "https://www.linkedin.com/feed/update/urn:li:activity:999111",
                        "Recruiter Name",
                        "We are hiring a Java Spring Boot Backend Engineer in Bengaluru! Send your resume to careers@payscale-india.io"
                ),
                p
        );

        assertTrue(hiringRes.is_hiring_post());
        assertEquals("careers@payscale-india.io", hiringRes.recipient_email());
        assertNotNull(hiringRes.applicationId());
        assertNotNull(hiringRes.resumePdfBase64());
        assertFalse(hiringRes.email_body().toLowerCase().contains("keen interest"));

        var newsletterRes = linkedInPostDraftService.analyzeAndDraft(
                u.getId(),
                new LinkedInPostDraftService.LinkedInPostRequest(
                        "urn:li:activity:999222",
                        "https://www.linkedin.com/feed/update/urn:li:activity:999222",
                        "Tech Digest",
                        "Subscribe to our newsletter at news@techdigest.io for weekly AI summaries!"
                ),
                p
        );
        assertFalse(newsletterRes.is_hiring_post());
    }

    @Test
    void gmailAlertParserNormalizesAndSeparatesLinkedInAndNaukriAlerts() {
        AppUser u = ensureTestUser("gmail-user@example.com", "Gmail User");
        String liHtml = """
                <a href="https://www.linkedin.com/comm/jobs/view/4105559/?trackingId=abc">Java Backend Engineer at PhonePe</a>
                <a href="https://www.linkedin.com/comm/jobs/alerts/unsubscribe">Unsubscribe</a>
                """;
        var liSaved = gmailIntegrationService.parseAndSaveAlertEmailJobs(
                u.getId(), "jobs-noreply@linkedin.com", "3 new jobs for Java", liHtml, 3);
        assertEquals(1, liSaved.size());
        assertEquals(JobPortal.LINKEDIN, liSaved.get(0).getPortal());
        assertEquals("https://www.linkedin.com/jobs/view/4105559", liSaved.get(0).getApplyUrl());

        String nkHtml = """
                <a href="https://www.naukri.com/job-listings-software-engineer-swiggy-001122">Software Engineer at Swiggy</a>
                """;
        var nkSaved = gmailIntegrationService.parseAndSaveAlertEmailJobs(
                u.getId(), "alerts@naukri.com", "Naukri Job Alert", nkHtml, 2);
        assertEquals(1, nkSaved.size());
        assertEquals(JobPortal.NAUKRI, nkSaved.get(0).getPortal());
    }

    @Test
    void gmailDraftRefusedWhenNoRecipientEmailAvailable() {
        ApplicationRecord rec = new ApplicationRecord();
        rec.setRoleTitle("Backend Engineer");
        CandidateProfile p = new CandidateProfile();
        assertThrows(IllegalArgumentException.class,
                () -> gmailIntegrationService.createServerSideGmailDraft(1L, rec, "", p));
    }
}
