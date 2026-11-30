package io.github.kook1023.lumen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.kook1023.lumen.config.gui.ConfigScreens;
import io.github.kook1023.lumen.iris.BeatClock;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * The mod's keys, all unbound until you pick one (Options > Controls > Key Binds > Heady's Lumen):
 * "Restart beat" and one key per config tab.
 */
public final class LumenKeys {
    private static final String CATEGORY = "key.categories.headys_lumen";
    /** Same order as the tabs (and /lumen config 1-5). */
    private static final String[] TABS = {"general", "items", "animations", "handheld", "placed"};
    private static final KeyMapping[] TAB_KEYS = new KeyMapping[TABS.length];

    private LumenKeys() {
    }

    public static void register() {
        BeatClock.restartKey = unbound("key.headys_lumen.restart_beat");
        for (int i = 0; i < TABS.length; i++) {
            TAB_KEYS[i] = unbound("key.headys_lumen.open_" + TABS[i]);
        }
    }

    private static KeyMapping unbound(String name) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyMapping(name, InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY));
    }

    /** Every client tick: a pressed tab key opens the config screen on that tab. */
    public static void tick(Minecraft mc) {
        for (int i = 0; i < TAB_KEYS.length; i++) {
            KeyMapping key = TAB_KEYS[i];
            boolean pressed = false;
            while (key != null && key.consumeClick()) {
                pressed = true;
            }
            if (pressed && mc.screen == null) {
                mc.setScreen(ConfigScreens.create(null, i + 1));
            }
        }
    }
}
