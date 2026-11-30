package com.blockfinder.client.gui;

import com.blockfinder.util.Tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.function.IntConsumer;

/** Small grid of common highlight colours; "自动" resets to the palette colour. */
public class ColorPickerScreen extends Screen {

    /** Common highlight colours: vivid enough to read against terrain. */
    public static final int[] PRESETS = {
            0x33FF99, 0x4DA6FF, 0xFFD84D, 0xFF6B6B, 0xB86BFF, 0x4DFFFF,
            0xFF9D4D, 0x9DFF4D, 0xFF7AD9, 0x40E0D0, 0xFFD700, 0x7FFF00,
            0x00BFFF, 0xDC143C, 0x4169E1, 0x2E8B57, 0x8B4513, 0xFFA07A,
            0xFFFFFF, 0xC0C0C0, 0x808080, 0x4B0082, 0x00CED1, 0xFF4500
    };

    private static final int COLUMNS = 6;
    private static final int SWATCH_W = 34;
    private static final int SWATCH_H = 22;
    private static final int GAP = 6;

    private final Screen parent;
    private final int current;
    private final IntConsumer onPick;

    public ColorPickerScreen(Screen parent, int current, IntConsumer onPick) {
        super(Component.literal(Tr.get("选择颜色")));
        this.parent = parent;
        this.current = current;
        this.onPick = onPick;
    }

    @Override
    protected void init() {
        int rows = (PRESETS.length + COLUMNS - 1) / COLUMNS;
        int gridW = COLUMNS * SWATCH_W + (COLUMNS - 1) * GAP;
        int gridH = rows * SWATCH_H + (rows - 1) * GAP;
        int left = (this.width - gridW) / 2;
        int top = (this.height - gridH) / 2 - 10;

        for (int i = 0; i < PRESETS.length; i++) {
            int color = PRESETS[i];
            int x = left + (i % COLUMNS) * (SWATCH_W + GAP);
            int y = top + (i / COLUMNS) * (SWATCH_H + GAP);
            Button button = Button.builder(Component.empty(), b -> this.pick(color))
                    .bounds(x, y, SWATCH_W, SWATCH_H).build();
            this.addRenderableWidget(button);
        }

        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("自动")), b -> this.pick(0))
                .bounds(this.width / 2 - 100, top + gridH + 12, 90, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), b -> this.onClose())
                .bounds(this.width / 2 + 10, top + gridH + 12, 90, 20).build());
    }

    private void pick(int color) {
        this.onPick.accept(color);
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        // Paint the swatches on top of the empty buttons.
        int rows = (PRESETS.length + COLUMNS - 1) / COLUMNS;
        int gridW = COLUMNS * SWATCH_W + (COLUMNS - 1) * GAP;
        int gridH = rows * SWATCH_H + (rows - 1) * GAP;
        int left = (this.width - gridW) / 2;
        int top = (this.height - gridH) / 2 - 10;
        for (int i = 0; i < PRESETS.length; i++) {
            int x = left + (i % COLUMNS) * (SWATCH_W + GAP);
            int y = top + (i / COLUMNS) * (SWATCH_H + GAP);
            int color = PRESETS[i];
            graphics.fill(x, y, x + SWATCH_W, y + SWATCH_H, 0xFF000000 | color);
            boolean hovered = mouseX >= x && mouseX < x + SWATCH_W && mouseY >= y && mouseY < y + SWATCH_H;
            if (hovered || (this.current & 0xFFFFFF) == color && color != 0) {
                graphics.fill(x, y, x + SWATCH_W, y + 2, hovered ? 0xFFFFFFFF : 0xFFFFE08A);
            }
        }

        graphics.drawCenteredString(this.font, Tr.get("选择颜色"), this.width / 2, top - 22, 0xFFFFFFFF);
        graphics.drawString(this.font, Tr.get("点色块选中；「自动」跟随目标顺序分配"),
                left, top + gridH + 40, 0xFF777777, false);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
        UiTheme.background(graphics, this.width, this.height);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
