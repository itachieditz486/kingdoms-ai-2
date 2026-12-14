package dev.kingdomsai.bridge.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Mod Menu entrypoint: Mods > Kingdoms AI Bridge > Config. Loaded only when Mod Menu is installed. */
public final class KaiModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> new KaiConfigScreen(parent);
    }
}
