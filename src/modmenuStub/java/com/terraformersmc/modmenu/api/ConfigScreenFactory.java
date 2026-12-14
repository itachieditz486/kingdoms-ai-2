package com.terraformersmc.modmenu.api;

import net.minecraft.client.gui.screen.Screen;

/**
 * COMPILE-TIME ONLY stand-in for Mod Menu's public API (same package, name and signature). It is used only when CI could not
 * resolve the real Mod Menu artifact, and it is EXCLUDED from the mod JAR (see build.gradle), so at runtime the real Mod Menu
 * classes are used. Written by hand from the documented API; contains no Mod Menu code.
 */
@FunctionalInterface
public interface ConfigScreenFactory<S extends Screen> {
    S create(Screen parent);
}
