package com.medsetgo.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The pretend customer systems' memory: their master data, the tokens their
 * OAuth server issued, and every document they were asked to post. Tests read
 * {@link #received} to check exactly what MedsetGo sent.
 */
@Component
@ConditionalOnProperty(name = "medsetgo.simulator.enabled", havingValue = "true", matchIfMissing = true)
public class SimState {

    public static final String CLIENT_ID = "medsetgo-acme";
    public static final String CLIENT_SECRET = "acme-secret-2026";
    public static final String SAP_USER = "SAPUSER";
    public static final String SAP_PASSWORD = "Welcome1";
    public static final String REST_API_KEY = "zen-live-key-123";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final ObjectMapper mapper;
    private final long tokenTtlSeconds;

    ObjectNode sap;
    ObjectNode rest;

    final Map<String, Instant> accessTokens = new ConcurrentHashMap<>();
    final Map<String, String> refreshTokens = new ConcurrentHashMap<>();
    final Map<String, String> authCodes = new ConcurrentHashMap<>();
    final Map<String, String> csrfBySession = new ConcurrentHashMap<>();
    final AtomicInteger tokenRequests = new AtomicInteger();
    final AtomicLong materialDocs = new AtomicLong(4900000100L);
    final AtomicLong billingDocs = new AtomicLong(90000100L);
    final AtomicLong restDocs = new AtomicLong(10000);

    /** Every modifying call the simulators accepted or refused, newest last. */
    public final List<ObjectNode> received = new CopyOnWriteArrayList<>();

    public SimState(ObjectMapper mapper, @Value("${medsetgo.simulator.token-ttl-seconds:3600}") long tokenTtlSeconds) {
        this.mapper = mapper;
        this.tokenTtlSeconds = tokenTtlSeconds;
    }

    @PostConstruct
    public synchronized void reset() {
        sap = load("sim/acme-sap.json");
        rest = load("sim/zenith-rest.json");
        accessTokens.clear();
        refreshTokens.clear();
        authCodes.clear();
        csrfBySession.clear();
        received.clear();
        tokenRequests.set(0);
    }

    private ObjectNode load(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return (ObjectNode) mapper.readTree(in);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot load simulator data " + path, e);
        }
    }

    String issueAccessToken() {
        String token = random();
        accessTokens.put(token, Instant.now().plusSeconds(tokenTtlSeconds));
        return token;
    }

    long tokenTtlSeconds() {
        return tokenTtlSeconds;
    }

    boolean validAccessToken(String token) {
        Instant exp = token == null ? null : accessTokens.get(token);
        return exp != null && exp.isAfter(Instant.now());
    }

    /** Lets a test pretend every issued token has expired. */
    public void expireAllTokens() {
        accessTokens.replaceAll((k, v) -> Instant.EPOCH);
    }

    public int tokenRequests() {
        return tokenRequests.get();
    }

    static String random() {
        byte[] raw = new byte[18];
        RANDOM.nextBytes(raw);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }

    ObjectNode log(String system, String operation, JsonNode request, String outcome) {
        ObjectNode entry = mapper.createObjectNode();
        entry.put("system", system);
        entry.put("operation", operation);
        entry.put("outcome", outcome);
        entry.put("at", Instant.now().toString());
        entry.set("request", request);
        received.add(entry);
        return entry;
    }

    ArrayNode array(ObjectNode root, String field) {
        return (ArrayNode) root.get(field);
    }

    ObjectMapper mapper() {
        return mapper;
    }
}
