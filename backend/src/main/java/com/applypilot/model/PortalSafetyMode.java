package com.applypilot.model;

public enum PortalSafetyMode {
    SAFE_PUBLIC_API("Permitted API / Direct Feed"),
    ASSISTED_BROWSER_REVIEW("Playwright Pre-fill + User Click"),
    APPROVAL_REQUIRED("Strict Human-Only Portal Submit");

    private final String label;

    PortalSafetyMode(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
