package com.applypilot.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ResumeParserService {

    private static final List<String> KNOWN_SKILLS = List.of(
            "Java", "Spring Boot", "Spring", "Node.js", "Next.js", "React.js", "React",
            "TypeScript", "JavaScript", "Python", "Go", "SQL", "PostgreSQL", "MySQL",
            "Redis", "Kafka", "Apache Kafka", "pgvector", "SAP HANA", "SAP CAP",
            "Docker", "Kubernetes", "AWS", "EC2", "GCP", "Azure", "Microservices",
            "REST", "REST APIs", "GraphQL", "gRPC", "FastAPI", "Playwright",
            "Ollama", "Gemini", "Groq", "LLM", "RAG", "LangChain", "Hibernate",
            "JPA", "Maven", "Gradle", "Git", "CI/CD", "GitHub Actions", "Jenkins",
            "Terraform", "Linux", "RabbitMQ", "Elasticsearch", "MongoDB", "OAuth2",
            "JWT", "JUnit", "System Design", "Informatica", "Webflow"
    );

    public String extractText(MultipartFile file) throws IOException {
        String filename = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase() : "";
        byte[] bytes = file.getBytes();
        if (filename.endsWith(".pdf")) {
            return extractPdfBytes(bytes);
        }
        return new String(bytes, StandardCharsets.UTF_8).trim();
    }

    public String extractTextFromFile(Path path) throws IOException {
        byte[] bytes = Files.readAllBytes(path);
        String name = path.getFileName().toString().toLowerCase();
        if (name.endsWith(".pdf")) {
            return extractPdfBytes(bytes);
        }
        return new String(bytes, StandardCharsets.UTF_8).trim();
    }

    private String extractPdfBytes(byte[] bytes) throws IOException {
        try (PDDocument document = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            return stripper.getText(document).trim();
        }
    }

    public List<String> extractSkills(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String lower = " " + text.toLowerCase() + " ";
        List<String> found = new ArrayList<>();
        for (String skill : KNOWN_SKILLS) {
            String needle = skill.toLowerCase();
            if (needle.length() <= 3) {
                Pattern p = Pattern.compile("(?<![a-z0-9])" + Pattern.quote(needle) + "(?![a-z0-9])");
                if (p.matcher(lower).find()) {
                    found.add(skill);
                }
            } else if (lower.contains(needle)) {
                found.add(skill);
            }
        }
        return found;
    }

    public int estimateYearsExperience(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        Pattern p = Pattern.compile("(\\d{1,2})\\+?\\s*(?:years?|yrs?)\\s+(?:of\\s+)?(?:experience|exp)?", Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(text);
        int maxYears = 0;
        while (m.find()) {
            try {
                int y = Integer.parseInt(m.group(1));
                if (y <= 35 && y > maxYears) {
                    maxYears = y;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return maxYears;
    }
}
