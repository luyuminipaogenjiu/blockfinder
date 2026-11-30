package com.blockfinder.client.gui;

import net.minecraft.client.gui.GuiGraphics;

/**
 * Shared visual language for every Block Finder screen: near-black background, a slim top bar,
 * a green accent edge and a bottom footer strip. Layouts migrate to the rail/card style gradually.
 */
public final class UiTheme {

    public static final int BG = 0xF00B0D12;
    public static final int BAR = 0xFF10141B;
    public static final int BAR_LINE = 0xFF1E2A36;
    public static final int ACCENT = 0xFF33FF99;
    public static final int TEXT = 0xFFFFFFFF;
    public static final int TEXT_DIM = 0xFF8FA0A8;
    public static final int TEXT_MUTED = 0xFF666666;
    public static final int CARD = 0xFF141A24;
    public static final int CARD_HOVER = 0xFF1B2230;

    private UiTheme() {
    }

    public static void background(GuiGraphics graphics, int width, int height) {
        graphics.fill(0, 0, width, height, BG);
        graphics.fill(0, 0, width, 26, BAR);
        graphics.fill(0, 26, width, 27, BAR_LINE);
        graphics.fill(0, 0, 2, height, ACCENT);
        graphics.fill(0, height - 26, width, height, BAR);
        graphics.fill(0, height - 27, width, height - 26, BAR_LINE);
    }

    public static void panel(GuiGraphics graphics, int left, int top, int right, int bottom) {
        graphics.fill(left, top, right, bottom, CARD);
        graphics.fill(left, top, right, top + 1, BAR_LINE);
        graphics.fill(left, bottom - 1, right, bottom, BAR_LINE);
        graphics.fill(left, top, left + 1, bottom, BAR_LINE);
        graphics.fill(right - 1, top, right, bottom, BAR_LINE);
    }

    public static void row(GuiGraphics graphics, int left, int right, int y, int height, boolean hovered,
                           boolean selected) {
        if (selected) {
            graphics.fill(left, y, right, y + height, 0x5533FF99);
            graphics.fill(left, y, left + 3, y + height, ACCENT);
        } else if (hovered) {
            graphics.fill(left, y, right, y + height, 0x22FFFFFF);
        }
    }
}
