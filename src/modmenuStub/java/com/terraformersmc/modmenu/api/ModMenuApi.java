package com.terraformersmc.modmenu.api;

/** COMPILE-TIME ONLY stand-in for Mod Menu's entrypoint interface; excluded from the mod JAR. See ConfigScreenFactory. */
public interface ModMenuApi {
    default ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> null;
    }
}
