package dev.kingdomsai.bridge.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kingdomsai.bridge.Log;
import dev.kingdomsai.bridge.config.BridgeConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Async OpenRouter chat-completions client (OpenAI-compatible endpoint).
 * Never blocks the server thread, bounds concurrency, enforces a minimum interval,
 * and never logs the API key or request bodies.
 */
public final class OpenRouterClient {
    private final BridgeConfig cfg;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Semaphore slots;
    private final AtomicLong lastSentMs = new AtomicLong();

    public OpenRouterClient(BridgeConfig cfg) {
        this.cfg = cfg;
        this.slots = new Semaphore(cfg.maxConcurrentRequests);
    }

    public boolean ready() { return cfg.aiConfigured(); }

    /** Completes exceptionally (never blocks) when unconfigured, rate-limited, busy, offline, or malformed. */
    public CompletableFuture<String> complete(String system, String user) {
        if (!cfg.aiConfigured()) return CompletableFuture.failedFuture(new IllegalStateException("AI not configured"));
        long now = System.currentTimeMillis();
        long prev = lastSentMs.get();
        if (now - prev < cfg.minSecondsBetweenRequests * 1000L || !lastSentMs.compareAndSet(prev, now))
            return CompletableFuture.failedFuture(new IllegalStateException("rate limited"));
        if (!slots.tryAcquire()) return CompletableFuture.failedFuture(new IllegalStateException("too many requests in flight"));

        try {
            JsonObject body = new JsonObject();
            body.addProperty("model", cfg.model);
            body.addProperty("max_tokens", 400);
            JsonArray msgs = new JsonArray();
            msgs.add(msg("system", system));
            msgs.add(msg("user", user));
            body.add("messages", msgs);

            HttpRequest req = HttpRequest.newBuilder(URI.create(cfg.endpoint))
                    .timeout(Duration.ofSeconds(cfg.requestTimeoutSeconds))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + cfg.effectiveKey())
                    .header("X-Title", "Kingdoms AI Bridge")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();

            long started = System.currentTimeMillis();
            return http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .thenApply(this::parse)
                    .whenComplete((r, t) -> {
                        slots.release();
                        if (t != null) Log.warn("[ai] request to {} failed after {} ms: {}", host(), System.currentTimeMillis() - started, AiErrors.describe(t, cfg).log());
                        else Log.dbg("[ai] response ok in {} ms ({} chars)", System.currentTimeMillis() - started, r.length());
                    });
        } catch (Throwable t) {
            slots.release();
            return CompletableFuture.failedFuture(new IllegalStateException("request build failed: " + t.getClass().getSimpleName()));
        }
    }

    private static JsonObject msg(String role, String content) {
        JsonObject o = new JsonObject();
        o.addProperty("role", role);
        o.addProperty("content", content);
        return o;
    }

    private String host() { try { return URI.create(cfg.endpoint).getHost(); } catch (Exception e) { return "?"; } }

    private static Throwable rootCause(Throwable t) { while (t.getCause() != null && t.getCause() != t) t = t.getCause(); return t; }

    /** Never let the key reach a log or a chat line, even if a provider echoes it back. */
    private String redact(String s) { String k = cfg.effectiveKey(); return k.isEmpty() ? s : s.replace(k, "***"); }

    /** Short, redacted provider error text from {"error":{"message":...}} or the raw body. */
    private String errorDetail(String body) {
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            var e = o.get("error");
            if (e != null && e.isJsonObject() && e.getAsJsonObject().get("message") != null) body = e.getAsJsonObject().get("message").getAsString();
        } catch (Exception ignored) { }
        body = body == null ? "" : body.replaceAll("\\s+", " ").trim();
        return redact(body.length() > 200 ? body.substring(0, 200) : body);
    }

    private String parse(HttpResponse<String> r) {
        if (r.statusCode() / 100 != 2) {
            String d = errorDetail(r.body());
            throw new IllegalStateException("HTTP " + r.statusCode() + (d.isEmpty() ? "" : ": " + d));
        }
        try {
            JsonObject root = JsonParser.parseString(r.body()).getAsJsonObject();
            return root.getAsJsonArray("choices").get(0).getAsJsonObject()
                    .getAsJsonObject("message").get("content").getAsString();
        } catch (Exception e) {
            Log.dbg("malformed AI response: {}", e.getClass().getSimpleName());
            throw new IllegalStateException("malformed response");
        }
    }
}
