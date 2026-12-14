package dev.kingdomsai.bridge.ai;

import dev.kingdomsai.bridge.config.BridgeConfig;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/** Turns any AI failure into (a) a short human sentence for chat and (b) the real, redacted error for the log. */
public final class AiErrors {
    public record Info(String chat, String log) {}
    public static final String WHERE = "Check it in Mods > Kingdoms AI Bridge > Config.";

    private AiErrors() {}

    public static Info describe(Throwable t, BridgeConfig cfg) {
        Throwable root = t;
        while ((root instanceof CompletionException || root instanceof ExecutionException) && root.getCause() != null) root = root.getCause();
        Throwable deepest = root; while (deepest.getCause() != null && deepest.getCause() != deepest) deepest = deepest.getCause();
        String msg = String.valueOf(root.getMessage());
        String log = redact(root + (deepest != root ? " (caused by " + deepest + ")" : ""), cfg);
        String chat;
        if (msg.startsWith("AI not configured")) chat = "the AI isn't configured yet. " + WHERE;
        else if (msg.contains("rate limited")) chat = "give me a moment, I'm limiting how often I call the AI.";
        else if (msg.contains("in flight")) chat = "I'm still thinking about your last message.";
        else if (msg.startsWith("HTTP 401") || msg.startsWith("HTTP 403")) chat = "the AI provider rejected the API key (" + code(msg) + "). " + WHERE;
        else if (msg.startsWith("HTTP 402")) chat = "the AI account has no credit left (HTTP 402).";
        else if (msg.startsWith("HTTP 404")) chat = "the AI endpoint or model wasn't found (HTTP 404). " + WHERE;
        else if (msg.startsWith("HTTP 429")) chat = "the AI provider is rate limiting requests (HTTP 429). Try again shortly.";
        else if (msg.startsWith("HTTP 5")) chat = "the AI provider had a server error (" + code(msg) + "). Try again shortly.";
        else if (msg.startsWith("HTTP")) chat = "the AI request was refused (" + code(msg) + ").";
        else if (msg.contains("malformed")) chat = "the AI answered in a format I couldn't read.";
        else if (deepest instanceof HttpTimeoutException || root instanceof HttpTimeoutException) chat = "the AI took too long to answer (timeout " + cfg.requestTimeoutSeconds + " s).";
        else if (deepest instanceof UnknownHostException) chat = "I can't find the AI server (unknown host). Check the endpoint. " + WHERE;
        else if (deepest instanceof ConnectException || root instanceof java.io.IOException || deepest instanceof java.io.IOException) chat = "I can't reach the AI server (network error: " + root.getClass().getSimpleName() + ").";
        else chat = "the AI request failed (" + root.getClass().getSimpleName() + ").";
        return new Info(chat, log);
    }

    private static String code(String msg) { int c = msg.indexOf(':'); return c > 0 ? msg.substring(0, c) : msg; }

    public static String redact(String s, BridgeConfig cfg) { String k = cfg.effectiveKey(); return k.isEmpty() ? s : s.replace(k, "***"); }
}
