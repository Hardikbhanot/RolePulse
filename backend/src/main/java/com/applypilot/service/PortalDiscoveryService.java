package com.applypilot.service;

import com.applypilot.model.*;
import com.applypilot.repository.JobPostingRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class PortalDiscoveryService {

    private static final List<String> INDIA_LOCATIONS = List.of(
            "india", "bengaluru", "bangalore", "hyderabad", "pune", "gurugram",
            "gurgaon", "noida", "delhi", "ncr", "mumbai", "chennai", "remote"
    );

    private final JobPostingRepository jobPostingRepository;
    private final ResumeParserService resumeParserService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public PortalDiscoveryService(JobPostingRepository jobPostingRepository,
                                  ResumeParserService resumeParserService,
                                  ObjectMapper objectMapper) {
        this.jobPostingRepository = jobPostingRepository;
        this.resumeParserService = resumeParserService;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public record PortalBucket(
            JobPortal portal,
            String displayName,
            String expectedDomain,
            PortalSafetyMode safetyMode,
            String safetyLabel,
            String complianceNote,
            String permittedSearchUrl,
            String linkedInPostsSearchUrl,
            int totalDiscovered,
            int withinHoursFilterCount,
            List<JobPosting> jobs
    ) {}

    public Map<JobPortal, PortalBucket> discoverAndGroupByPortal(Long userId, JobPreference prefs, CandidateProfile profile, boolean includeLivePublicFeed) {
        Set<JobPortal> enabled = parseEnabledPortals(prefs != null ? prefs.getEnabledPortals() : null);

        if (enabled.contains(JobPortal.NAUKRI)) {
            seedPortalJobs(userId, JobPortal.NAUKRI, buildNaukriDemoSeed());
        }
        if (enabled.contains(JobPortal.LINKEDIN)) {
            seedPortalJobs(userId, JobPortal.LINKEDIN, buildLinkedInDemoSeed());
        }
        if (enabled.contains(JobPortal.FOUNDIT)) {
            seedPortalJobs(userId, JobPortal.FOUNDIT, buildFounditDemoSeed());
        }
        if (enabled.contains(JobPortal.INDEED)) {
            seedPortalJobs(userId, JobPortal.INDEED, buildIndeedDemoSeed());
        }

        if (includeLivePublicFeed && enabled.contains(JobPortal.PUBLIC_FEED)) {
            Set<String> resumeSkills = extractResumeSkillSet(profile);
            CompletableFuture<Void> gh = CompletableFuture.runAsync(() -> fetchLiveGreenhouseIndia(userId, resumeSkills));
            CompletableFuture<Void> lever = CompletableFuture.runAsync(() -> fetchLiveLeverIndia(userId, resumeSkills));
            CompletableFuture<Void> ashby = CompletableFuture.runAsync(() -> fetchLiveAshbyBoards(userId, resumeSkills));
            CompletableFuture<Void> remotive = CompletableFuture.runAsync(() -> fetchRemotiveJobs(userId, resumeSkills));
            CompletableFuture<Void> jobicy = CompletableFuture.runAsync(() -> fetchJobicyJobs(userId, resumeSkills));
            CompletableFuture<Void> himalayas = CompletableFuture.runAsync(() -> fetchHimalayasJobs(userId, resumeSkills));
            CompletableFuture<Void> wwr = CompletableFuture.runAsync(() -> fetchWwrRss(userId, resumeSkills));
            CompletableFuture<Void> hn = CompletableFuture.runAsync(() -> fetchHnIndiaHiring(userId, resumeSkills));

            CompletableFuture.allOf(gh, lever, ashby, remotive, jobicy, himalayas, wwr, hn).join();
        }

        return getGroupedByPortal(userId, prefs, profile);
    }

    public Map<JobPortal, PortalBucket> getGroupedByPortal(Long userId, JobPreference prefs, CandidateProfile profile) {
        int maxHours = prefs != null && prefs.getMaxPostedHoursAgo() != null
                ? prefs.getMaxPostedHoursAgo()
                : 24;

        Map<JobPortal, PortalBucket> buckets = new LinkedHashMap<>();
        for (JobPortal portal : JobPortal.values()) {
            List<JobPosting> portalJobs = jobPostingRepository.findByUserIdAndPortalOrderByPostedHoursAgoAsc(userId, portal);
            List<JobPosting> isolatedJobs = portalJobs.stream()
                    .filter(j -> j.getPortal() == portal && isValidPortalDomain(portal, j.getApplyUrl()))
                    .toList();

            int withinHours = (int) isolatedJobs.stream()
                    .filter(j -> j.getPostedHoursAgo() != null && j.getPostedHoursAgo() <= maxHours)
                    .count();

            buckets.put(portal, new PortalBucket(
                    portal,
                    portal.getDisplayName(),
                    portal.getExpectedDomain(),
                    portal.getDefaultSafetyMode(),
                    portal.getDefaultSafetyMode().getLabel(),
                    portal.getComplianceNote(),
                    buildPermittedSearchUrl(portal, prefs),
                    portal == JobPortal.LINKEDIN ? buildLinkedInPostsSearchUrl(prefs, profile) : null,
                    isolatedJobs.size(),
                    withinHours,
                    isolatedJobs
            ));
        }
        return buckets;
    }

    /**
     * Extracts public LinkedIn Post links (linkedin.com/posts/... or linkedin.com/feed/update/... or linkedin.com/jobs/...)
     * plus recruiter emails and posted-hours hints from pasted LinkedIn feed text or URL lists.
     */
    public List<JobPosting> extractAndSaveLinkedInPosts(Long userId, String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return List.of();
        }
        Pattern urlPattern = Pattern.compile("https?://(?:www\\.)?linkedin\\.com/(?:posts|feed/update|jobs/view)/[^\\s)\\]\"'<>]+", Pattern.CASE_INSENSITIVE);
        Pattern emailPattern = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
        Pattern hoursPattern = Pattern.compile("(\\d+)\\s*([hdm])\\b", Pattern.CASE_INSENSITIVE);

        String[] blocks = rawText.split("\\r?\\n\\s*\\r?\\n");
        List<JobPosting> saved = new ArrayList<>();

        for (String block : blocks) {
            Matcher m = urlPattern.matcher(block);
            if (!m.find()) {
                for (String line : block.split("\\r?\\n")) {
                    Matcher lm = urlPattern.matcher(line);
                    if (lm.find()) {
                        saved.add(saveExtractedLinkedInPost(userId, lm.group(), line, emailPattern, hoursPattern));
                    }
                }
            } else {
                do {
                    saved.add(saveExtractedLinkedInPost(userId, m.group(), block, emailPattern, hoursPattern));
                } while (m.find());
            }
        }
        return saved;
    }

    private JobPosting saveExtractedLinkedInPost(Long userId, String url, String contextBlock,
                                                 Pattern emailPattern, Pattern hoursPattern) {
        String cleanUrl = url.replaceAll("[.,;]+$", "");
        String extKey = "lipost-" + Integer.toHexString(cleanUrl.hashCode());

        int hoursAgo = 4;
        Matcher hm = hoursPattern.matcher(contextBlock);
        if (hm.find()) {
            int val = Integer.parseInt(hm.group(1));
            String unit = hm.group(2).toLowerCase();
            if ("h".equals(unit)) hoursAgo = Math.max(1, val);
            else if ("m".equals(unit)) hoursAgo = 1;
            else if ("d".equals(unit)) hoursAgo = val * 24;
        }

        Matcher em = emailPattern.matcher(contextBlock);
        String recruiterEmail = em.find() ? em.group() : null;

        String snippet = contextBlock.replaceAll("https?://\\S+", "").replaceAll("\\s+", " ").trim();
        String title = inferTitleFromPost(cleanUrl, snippet);
        String company = inferCompanyFromUrlOrText(cleanUrl, recruiterEmail);

        JobPosting job = jobPostingRepository.findByUserIdAndPortalAndExternalKey(userId, JobPortal.LINKEDIN, extKey)
                .orElseGet(JobPosting::new);
        job.setUserId(userId);
        job.setExternalKey(extKey);
        job.setPortal(JobPortal.LINKEDIN);
        job.setPortalDomain("www.linkedin.com");
        job.setTitle(title);
        job.setCompany(company);
        job.setLocation("India");
        job.setSalaryDisplay("See LinkedIn Post");
        job.setPostedHoursAgo(hoursAgo);
        job.setRequiredExperienceYears(1);
        job.setApplyUrl(cleanUrl);
        job.setRecipientEmail(recruiterEmail);
        job.setSourceMethod(recruiterEmail != null
                ? "LinkedIn Post Extractor (Recruiter email: " + recruiterEmail + ")"
                : "LinkedIn Post Extractor");
        job.setSafetyMode(PortalSafetyMode.APPROVAL_REQUIRED);
        job.setDescription(snippet.isBlank() ? "Extracted from LinkedIn hiring post: " + cleanUrl : snippet.substring(0, Math.min(800, snippet.length())));
        List<String> skills = resumeParserService.extractSkills(title + " " + snippet);
        job.setRequiredSkills(skills.isEmpty() ? "Java, Spring Boot, Node.js, React.js" : String.join(", ", skills));
        return jobPostingRepository.save(job);
    }

    public JobPosting importManualUrl(Long userId, String rawUrl, String title, String company, String location,
                                      Integer salaryMin, Integer salaryMax, Integer postedHoursAgo,
                                      String description) {
        JobPortal detectedPortal = detectPortalFromUrl(rawUrl);
        String extKey = "manual-" + Integer.toHexString(rawUrl.hashCode());

        JobPosting job = jobPostingRepository.findByUserIdAndPortalAndExternalKey(userId, detectedPortal, extKey)
                .orElseGet(JobPosting::new);
        job.setUserId(userId);
        job.setExternalKey(extKey);
        job.setPortal(detectedPortal);
        job.setPortalDomain(extractHost(rawUrl));
        job.setTitle(title);
        job.setCompany(company);
        job.setLocation(location != null && !location.isBlank() ? location : "India");
        job.setSalaryMin(salaryMin);
        job.setSalaryMax(salaryMax);
        job.setSalaryDisplay(formatInrSalary(salaryMin, salaryMax));
        job.setPostedHoursAgo(postedHoursAgo != null ? postedHoursAgo : 6);
        job.setRequiredExperienceYears(1);
        job.setApplyUrl(rawUrl);
        job.setSourceMethod("User Permitted URL Import");
        job.setSafetyMode(detectedPortal.getDefaultSafetyMode());
        job.setDescription(description);
        List<String> extracted = resumeParserService.extractSkills(title + "\n" + description);
        job.setRequiredSkills(String.join(", ", extracted));
        return jobPostingRepository.save(job);
    }

    public JobPortal detectPortalFromUrl(String url) {
        String lower = url == null ? "" : url.toLowerCase();
        if (lower.contains("naukri.")) return JobPortal.NAUKRI;
        if (lower.contains("linkedin.com")) return JobPortal.LINKEDIN;
        if (lower.contains("foundit.")) return JobPortal.FOUNDIT;
        if (lower.contains("indeed.")) return JobPortal.INDEED;
        return JobPortal.PUBLIC_FEED;
    }

    public boolean isValidPortalDomain(JobPortal portal, String url) {
        if (url == null || url.isBlank()) return false;
        String host = extractHost(url).toLowerCase();
        return switch (portal) {
            case NAUKRI -> host.contains("naukri.");
            case LINKEDIN -> host.contains("linkedin.com");
            case FOUNDIT -> host.contains("foundit.");
            case INDEED -> host.contains("indeed.");
            case PUBLIC_FEED -> !host.contains("naukri.")
                    && !host.contains("linkedin.com")
                    && !host.contains("foundit.")
                    && !host.contains("indeed.");
        };
    }

    public String buildPermittedSearchUrl(JobPortal portal, JobPreference prefs) {
        String title = prefs != null && prefs.getTargetTitles() != null && !prefs.getTargetTitles().isBlank()
                ? prefs.getTargetTitles().split(",")[0].trim()
                : "Java Spring Boot Node.js Developer";
        String loc = prefs != null && prefs.getLocation() != null && !prefs.getLocation().isBlank()
                ? prefs.getLocation().trim()
                : "India";
        int hours = prefs != null && prefs.getMaxPostedHoursAgo() != null ? prefs.getMaxPostedHoursAgo() : 24;
        int days = Math.max(1, (int) Math.ceil(hours / 24.0));

        String q = URLEncoder.encode(title, StandardCharsets.UTF_8);
        String l = URLEncoder.encode(loc, StandardCharsets.UTF_8);
        String slug = title.toLowerCase().replaceAll("[^a-z0-9]+", "-");

        return switch (portal) {
            case NAUKRI -> "https://www.naukri.com/" + slug + "-jobs?jobAge=" + days;
            case LINKEDIN -> "https://www.linkedin.com/jobs/search/?keywords=" + q
                    + "&location=" + l + "&f_TPR=r" + (hours * 3600);
            case FOUNDIT -> "https://www.foundit.in/srp/results?query=" + q + "&locations=" + l;
            case INDEED -> "https://in.indeed.com/jobs?q=" + q + "&l=" + l + "&fromage=" + days;
            case PUBLIC_FEED -> "https://remotive.com/api/remote-jobs";
        };
    }

    public String buildLinkedInPostsSearchUrl(JobPreference prefs, CandidateProfile profile) {
        String skillsQuery = "\"hiring\" (\"Java\" OR \"Spring Boot\" OR \"Node.js\" OR \"React\") \"India\"";
        if (profile != null && profile.getExtractedSkills() != null && !profile.getExtractedSkills().isBlank()) {
            List<String> top = Arrays.stream(profile.getExtractedSkills().split(","))
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .limit(4)
                    .map(s -> "\"" + s + "\"")
                    .toList();
            if (!top.isEmpty()) {
                skillsQuery = "\"hiring\" (" + String.join(" OR ", top) + ") \"India\"";
            }
        }
        return "https://www.linkedin.com/search/results/content/?keywords="
                + URLEncoder.encode(skillsQuery, StandardCharsets.UTF_8)
                + "&datePosted=%22past-24h%22&sortBy=%22date_posted%22";
    }

    private void fetchLiveGreenhouseIndia(Long userId, Set<String> resumeSkills) {
        List<String> boards = List.of("groww", "stripe", "coinbase", "mongodb", "datadog", "rubrik", "zscaler");
        long nowEpoch = Instant.now().getEpochSecond();

        for (String board : boards) {
            try {
                JsonNode jobs = getJson("https://boards-api.greenhouse.io/v1/boards/" + board + "/jobs").path("jobs");
                if (!jobs.isArray()) continue;

                int added = 0;
                for (JsonNode item : jobs) {
                    if (added >= 4) break;
                    String loc = item.path("location").path("name").asText("");
                    String title = item.path("title").asText("");
                    String url = item.path("absolute_url").asText("");
                    String id = item.path("id").asText("");
                    String updated = item.path("updated_at").asText("");

                    if (!isIndiaOrRemote(loc) || !isRelevantEngineeringTitle(title) || url.isBlank()) continue;
                    int hoursAgo = parseHoursIso(updated, nowEpoch, 36);

                    String extKey = "gh-" + board + "-" + id;
                    savePublicFeedJob(
                            userId,
                            extKey,
                            title,
                            capitalize(board),
                            loc,
                            url,
                            hoursAgo,
                            "LIVE Greenhouse ATS (" + board + ")",
                            "Live India posting from " + capitalize(board) + "'s Greenhouse board. Updated ~" + hoursAgo + "h ago.",
                            inferSkillsFromTitleAndProfile(title, resumeSkills)
                    );
                    added++;
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void fetchLiveLeverIndia(Long userId, Set<String> resumeSkills) {
        List<String> boards = List.of("cred");
        long nowMs = System.currentTimeMillis();
        for (String board : boards) {
            try {
                JsonNode arr = getJson("https://api.lever.co/v0/postings/" + board + "?mode=json");
                if (!arr.isArray()) continue;
                int added = 0;
                for (JsonNode item : arr) {
                    if (added >= 5) break;
                    String title = item.path("text").asText("");
                    String url = item.path("hostedUrl").asText("");
                    String id = item.path("id").asText("");
                    String loc = item.path("categories").path("location").asText("Bengaluru, India");
                    long createdAt = item.path("createdAt").asLong(nowMs - 86400000L);
                    int hoursAgo = (int) Math.max(1, Math.min(720, (nowMs - createdAt) / 3600000L));

                    if (!isRelevantEngineeringTitle(title) || url.isBlank()) continue;
                    savePublicFeedJob(
                            userId,
                            "lever-" + board + "-" + id,
                            title,
                            capitalize(board),
                            loc,
                            url,
                            hoursAgo,
                            "LIVE Lever ATS (" + board.toUpperCase() + ")",
                            item.path("descriptionPlain").asText("").replaceAll("\\s+", " ").trim(),
                            inferSkillsFromTitleAndProfile(title, resumeSkills)
                    );
                    added++;
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void fetchLiveAshbyBoards(Long userId, Set<String> resumeSkills) {
        List<String> boards = List.of("supabase", "linear", "notion");
        long nowEpoch = Instant.now().getEpochSecond();
        for (String board : boards) {
            try {
                JsonNode jobs = getJson("https://api.ashbyhq.com/posting-api/job-board/" + board).path("jobs");
                if (!jobs.isArray()) continue;
                int added = 0;
                for (JsonNode item : jobs) {
                    if (added >= 3) break;
                    String title = item.path("title").asText("");
                    String loc = item.path("location").asText("Remote");
                    String url = item.path("jobUrl").asText("");
                    String id = item.path("id").asText("");
                    String pub = item.path("publishedAt").asText("");
                    if (!isIndiaOrRemote(loc) || !isRelevantEngineeringTitle(title) || url.isBlank()) continue;

                    int hoursAgo = parseHoursIso(pub, nowEpoch, 48);
                    savePublicFeedJob(
                            userId,
                            "ashby-" + board + "-" + id,
                            title,
                            capitalize(board),
                            loc,
                            url,
                            hoursAgo,
                            "LIVE Ashby ATS (" + capitalize(board) + ")",
                            "Live posting on " + capitalize(board) + " Ashby careers board.",
                            inferSkillsFromTitleAndProfile(title, resumeSkills)
                    );
                    added++;
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void fetchRemotiveJobs(Long userId, Set<String> resumeSkills) {
        try {
            JsonNode jobs = getJson("https://remotive.com/api/remote-jobs?category=software-dev&limit=30").path("jobs");
            if (!jobs.isArray()) return;
            long nowEpoch = Instant.now().getEpochSecond();
            int added = 0;
            for (JsonNode item : jobs) {
                if (added >= 6) break;
                String title = item.path("title").asText("");
                String company = item.path("company_name").asText("");
                String loc = item.path("candidate_required_location").asText("Worldwide");
                String url = item.path("url").asText("");
                String id = item.path("id").asText("");
                String pub = item.path("publication_date").asText("");
                String desc = item.path("description").asText("").replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();

                if (!isIndiaOrWorldwide(loc) || url.isBlank()) continue;
                int hoursAgo = parseHoursIso(pub, nowEpoch, 24);
                savePublicFeedJob(
                        userId,
                        "remotive-" + id,
                        title,
                        company,
                        loc,
                        url,
                        hoursAgo,
                        "LIVE Remotive 24h Public API",
                        desc.substring(0, Math.min(700, desc.length())),
                        mergeExtractedSkills(title + " " + desc, resumeSkills)
                );
                added++;
            }
        } catch (Exception ignored) {
        }
    }

    private void fetchJobicyJobs(Long userId, Set<String> resumeSkills) {
        try {
            JsonNode jobs = getJson("https://jobicy.com/api/v2/remote-jobs?count=25").path("jobs");
            if (!jobs.isArray()) return;
            long nowEpoch = Instant.now().getEpochSecond();
            int added = 0;
            for (JsonNode item : jobs) {
                if (added >= 6) break;
                String title = item.path("jobTitle").asText("");
                String company = item.path("companyName").asText("");
                String loc = item.path("jobGeo").asText("Anywhere");
                String url = item.path("url").asText("");
                String id = item.path("id").asText("");
                String pub = item.path("pubDate").asText("");
                String excerpt = item.path("jobExcerpt").asText("").replaceAll("<[^>]+>", " ").trim();

                if (!isIndiaOrWorldwide(loc) || !isRelevantEngineeringTitle(title) || url.isBlank()) continue;
                int hoursAgo = parseHoursIso(pub, nowEpoch, 18);
                savePublicFeedJob(
                        userId,
                        "jobicy-" + id,
                        title,
                        company,
                        loc,
                        url,
                        hoursAgo,
                        "LIVE Jobicy Public API",
                        excerpt,
                        mergeExtractedSkills(title + " " + excerpt, resumeSkills)
                );
                added++;
            }
        } catch (Exception ignored) {
        }
    }

    private void fetchHimalayasJobs(Long userId, Set<String> resumeSkills) {
        try {
            JsonNode jobs = getJson("https://himalayas.app/jobs/api?limit=25").path("jobs");
            if (!jobs.isArray()) return;
            long nowEpoch = Instant.now().getEpochSecond();
            int added = 0;
            for (JsonNode item : jobs) {
                if (added >= 6) break;
                String title = item.path("title").asText("");
                String company = item.path("companyName").asText("");
                String url = item.path("applicationLink").asText(item.path("guid").asText(""));
                long pubEpoch = item.path("pubDate").asLong(nowEpoch - 36000);
                int hoursAgo = (int) Math.max(1, Math.min(720, (nowEpoch - pubEpoch) / 3600));
                String excerpt = item.path("excerpt").asText("").replaceAll("<[^>]+>", " ").trim();
                String loc = item.path("locationRestrictions").isArray() && item.path("locationRestrictions").size() > 0
                        ? item.path("locationRestrictions").toString()
                        : "Remote / Worldwide";

                if (!isIndiaOrWorldwide(loc) || !isRelevantEngineeringTitle(title) || url.isBlank()) continue;
                savePublicFeedJob(
                        userId,
                        "himalayas-" + Integer.toHexString(url.hashCode()),
                        title,
                        company,
                        loc,
                        url,
                        hoursAgo,
                        "LIVE Himalayas Public API",
                        excerpt,
                        mergeExtractedSkills(title + " " + excerpt, resumeSkills)
                );
                added++;
            }
        } catch (Exception ignored) {
        }
    }

    private void fetchWwrRss(Long userId, Set<String> resumeSkills) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://weworkremotely.com/categories/remote-back-end-programming-jobs.rss"))
                    .timeout(Duration.ofSeconds(4))
                    .header("User-Agent", "ApplyPilot-India/0.2")
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) return;

            String xml = resp.body();
            Pattern itemPat = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL);
            Matcher m = itemPat.matcher(xml);
            long nowEpoch = Instant.now().getEpochSecond();
            int added = 0;
            while (m.find() && added < 5) {
                String block = m.group(1);
                String rawTitle = extractXmlTag(block, "title");
                String link = extractXmlTag(block, "link");
                String pubDate = extractXmlTag(block, "pubDate");
                String desc = extractXmlTag(block, "description").replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
                if (link.isBlank() || rawTitle.isBlank()) continue;

                int hoursAgo = parseRfc822Hours(pubDate, nowEpoch, 24);
                String[] parts = rawTitle.split(":", 2);
                String company = parts.length == 2 ? parts[0].trim() : "Remote Tech";
                String title = parts.length == 2 ? parts[1].trim() : rawTitle;

                savePublicFeedJob(
                        userId,
                        "wwr-" + Integer.toHexString(link.hashCode()),
                        title,
                        company,
                        "Remote (Worldwide / India)",
                        link,
                        hoursAgo,
                        "LIVE WeWorkRemotely RSS",
                        desc.substring(0, Math.min(600, desc.length())),
                        mergeExtractedSkills(title + " " + desc, resumeSkills)
                );
                added++;
            }
        } catch (Exception ignored) {
        }
    }

    private void fetchHnIndiaHiring(Long userId, Set<String> resumeSkills) {
        try {
            JsonNode hits = getJson("https://hn.algolia.com/api/v1/search_by_date?tags=comment&query=India+hiring+engineer&hitsPerPage=12").path("hits");
            if (!hits.isArray()) return;
            long nowEpoch = Instant.now().getEpochSecond();
            int added = 0;
            for (JsonNode item : hits) {
                if (added >= 4) break;
                String objectId = item.path("objectID").asText("");
                String comment = item.path("comment_text").asText("").replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
                long created = item.path("created_at_i").asLong(nowEpoch - 43200);
                int hoursAgo = (int) Math.max(1, Math.min(720, (nowEpoch - created) / 3600));
                if (comment.length() < 40 || !comment.toLowerCase().contains("india")) continue;

                String url = "https://news.ycombinator.com/item?id=" + objectId;
                savePublicFeedJob(
                        userId,
                        "hn-" + objectId,
                        "Software / Backend Engineer (HN India Hiring Thread)",
                        item.path("author").asText("Startup on HN"),
                        "India / Remote",
                        url,
                        hoursAgo,
                        "LIVE Hacker News Hiring API",
                        comment.substring(0, Math.min(700, comment.length())),
                        mergeExtractedSkills(comment, resumeSkills)
                );
                added++;
            }
        } catch (Exception ignored) {
        }
    }

    private void savePublicFeedJob(Long userId, String extKey, String title, String company, String location,
                                   String url, int hoursAgo, String sourceMethod,
                                   String description, String skills) {
        if (!isValidPortalDomain(JobPortal.PUBLIC_FEED, url)) return;
        JobPosting job = jobPostingRepository.findByUserIdAndPortalAndExternalKey(userId, JobPortal.PUBLIC_FEED, extKey)
                .orElseGet(JobPosting::new);
        job.setUserId(userId);
        job.setExternalKey(extKey);
        job.setPortal(JobPortal.PUBLIC_FEED);
        job.setPortalDomain(extractHost(url));
        job.setTitle(title);
        job.setCompany(company);
        job.setLocation(location);
        job.setSalaryDisplay("See posting (India / Remote)");
        job.setPostedHoursAgo(hoursAgo);
        job.setRequiredExperienceYears(1);
        job.setApplyUrl(url);
        job.setSourceMethod(sourceMethod);
        job.setSafetyMode(PortalSafetyMode.SAFE_PUBLIC_API);
        job.setDescription(description == null || description.isBlank() ? title : description);
        job.setRequiredSkills(skills);
        jobPostingRepository.save(job);
    }

    private void seedPortalJobs(Long userId, JobPortal portal, List<SeedSpec> specs) {
        for (SeedSpec spec : specs) {
            if (!isValidPortalDomain(portal, spec.url())) {
                throw new IllegalStateException("Portal isolation violation: " + spec.url() + " does not match " + portal);
            }
            JobPosting job = jobPostingRepository.findByUserIdAndPortalAndExternalKey(userId, portal, spec.extKey())
                    .orElseGet(JobPosting::new);
            job.setUserId(userId);
            job.setExternalKey(spec.extKey());
            job.setPortal(portal);
            job.setPortalDomain(extractHost(spec.url()));
            job.setTitle(spec.title());
            job.setCompany(spec.company());
            job.setLocation(spec.location());
            job.setSalaryMin(spec.salaryMin());
            job.setSalaryMax(spec.salaryMax());
            job.setSalaryDisplay(formatInrSalary(spec.salaryMin(), spec.salaryMax()));
            job.setPostedHoursAgo(spec.postedHoursAgo());
            job.setRequiredExperienceYears(spec.minYears());
            job.setApplyUrl(spec.url());
            job.setSourceMethod(spec.sourceMethod());
            job.setSafetyMode(portal.getDefaultSafetyMode());
            job.setDescription(spec.description());
            job.setRequiredSkills(spec.skills());
            jobPostingRepository.save(job);
        }
    }

    private List<SeedSpec> buildNaukriDemoSeed() {
        return List.of(
                new SeedSpec(
                        "nk-paytm-java-01",
                        "Software Engineer (Java / Spring Boot)",
                        "Paytm",
                        "Noida / Bengaluru, India",
                        1200000, 1800000, 5, 1,
                        "https://www.naukri.com/job-listings-software-engineer-java-spring-boot-paytm-sample",
                        "Demo Sample (Use 24h Naukri Search or Paste Real URL)",
                        "Build scalable payment microservices in Java, Spring Boot, Kafka, Redis, and PostgreSQL.",
                        "Java, Spring Boot, Kafka, Redis, PostgreSQL, REST APIs, Docker"
                ),
                new SeedSpec(
                        "nk-swiggy-be-02",
                        "Backend Engineer (Node.js / Java)",
                        "Swiggy",
                        "Bengaluru, India",
                        1400000, 2200000, 14, 1,
                        "https://www.naukri.com/job-listings-backend-engineer-swiggy-sample",
                        "Demo Sample (Use 24h Naukri Search or Paste Real URL)",
                        "Own order lifecycle APIs with Java/Node.js, MySQL, PostgreSQL, and AWS.",
                        "Java, Node.js, Spring Boot, PostgreSQL, MySQL, AWS, Git"
                )
        );
    }

    private List<SeedSpec> buildLinkedInDemoSeed() {
        return List.of(
                new SeedSpec(
                        "li-in-razorpay-01",
                        "Software Development Engineer - Backend (Java / Go)",
                        "Razorpay",
                        "Bengaluru, India",
                        1500000, 2200000, 6, 1,
                        "https://www.linkedin.com/jobs/view/razorpay-sde-backend-india-sample",
                        "Demo Sample (Use 24h LinkedIn Search or Paste LinkedIn Posts)",
                        "Build reliable ledger & settlement APIs using Java, Spring Boot, Go, Kafka, Redis, and PostgreSQL.",
                        "Java, Spring Boot, Go, Kafka, Redis, PostgreSQL, Docker"
                ),
                new SeedSpec(
                        "li-in-zomato-fs-02",
                        "Full Stack Engineer (Node.js / React / AI)",
                        "Zomato",
                        "Gurugram, India",
                        1300000, 2000000, 11, 1,
                        "https://www.linkedin.com/jobs/view/zomato-fullstack-engineer-india-sample",
                        "Demo Sample (Use 24h LinkedIn Search or Paste LinkedIn Posts)",
                        "Build customer and internal AI workflow tools using React.js, Next.js, Node.js, PostgreSQL, and LLM/RAG pipelines.",
                        "Node.js, React.js, Next.js, PostgreSQL, TypeScript, LLM, RAG"
                )
        );
    }

    private List<SeedSpec> buildFounditDemoSeed() {
        return List.of(
                new SeedSpec(
                        "fd-in-infosys-01",
                        "Java Spring Boot & Microservices Developer",
                        "Infosys",
                        "Pune / Bengaluru, India",
                        900000, 1400000, 9, 1,
                        "https://www.foundit.in/job/java-spring-boot-developer-sample",
                        "Demo Sample (Use Foundit Search or Paste Real URL)",
                        "Develop enterprise REST APIs in Java, Spring Boot, PostgreSQL, Docker, and CI/CD.",
                        "Java, Spring Boot, PostgreSQL, REST APIs, Docker, Git"
                )
        );
    }

    private List<SeedSpec> buildIndeedDemoSeed() {
        return List.of(
                new SeedSpec(
                        "in-in-freshworks-01",
                        "Software Engineer (Java / Node.js / React)",
                        "Freshworks",
                        "Chennai / Bengaluru, India",
                        1200000, 1800000, 8, 1,
                        "https://in.indeed.com/viewjob?jk=freshworks-india-swe-sample",
                        "Demo Sample (Use 24h Indeed Search or Paste Real URL)",
                        "Build SaaS backend APIs and React dashboards with PostgreSQL, Redis, Kafka, and AWS.",
                        "Java, Node.js, React.js, PostgreSQL, Redis, Kafka, AWS"
                )
        );
    }

    private JsonNode getJson(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(4))
                .header("User-Agent", "ApplyPilot-India/0.2")
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            return objectMapper.createObjectNode();
        }
        return objectMapper.readTree(resp.body());
    }

    private Set<String> extractResumeSkillSet(CandidateProfile profile) {
        if (profile == null) return Set.of("java", "spring boot", "node.js", "react.js", "postgresql", "kafka", "aws");
        String source = (profile.getExtractedSkills() != null ? profile.getExtractedSkills() : "")
                + "\n" + (profile.getRawCvText() != null ? profile.getRawCvText() : "");
        List<String> extracted = resumeParserService.extractSkills(source);
        Set<String> set = new LinkedHashSet<>();
        for (String s : extracted) set.add(s.toLowerCase());
        return set;
    }

    private boolean isIndiaOrRemote(String loc) {
        String low = loc == null ? "" : loc.toLowerCase();
        return INDIA_LOCATIONS.stream().anyMatch(low::contains);
    }

    private boolean isIndiaOrWorldwide(String loc) {
        String low = loc == null ? "" : loc.toLowerCase();
        return low.contains("india") || low.contains("worldwide") || low.contains("anywhere")
                || low.contains("apac") || low.contains("global") || low.isBlank();
    }

    private boolean isRelevantEngineeringTitle(String title) {
        String low = title == null ? "" : title.toLowerCase();
        return low.contains("engineer") || low.contains("developer") || low.contains("software")
                || low.contains("backend") || low.contains("full stack") || low.contains("fullstack")
                || low.contains("java") || low.contains("node") || low.contains("ai") || low.contains("sde");
    }

    private String inferSkillsFromTitleAndProfile(String title, Set<String> resumeSkills) {
        List<String> extracted = resumeParserService.extractSkills(title);
        if (!extracted.isEmpty()) return String.join(", ", extracted);
        return resumeSkills.isEmpty() ? "Java, Spring Boot, Node.js, PostgreSQL" : "Java, Spring Boot, Node.js, PostgreSQL, React.js, AWS";
    }

    private String mergeExtractedSkills(String text, Set<String> resumeSkills) {
        List<String> extracted = resumeParserService.extractSkills(text);
        if (!extracted.isEmpty()) return String.join(", ", extracted);
        return "Java, Node.js, PostgreSQL, React.js";
    }

    private int parseHoursIso(String raw, long nowEpoch, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            long ts = Instant.parse(raw.replaceFirst("([+-]\\d{2}:\\d{2})$", "Z")).getEpochSecond();
            return (int) Math.max(1, Math.min(720, Math.abs(nowEpoch - ts) / 3600));
        } catch (Exception e) {
            return fallback;
        }
    }

    private int parseRfc822Hours(String raw, long nowEpoch, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            long ts = ZonedDateTime.parse(raw.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond();
            return (int) Math.max(1, Math.min(720, Math.abs(nowEpoch - ts) / 3600));
        } catch (Exception e) {
            return fallback;
        }
    }

    private String extractXmlTag(String xml, String tag) {
        Matcher m = Pattern.compile("<" + tag + ">(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</" + tag + ">", Pattern.DOTALL).matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }

    private String inferTitleFromPost(String url, String snippet) {
        String lower = snippet.toLowerCase();
        if (lower.contains("java")) return "Java / Backend Engineer (LinkedIn Post)";
        if (lower.contains("node")) return "Node.js / Backend Engineer (LinkedIn Post)";
        if (lower.contains("full stack") || lower.contains("fullstack")) return "Full Stack Engineer (LinkedIn Post)";
        if (lower.contains("ai") || lower.contains("llm")) return "AI / Software Engineer (LinkedIn Post)";
        if (!snippet.isBlank()) {
            return snippet.length() > 68 ? snippet.substring(0, 68) + "..." : snippet;
        }
        return "Hiring Post (" + url.substring(url.lastIndexOf('/') + 1) + ")";
    }

    private String inferCompanyFromUrlOrText(String url, String email) {
        if (email != null && email.contains("@")) {
            String dom = email.substring(email.indexOf('@') + 1).split("\\.")[0];
            if (!List.of("gmail", "yahoo", "outlook", "hotmail").contains(dom.toLowerCase())) {
                return capitalize(dom);
            }
        }
        Matcher m = Pattern.compile("linkedin\\.com/posts/([a-zA-Z0-9-]+?)(?:_|-)").matcher(url);
        if (m.find()) {
            return capitalize(m.group(1).replace('-', ' '));
        }
        return "LinkedIn Hiring Post";
    }

    private Set<JobPortal> parseEnabledPortals(String csv) {
        if (csv == null || csv.isBlank()) {
            return EnumSet.allOf(JobPortal.class);
        }
        Set<JobPortal> set = EnumSet.noneOf(JobPortal.class);
        for (String token : csv.split(",")) {
            try {
                set.add(JobPortal.valueOf(token.trim().toUpperCase()));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return set.isEmpty() ? EnumSet.allOf(JobPortal.class) : set;
    }

    private String extractHost(String url) {
        try {
            return Objects.requireNonNullElse(URI.create(url).getHost(), "");
        } catch (Exception e) {
            return "";
        }
    }

    private String formatInrSalary(Integer min, Integer max) {
        if (min == null && max == null) return "Not disclosed";
        if (min != null && max != null) {
            return String.format("₹%.1fL - ₹%.1fL / yr", min / 100000.0, max / 100000.0);
        }
        return min != null ? String.format("From ₹%.1fL / yr", min / 100000.0) : String.format("Up to ₹%.1fL / yr", max / 100000.0);
    }

    private String capitalize(String s) {
        if (s == null || s.isBlank()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private record SeedSpec(
            String extKey,
            String title,
            String company,
            String location,
            int salaryMin,
            int salaryMax,
            int postedHoursAgo,
            int minYears,
            String url,
            String sourceMethod,
            String description,
            String skills
    ) {}
}
