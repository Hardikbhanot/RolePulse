package com.applypilot.security;

import com.applypilot.model.AppUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

@Service
public class AuthService {

    private static final int ITERATIONS = 120_000;
    private static final int KEY_LENGTH = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ObjectMapper objectMapper;

    @Value("${rolepulse.auth.secret:dev-only-secret-change-in-env}")
    private String authSecret;

    public AuthService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String hashPassword(String rawPassword) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[] hash = pbkdf2(rawPassword.toCharArray(), salt);
        return Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(hash);
    }

    public boolean verifyPassword(String rawPassword, String storedHash) {
        if (rawPassword == null || storedHash == null || !storedHash.contains(":")) return false;
        String[] parts = storedHash.split(":", 2);
        byte[] salt = Base64.getDecoder().decode(parts[0]);
        byte[] expected = Base64.getDecoder().decode(parts[1]);
        byte[] actual = pbkdf2(rawPassword.toCharArray(), salt);
        return MessageDigest.isEqual(expected, actual);
    }

    public String issueToken(AppUser user, long ttlSeconds) {
        try {
            long exp = Instant.now().plusSeconds(ttlSeconds).getEpochSecond();
            Map<String, Object> payload = Map.of(
                    "uid", user.getId(),
                    "email", user.getEmail(),
                    "name", user.getName(),
                    "exp", exp
            );
            String payloadB64 = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(objectMapper.writeValueAsBytes(payload));
            String sigB64 = sign(payloadB64);
            return payloadB64 + "." + sigB64;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign token", e);
        }
    }

    public String issueOAuthState(Long userId) {
        try {
            long exp = Instant.now().plusSeconds(600).getEpochSecond();
            Map<String, Object> payload = Map.of("uid", userId, "exp", exp, "kind", "gmail_oauth");
            String payloadB64 = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(objectMapper.writeValueAsBytes(payload));
            return payloadB64 + "." + sign(payloadB64);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign OAuth state", e);
        }
    }

    public record TokenClaims(Long userId, String email, String name) {}

    public Optional<TokenClaims> verifyToken(String token) {
        if (token == null || token.isBlank() || !token.contains(".")) {
            return Optional.empty();
        }
        try {
            String[] parts = token.split("\\.", 2);
            String payloadB64 = parts[0];
            String sigB64 = parts[1];
            String expectedSig = sign(payloadB64);
            if (!MessageDigest.isEqual(
                    sigB64.getBytes(StandardCharsets.UTF_8),
                    expectedSig.getBytes(StandardCharsets.UTF_8))) {
                return Optional.empty();
            }
            byte[] jsonBytes = Base64.getUrlDecoder().decode(payloadB64);
            JsonNode node = objectMapper.readTree(jsonBytes);
            long exp = node.path("exp").asLong(0);
            if (exp < Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            long uid = node.path("uid").asLong(0);
            if (uid <= 0) return Optional.empty();
            return Optional.of(new TokenClaims(
                    uid,
                    node.path("email").asText(""),
                    node.path("name").asText("")
            ));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private byte[] pbkdf2(char[] password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, KEY_LENGTH);
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("PBKDF2 failed", e);
        }
    }

    private String sign(String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(authSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }
}
