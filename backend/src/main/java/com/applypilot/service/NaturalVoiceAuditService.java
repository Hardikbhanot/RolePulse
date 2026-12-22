package com.applypilot.service;

import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class NaturalVoiceAuditService {

    private static final Map<String, String> CLICHE_REPLACEMENTS = new LinkedHashMap<>();

    static {
        CLICHE_REPLACEMENTS.put("spearheaded", "led");
        CLICHE_REPLACEMENTS.put("leveraged", "used");
        CLICHE_REPLACEMENTS.put("leverage", "use");
        CLICHE_REPLACEMENTS.put("utilized", "used");
        CLICHE_REPLACEMENTS.put("utilize", "use");
        CLICHE_REPLACEMENTS.put("orchestrated", "coordinated");
        CLICHE_REPLACEMENTS.put("synergized", "worked across");
        CLICHE_REPLACEMENTS.put("cutting-edge", "modern");
        CLICHE_REPLACEMENTS.put("state-of-the-art", "modern");
        CLICHE_REPLACEMENTS.put("results-driven", "practical");
        CLICHE_REPLACEMENTS.put("fast-paced environment", "high-throughput team");
        CLICHE_REPLACEMENTS.put("proven track record", "experience");
        CLICHE_REPLACEMENTS.put("robust", "reliable");
        CLICHE_REPLACEMENTS.put("seamless", "smooth");
        CLICHE_REPLACEMENTS.put("seamlessly", "smoothly");
        CLICHE_REPLACEMENTS.put("holistic", "end-to-end");
        CLICHE_REPLACEMENTS.put("delve", "dig");
        CLICHE_REPLACEMENTS.put("tapestry", "mix");
        CLICHE_REPLACEMENTS.put("endeavor", "work");
        CLICHE_REPLACEMENTS.put("i am writing to express my keen interest in", "I'm applying for");
        CLICHE_REPLACEMENTS.put("i am excited to apply for", "I'm applying for");
        CLICHE_REPLACEMENTS.put("i am confident that my skills", "My background");
        CLICHE_REPLACEMENTS.put("passionate about", "focused on");
    }

    public record AuditResult(int naturalnessScore, List<String> flaggedPhrases, String deClichedText) {}

    public AuditResult auditAndHumanize(String text) {
        if (text == null || text.isBlank()) {
            return new AuditResult(100, List.of(), "");
        }
        List<String> flagged = new ArrayList<>();
        String cleaned = text;

        for (Map.Entry<String, String> entry : CLICHE_REPLACEMENTS.entrySet()) {
            String cliche = entry.getKey();
            Pattern p = Pattern.compile("(?i)\\b" + Pattern.quote(cliche) + "\\b");
            Matcher m = p.matcher(cleaned);
            if (m.find()) {
                flagged.add(cliche);
                cleaned = m.replaceAll(Matcher.quoteReplacement(entry.getValue()));
            }
        }

        // Penalize overly long robotic uniform sentences or excessive exclamation marks
        int penalty = flagged.size() * 8;
        long exclamationCount = text.chars().filter(c -> c == '!').count();
        if (exclamationCount > 1) {
            penalty += (int) (exclamationCount * 4);
            flagged.add("excessive-exclamation-marks");
        }
        int score = Math.max(35, 100 - penalty);
        return new AuditResult(score, flagged, cleaned);
    }
}
