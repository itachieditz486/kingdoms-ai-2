package tests;

import static tests.T.*;

import dev.kingdomsai.bridge.config.BridgeConfig;
import dev.kingdomsai.bridge.config.ConfigEditor;
import dev.kingdomsai.bridge.config.ConfigHolder;
import java.nio.file.*;
import org.slf4j.LoggerFactory;

/** Run by run.sh in a second JVM with OPENROUTER_API_KEY=env-key-xyz to prove the environment variable's precedence. */
public final class EnvTests {
    public static void main(String[] a) throws Exception {
        group("OPENROUTER_API_KEY environment variable: precedence over config/kingdoms_ai_bridge.json");
        check("environment variable is present in this JVM", "env-key-xyz".equals(System.getenv("OPENROUTER_API_KEY")));
        Path file = UnitTests.tmp().resolve("kingdoms_ai_bridge.json");
        Files.writeString(file, "{\"schema\":1,\"apiKey\":\"file-key-abc\",\"wanderRadius\":18.0}");
        BridgeConfig c = ConfigHolder.init(file);
        eq("the environment key wins over the file key", "env-key-xyz", c.effectiveKey());
        check("the file key is still what the config holds and shows", c.apiKey.equals("file-key-abc"));
        BridgeConfig empty = new BridgeConfig(); empty.apiKey = "";
        eq("with an empty file key the environment key is used", "env-key-xyz", empty.effectiveKey());
        check("AI counts as configured from the environment alone", empty.aiConfigured());
        check("the screen is told about the override", ConfigEditor.envOverride());
        ConfigEditor ed = new ConfigEditor(c); ed.model = "vendor/m";
        check("saving works", ed.save().startsWith("Saved."));
        String saved = Files.readString(file);
        check("the file keeps ITS key; the environment key is never written to disk", saved.contains("file-key-abc") && !saved.contains("env-key-xyz"));
        check("other settings preserved", saved.contains("wanderRadius"));
        check("toString shows neither key", !c.toString().contains("env-key-xyz") && !c.toString().contains("file-key-abc"));
        synchronized (LoggerFactory.CAPTURED) { check("neither key is in any log line", LoggerFactory.CAPTURED.stream().noneMatch(s -> s.contains("env-key-xyz") || s.contains("file-key-abc"))); }
        System.out.println("\n==== env tests: " + T.pass + " passed, " + T.fail + " failed ====");
        System.exit(T.fail == 0 ? 0 : 1);
    }
}
