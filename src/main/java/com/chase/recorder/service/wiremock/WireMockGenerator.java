package com.chase.recorder.service.wiremock;

import com.chase.recorder.config.RecorderProperties;
import com.chase.recorder.model.CapturedCall;
import com.chase.recorder.model.WireMockStub;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure stub generator: converts {@link CapturedCall} objects into WireMock-compatible
 * JSON mappings. Persistence is the responsibility of a
 * {@link com.chase.recorder.service.storage.RecordingStore}.
 */
@Slf4j
public class WireMockGenerator {

    /** Headers to strip from stubs (session-specific, not useful for replay). */
    private static final Set<String> STRIP_REQUEST_HEADERS = Set.of(
            "cookie", "authorization", "x-csrf-token", "x-request-id",
            "x-trace-id", "x-correlation-id", "sec-ch-ua", "sec-ch-ua-mobile",
            "sec-ch-ua-platform", "sec-fetch-dest", "sec-fetch-mode",
            "sec-fetch-site", "referer", "origin"
    );

    private static final Set<String> STRIP_RESPONSE_HEADERS = Set.of(
            "set-cookie", "x-request-id", "x-trace-id", "x-correlation-id",
            "strict-transport-security", "x-frame-options", "x-xss-protection",
            "x-content-type-options", "content-security-policy", "date", "server",
            "via", "x-cache", "x-amz-cf-id", "x-amz-cf-pop"
    );

    private static final Set<String> IMPORTANT_REQUEST_HEADERS = Set.of(
            "accept", "content-type", "x-jpmc-csrf-token"
    );

    private final RecorderProperties props;
    private final ObjectMapper mapper;

    private final String lob;
    private final String requester;

    /**
     * @param lob       pre-sanitized line of business (stamped into stub metadata)
     * @param requester pre-sanitized requester id (stamped into stub metadata)
     */
    public WireMockGenerator(RecorderProperties props, ObjectMapper mapper,
                             String lob, String requester) {
        this.props = props;
        this.mapper = mapper;
        this.lob = lob;
        this.requester = requester;
    }

    // ── helpers ───────────────────────────────────────────────────────────

    /** Lightweight URL split into raw path and raw query, tolerant of fragments. */
    private record UrlParts(String path, String query) {
    }

    private UrlParts parseUrl(String url) {
        try {
            URI uri = new URI(url);
            String path = uri.getRawPath() != null ? uri.getRawPath() : "";
            String query = uri.getRawQuery();
            return new UrlParts(path, query);
        } catch (Exception e) {
            // Fall back to manual parsing for URLs the strict URI parser rejects.
            String rest = url;
            int scheme = rest.indexOf("://");
            if (scheme >= 0) {
                rest = rest.substring(scheme + 3);
                int slash = rest.indexOf('/');
                rest = slash >= 0 ? rest.substring(slash) : "/";
            }
            String query = null;
            int hash = rest.indexOf('#');
            if (hash >= 0) {
                rest = rest.substring(0, hash);
            }
            int q = rest.indexOf('?');
            if (q >= 0) {
                query = rest.substring(q + 1);
                rest = rest.substring(0, q);
            }
            return new UrlParts(rest, query);
        }
    }

    private String extractPathStub(String url) {
        String path = parseUrl(url).path();
        // strip leading/trailing slashes
        path = path.replaceAll("^/+", "").replaceAll("/+$", "");
        String[] segments = path.isEmpty() ? new String[0] : path.split("/");
        // last 3 segments max
        int start = Math.max(0, segments.length - 3);
        StringBuilder stub = new StringBuilder();
        for (int i = start; i < segments.length; i++) {
            if (stub.length() > 0) {
                stub.append("_");
            }
            stub.append(segments[i]);
        }
        String cleaned = stub.toString().replaceAll("[^a-zA-Z0-9_]", "_");
        return cleaned.length() > 60 ? cleaned.substring(0, 60) : cleaned;
    }

    private String md5Short(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.substring(0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String makeFilename(CapturedCall call) {
        String method = call.method().toUpperCase();
        String pathStub = extractPathStub(call.url());
        String hashInput = call.url() + ":" + (call.requestBody() != null ? call.requestBody() : "");
        return method + "_" + pathStub + "_" + md5Short(hashInput) + ".json";
    }

    private Map<String, String> filterHeaders(Map<String, String> headers, Set<String> stripSet) {
        Map<String, String> out = new LinkedHashMap<>();
        if (headers == null) {
            return out;
        }
        headers.forEach((k, v) -> {
            if (!stripSet.contains(k.toLowerCase())) {
                out.put(k, v);
            }
        });
        return out;
    }

    /**
     * Escape Java-regex metacharacters in a URL path while keeping {@code .} literal.
     */
    private String escapePathKeepDot(String path) {
        StringBuilder sb = new StringBuilder();
        for (char c : path.toCharArray()) {
            if (c == '.') {
                sb.append('.');
            } else if ("\\[](){}*+-?^$|".indexOf(c) >= 0) {
                sb.append('\\').append(c);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Parse a query string into key -> ordered list of decoded values (blank values are skipped). */
    private Map<String, List<String>> parseQuery(String query) {
        Map<String, List<String>> params = new LinkedHashMap<>();
        if (query == null || query.isEmpty()) {
            return params;
        }
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String key = eq >= 0 ? pair.substring(0, eq) : pair;
            String value = eq >= 0 ? pair.substring(eq + 1) : "";
            if (value.isEmpty()) {
                continue; // drop blank values
            }
            try {
                key = URLDecoder.decode(key, StandardCharsets.UTF_8);
                value = URLDecoder.decode(value, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                // Malformed %-escape in a captured URL — keep the raw key/value.
            }
            params.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
        }
        return params;
    }

    private Map<String, Object> buildRequestMatcher(CapturedCall call) {
        UrlParts parts = parseUrl(call.url());

        Map<String, Object> matcher = new LinkedHashMap<>();
        matcher.put("method", call.method().toUpperCase());
        matcher.put("urlPathPattern", escapePathKeepDot(parts.path()));

        Map<String, List<String>> queryParams = parseQuery(parts.query());
        if (!queryParams.isEmpty()) {
            Map<String, Object> qp = new LinkedHashMap<>();
            queryParams.forEach((key, values) -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("equalTo", values.get(0));
                qp.put(key, m);
            });
            matcher.put("queryParameters", qp);
        }

        Map<String, String> cleanHeaders = filterHeaders(call.requestHeaders(), STRIP_REQUEST_HEADERS);
        Map<String, Object> importantHeaders = new LinkedHashMap<>();
        cleanHeaders.forEach((k, v) -> {
            if (IMPORTANT_REQUEST_HEADERS.contains(k.toLowerCase())) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("equalTo", v);
                importantHeaders.put(k, m);
            }
        });
        if (!importantHeaders.isEmpty()) {
            matcher.put("headers", importantHeaders);
        }

        String method = call.method().toUpperCase();
        if (call.requestBody() != null && (method.equals("POST") || method.equals("PUT") || method.equals("PATCH"))) {
            List<Map<String, Object>> bodyPatterns = new ArrayList<>();
            Map<String, Object> pattern = new LinkedHashMap<>();
            try {
                Object bodyJson = mapper.readValue(call.requestBody(), Object.class);
                pattern.put("equalToJson", mapper.writeValueAsString(bodyJson));
            } catch (Exception e) {
                pattern.put("equalTo", call.requestBody());
            }
            bodyPatterns.add(pattern);
            matcher.put("bodyPatterns", bodyPatterns);
        }

        return matcher;
    }

    private Map<String, Object> buildResponse(CapturedCall call) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", call.responseStatus());

        Map<String, String> cleanHeaders = filterHeaders(call.responseHeaders(), STRIP_RESPONSE_HEADERS);
        if (!cleanHeaders.isEmpty()) {
            response.put("headers", cleanHeaders);
        }

        if (call.responseBody() != null && !call.responseBody().isEmpty()) {
            try {
                Object bodyJson = mapper.readValue(call.responseBody(), Object.class);
                response.put("jsonBody", bodyJson);
            } catch (Exception e) {
                response.put("body", call.responseBody());
            }
        }

        return response;
    }

    public WireMockStub generateStub(CapturedCall call) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source", "chase-service-recorder");
        metadata.put("captured_at", call.timestamp().toString());
        metadata.put("call_type", call.callType().getValue());
        metadata.put("original_url", call.url());
        metadata.put("lob", lob);
        metadata.put("requester", requester);
        metadata.put("duration_ms", call.durationMs());

        Map<String, Object> mapping = new LinkedHashMap<>();
        mapping.put("priority", props.getWiremockPriority());
        mapping.put("request", buildRequestMatcher(call));
        mapping.put("response", buildResponse(call));
        mapping.put("metadata", metadata);

        return new WireMockStub(makeFilename(call), mapping);
    }

    public List<WireMockStub> generateAll(List<CapturedCall> calls) {
        List<WireMockStub> stubs = new ArrayList<>(calls.size());
        for (CapturedCall call : calls) {
            try {
                stubs.add(generateStub(call));
            } catch (Exception e) {
                // One malformed call must not lose the rest of the recording — skip and warn.
                log.warn("Skipping stub for {} {} — generation failed: {}",
                        call.method(), call.url(), e.toString());
            }
        }
        return stubs;
    }

}
