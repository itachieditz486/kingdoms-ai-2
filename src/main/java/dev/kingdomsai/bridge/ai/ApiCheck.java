package dev.kingdomsai.bridge.ai;

import dev.kingdomsai.bridge.config.BridgeConfig;
import java.util.concurrent.CompletableFuture;

/** The "Test API connection" action: one tiny real request with the settings as typed (saved or not). */
public final class ApiCheck {
    private ApiCheck() {}

    public static CompletableFuture<String> run(BridgeConfig settings) {
        if (settings.effectiveKey().isEmpty()) return CompletableFuture.completedFuture("FAILED: no API key entered.");
        if (!settings.aiEndpointSafe()) return CompletableFuture.completedFuture("FAILED: the endpoint must start with https://");
        if (settings.model == null || settings.model.isBlank()) return CompletableFuture.completedFuture("FAILED: no model name entered.");
        long t0 = System.currentTimeMillis();
        return new OpenRouterClient(settings).complete("You are a connectivity test. Answer with one word.", "Reply with the single word OK.")
                .handle((reply, err) -> {
                    if (err != null) return "FAILED: " + AiErrors.describe(err, settings).chat();
                    return "OK: connected to " + settings.model + " in " + (System.currentTimeMillis() - t0) + " ms.";
                });
    }
}
