package com.applypilot.model;

public enum JobPortal {
    PUBLIC_FEED(
            "India ATS & 24h Public Feeds",
            "greenhouse.io / lever.co / remotive.com",
            "https://boards.greenhouse.io",
            PortalSafetyMode.SAFE_PUBLIC_API,
            "Live permitted India company ATS boards (Groww, Stripe, CRED, MongoDB, Coinbase, Rubrik, Zscaler) + 24h public APIs & RSS feeds."
    ),
    LINKEDIN(
            "LinkedIn (Jobs & Posts)",
            "linkedin.com",
            "https://www.linkedin.com/jobs",
            PortalSafetyMode.APPROVAL_REQUIRED,
            "Strictly isolated LinkedIn lane for both LinkedIn Jobs and LinkedIn Posts (past 24h). Zero automated login scraping."
    ),
    NAUKRI(
            "Naukri.com (India)",
            "naukri.com",
            "https://www.naukri.com",
            PortalSafetyMode.ASSISTED_BROWSER_REVIEW,
            "Isolated Naukri India lane. Use the 24h search link + Chrome Extension autofill in your normal browser."
    ),
    FOUNDIT(
            "Foundit.in (India)",
            "foundit.in",
            "https://www.foundit.in",
            PortalSafetyMode.ASSISTED_BROWSER_REVIEW,
            "Isolated Foundit India lane. Keeps Foundit links separate from Naukri and LinkedIn."
    ),
    INDEED(
            "Indeed India",
            "indeed.com",
            "https://in.indeed.com",
            PortalSafetyMode.ASSISTED_BROWSER_REVIEW,
            "Isolated Indeed India lane (past 24h filter). Opens safely in your regular browser."
    );

    private final String displayName;
    private final String expectedDomain;
    private final String baseUrl;
    private final PortalSafetyMode defaultSafetyMode;
    private final String complianceNote;

    JobPortal(String displayName, String expectedDomain, String baseUrl,
              PortalSafetyMode defaultSafetyMode, String complianceNote) {
        this.displayName = displayName;
        this.expectedDomain = expectedDomain;
        this.baseUrl = baseUrl;
        this.defaultSafetyMode = defaultSafetyMode;
        this.complianceNote = complianceNote;
    }

    public String getDisplayName() { return displayName; }
    public String getExpectedDomain() { return expectedDomain; }
    public String getBaseUrl() { return baseUrl; }
    public PortalSafetyMode getDefaultSafetyMode() { return defaultSafetyMode; }
    public String getComplianceNote() { return complianceNote; }
}
