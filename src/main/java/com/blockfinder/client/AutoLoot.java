package com.blockfinder.client;

import com.blockfinder.BlockFinder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;

/**
 * Shift-clicks every container slot into the inventory. Runs a few slots per tick so the server
 * is not flooded with click packets, and stops on its own when the container is empty.
 */
public final class AutoLoot {

    private static boolean active;
    private static long deadline;
    private static AbstractContainerScreen<?> lastScreen;

    private AutoLoot() {
    }

    /** Called by the key bind, or automatically when a container is opened (config). */
    public static void trigger() {
        active = true;
        deadline = System.currentTimeMillis() + 5000L;
    }

    public static void tick(Minecraft minecraft) {
        if (!(minecraft.screen instanceof AbstractContainerScreen<?> screen)) {
            lastScreen = null;
            active = false;
            return;
        }
        if (screen != lastScreen) {
            lastScreen = screen;
            active = false;
            if (BlockFinder.CONFIG.autoLootOnOpen) {
                trigger();
            }
        }
        if (!active) {
            return;
        }
        if (System.currentTimeMillis() > deadline || minecraft.player == null || minecraft.gameMode == null) {
            active = false;
            return;
        }
        int containerSlots = screen.getMenu().slots.size() - 36;
        int taken = 0;
        for (int i = 0; i < containerSlots && taken < 4; i++) {
            Slot slot = screen.getMenu().slots.get(i);
            if (slot.getItem().isEmpty() || !slot.allowModification(minecraft.player)) {
                continue;
            }
            minecraft.gameMode.handleInventoryMouseClick(screen.getMenu().containerId, i, 0,
                    ClickType.QUICK_MOVE, minecraft.player);
            taken++;
        }
        if (taken == 0) {
            active = false;
        }
    }
}
