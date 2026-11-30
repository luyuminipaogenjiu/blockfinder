package com.blockfinder.client;

import com.blockfinder.BlockFinder;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

/** Key bindings. The default is H and it shows up under Options -> Controls -> Key Binds. */
public final class KeyBinds {

    public static final String CATEGORY = "key.categories." + BlockFinder.MODID;

    public static final KeyMapping OPEN_SCREEN = new KeyMapping(
            "key." + BlockFinder.MODID + ".open",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_H,
            CATEGORY);

    public static final KeyMapping TOGGLE_HIGHLIGHTS = new KeyMapping(
            "key." + BlockFinder.MODID + ".toggle",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_J,
            CATEGORY);

    public static final KeyMapping QUICK_ADD = new KeyMapping(
            "key." + BlockFinder.MODID + ".quickAdd",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K,
            CATEGORY);

    public static final KeyMapping LOOK_AT_TRACKED = new KeyMapping(
            "key." + BlockFinder.MODID + ".lookAtTracked",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_O,
            CATEGORY);

    public static final KeyMapping AUTO_LOOT = new KeyMapping(
            "key." + BlockFinder.MODID + ".autoLoot",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_L,
            CATEGORY);

    public static final KeyMapping REFRESH_RENDER = new KeyMapping(
            "key." + BlockFinder.MODID + ".refreshRender",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F9,
            CATEGORY);

    public static final KeyMapping STOP_TRACK = new KeyMapping(
            "key." + BlockFinder.MODID + ".stopTrack",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_P,
            CATEGORY);

    public static final KeyMapping TOGGLE_TRACK_MODE = new KeyMapping(
            "key." + BlockFinder.MODID + ".toggleTrackMode",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_Y,
            CATEGORY);

    public static final KeyMapping OPEN_ACCESSORY = new KeyMapping(
            "key." + BlockFinder.MODID + ".openAccessory",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_U,
            CATEGORY);

    public static final KeyMapping CAPTURE_STORAGE = new KeyMapping(
            "key." + BlockFinder.MODID + ".captureStorage",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G,
            CATEGORY);

    public static final KeyMapping OPEN_STAR_MAP = new KeyMapping(
            "key." + BlockFinder.MODID + ".openStarMap",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_N,
            CATEGORY);

    private KeyBinds() {
    }
}
