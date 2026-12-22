package com.applypilot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

@Service
public class AiProviderService {

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final Environment environment;

    @Value("${applypilot.ai.provider:ollama}")
    private String configuredProvider;

    @Value("${applypilot.ai.gemini-api-key:}")
    private String geminiApiKey;

    @Value("${applypilot.ai.gemini-model:gemini-2.5-flash}")
    private String geminiModel;

    @Value("${applypilot.ai.ollama-url:http://localhost:11434}")
    private String ollamaUrl;

    @Value("${applypilot.ai.ollama-model:llama3.1}")
    private String ollamaModel;

    private volatile String runtimeOverride = null;

    public AiProviderService(ObjectMapper objectMapper, Environment environment) {
        this.objectMapper = objectMapper;
        this.environment = environment;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .build();
    }

    public void setRuntimeProviderOverride(String mode) {
        if (mode == null || mode.isBlank() || "auto".equalsIgnoreCase(mode)) {
            this.runtimeOverride = null;
        } else {
            this.runtimeOverride = mode.trim().toLowerCase();
        }
    }

    public Map<String, Object> getProviderStatus() {
        boolean geminiReady = geminiApiKey != null && !geminiApiKey.isBlank();
        boolean ollamaReady = isOllamaReachable();
        String active = resolveActiveProvider(geminiReady, ollamaReady);
        String profiles = String.join(",", environment.getActiveProfiles());
        if (profiles.isBlank()) profiles = "local";

        return Map.of(
                "activeProvider", active,
                "configuredMode", effectivePref(),
                "springProfiles", profiles,
                "geminiConfigured", geminiReady,
                "geminiModel", geminiModel,
                "ollamaReachable", ollamaReady,
                "ollamaUrl", ollamaUrl,
                "ollamaModel", ollamaModel,
                "modeDescription", switch (active) {
                    case "GEMINI" -> "Deployed Mode · Gemini API (" + geminiModel + ")";
                    case "OLLAMA" -> "Local Mode · Ollama (" + ollamaModel + ")";
                    default -> effectivePref().equals("ollama")
                            ? "Local Fallback Engine (install/start Ollama on :11434 for local LLM)"
                            : "Offline Natural Grounded Engine (set GEMINI_API_KEY for deployed Gemini)";
                }
        );
    }

    public record AiGeneration(String text, String providerUsed) {}

    public AiGeneration generateText(String systemPrompt, String userPrompt, Supplier<String> offlineFallback) {
        boolean geminiReady = geminiApiKey != null && !geminiApiKey.isBlank();
        boolean ollamaReady = isOllamaReachable();
        String active = resolveActiveProvider(geminiReady, ollamaReady);

        if ("GEMINI".equals(active)) {
            try {
                String out = callGemini(systemPrompt, userPrompt);
                if (out != null && !out.isBlank()) {
                    return new AiGeneration(out.trim(), "GEMINI");
                }
            } catch (Exception ignored) {
            }
        }
        if ("OLLAMA".equals(active)) {
            try {
                String out = callOllama(systemPrompt, userPrompt, false);
                if (out != null && !out.isBlank()) {
                    return new AiGeneration(out.trim(), "OLLAMA");
                }
            } catch (Exception ignored) {
            }
        }
        return new AiGeneration(offlineFallback.get(), "OFFLINE_NATURAL_ENGINE");
    }

    public AiGeneration generateStructuredJson(String systemPrompt, String userPrompt,
                                               Map<String, Object> responseSchema,
                                               Supplier<String> offlineFallback) {
        boolean geminiReady = geminiApiKey != null && !geminiApiKey.isBlank();
        boolean ollamaReady = isOllamaReachable();
        String active = resolveActiveProvider(geminiReady, ollamaReady);

        if ("GEMINI".equals(active)) {
            try {
                String out = callGeminiStructured(systemPrompt, userPrompt, responseSchema);
                if (out != null && !out.isBlank()) {
                    return new AiGeneration(out.trim(), "GEMINI");
                }
            } catch (Exception ignored) {
            }
        }
        if ("OLLAMA".equals(active)) {
            try {
                String out = callOllama(systemPrompt, userPrompt, true);
                if (out != null && !out.isBlank()) {
                    return new AiGeneration(out.trim(), "OLLAMA");
                }
            } catch (Exception ignored) {
            }
        }
        return new AiGeneration(offlineFallback.get(), "OFFLINE_NATURAL_ENGINE");
    }

    private String effectivePref() {
        String raw = runtimeOverride != null ? runtimeOverride : configuredProvider;
        return raw == null ? "ollama" : raw.trim().toLowerCase();
    }

    private String resolveActiveProvider(boolean geminiReady, boolean ollamaReady) {
        String pref = effectivePref();
        if ("gemini".equals(pref)) {
            if (geminiReady) return "GEMINI";
            if (ollamaReady) return "OLLAMA";
            return "OFFLINE";
        }
        if ("ollama".equals(pref)) {
            if (ollamaReady) return "OLLAMA";
            if (geminiReady) return "GEMINI";
            return "OFFLINE";
        }
        if ("offline".equals(pref)) return "OFFLINE";
        if (ollamaReady) return "OLLAMA";
        if (geminiReady) return "GEMINI";
        return "OFFLINE";
    }

    private boolean isOllamaReachable() {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(ollamaUrl + "/api/tags"))
                    .timeout(Duration.ofMillis(700))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300;
        } catch (Exception e) {
            return false;
        }
    }

    private String callGemini(String systemPrompt, String userPrompt) throws Exception {
        return callGeminiWithConfig(systemPrompt, userPrompt, Map.of("temperature", 0.35));
    }

    private String callGeminiStructured(String systemPrompt, String userPrompt, Map<String, Object> schema) throws Exception {
        return callGeminiWithConfig(systemPrompt, userPrompt, Map.of(
                "temperature", 0.25,
                "responseMimeType", "application/json",
                "responseSchema", schema
        ));
    }

    private String callGeminiWithConfig(String systemPrompt, String userPrompt, Map<String, Object> genConfig) throws Exception {
        String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                + geminiModel + ":generateContent?key=" + geminiApiKey;
        Map<String, Object> body = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
                "contents", List.of(Map.of("parts", List.of(Map.of("text", userPrompt)))),
                "generationConfig", genConfig
        );
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(25))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            return null;
        }
        JsonNode root = objectMapper.readTree(resp.body());
        JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
        return textNode.isMissingNode() ? null : textNode.asText();
    }

    private String callOllama(String systemPrompt, String userPrompt, boolean jsonFormat) throws Exception {
        Map<String, Object> body = jsonFormat
                ? Map.of("model", ollamaModel, "system", systemPrompt, "prompt", userPrompt, "format", "json", "stream", false)
                : Map.of("model", ollamaModel, "system", systemPrompt, "prompt", userPrompt, "stream", false);
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(ollamaUrl + "/api/generate"))
                .timeout(Duration.ofSeconds(45))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            return null;
        }
        JsonNode root = objectMapper.readTree(resp.body());
        JsonNode textNode = root.path("response");
        return textNode.isMissingNode() ? null : textNode.asText();
    }
}
