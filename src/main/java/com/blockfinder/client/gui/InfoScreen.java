package com.blockfinder.client.gui;

import com.blockfinder.util.Tr;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * A dedicated data sheet for one block or entity, opened from the search list.
 *
 * <p>Two columns: label and value, with section headers; scrolls with the wheel or arrow keys.</p>
 */
public class InfoScreen extends Screen {

    private static final int ROW_HEIGHT = 11;
    private static final int LABEL_WIDTH = 104;

    private final Screen parent;
    private final List<InfoProvider.Row> rows;
    @javax.annotation.Nullable
    private final String explicitId;
    private int scroll;
    private int tableX;
    private int tableWidth;
    private int top;
    private int bottom;

    public InfoScreen(Screen parent, String heading, List<InfoProvider.Row> rows) {
        this(parent, heading, rows, null);
    }

    public InfoScreen(Screen parent, String heading, List<InfoProvider.Row> rows,
                      @javax.annotation.Nullable String explicitId) {
        super(Component.literal(heading));
        this.parent = parent;
        this.rows = rows;
        this.explicitId = explicitId;
    }

    @Override
    protected void init() {
        this.tableWidth = Math.min(this.width - 24, 440);
        this.tableX = (this.width - this.tableWidth) / 2;
        this.top = 32;
        this.bottom = this.height - 36;
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width / 2 - 74, this.height - 30, 70, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("复制")), button -> this.copyToClipboard())
                .bounds(this.width / 2 + 4, this.height - 30, 70, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("复制 ID")), button -> this.copyId())
                .bounds(this.width / 2 + 82, this.height - 30, 70, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 14, 0xFFFFFFFF);

        int visible = Math.max(1, (this.bottom - this.top) / ROW_HEIGHT);
        int maxScroll = Math.max(0, this.rows.size() - visible);
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll);

        graphics.fill(this.tableX - 2, this.top - 2, this.tableX + this.tableWidth + 2, this.bottom + 2, 0x66000000);
        graphics.enableScissor(this.tableX, this.top, this.tableX + this.tableWidth, this.bottom);

        int y = this.top;
        for (int i = 0; i < visible; i++) {
            int index = this.scroll + i;
            if (index >= this.rows.size()) {
                break;
            }
            InfoProvider.Row row = this.rows.get(index);
            if (row.header()) {
                graphics.fill(this.tableX, y - 1, this.tableX + this.tableWidth, y + ROW_HEIGHT - 2, 0xFF24352C);
                graphics.drawString(this.font, row.label(), this.tableX + 4, y + 1, 0xFF9FE3B8, false);
            } else {
                if (!row.label().isEmpty()) {
                    graphics.drawString(this.font, this.font.plainSubstrByWidth(row.label(), LABEL_WIDTH - 6),
                            this.tableX + 8, y + 1, 0xFF9E9E9E, false);
                }
                graphics.drawString(this.font,
                        this.font.plainSubstrByWidth(row.value(), this.tableWidth - LABEL_WIDTH - 8),
                        this.tableX + LABEL_WIDTH, y + 1, 0xFFEDEDED, false);
            }
            y += ROW_HEIGHT;
        }
        graphics.disableScissor();

        String counter = maxScroll > 0
                ? (this.scroll + 1) + "-" + Math.min(this.rows.size(), this.scroll + visible) + "/" + this.rows.size()
                : this.rows.size() + Tr.get(" 行");
        graphics.drawString(this.font, counter, this.tableX + this.tableWidth - this.font.width(counter),
                this.height - 26, 0xFF777777, false);
        graphics.drawString(this.font, Tr.get("滚轮 / ↑↓ 翻页，Esc 关闭"), this.tableX, this.height - 26, 0xFF777777, false);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int visible = Math.max(1, (this.bottom - this.top) / ROW_HEIGHT);
        int maxScroll = Math.max(0, this.rows.size() - visible);
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0, maxScroll);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        int visible = Math.max(1, (this.bottom - this.top) / ROW_HEIGHT);
        int maxScroll = Math.max(0, this.rows.size() - visible);
        int step = 0;
        if (keyCode == GLFW.GLFW_KEY_DOWN) {
            step = 1;
        } else if (keyCode == GLFW.GLFW_KEY_UP) {
            step = -1;
        } else if (keyCode == GLFW.GLFW_KEY_PAGE_DOWN) {
            step = visible;
        } else if (keyCode == GLFW.GLFW_KEY_PAGE_UP) {
            step = -visible;
        } else if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.onClose();
            return true;
        }
        if (step != 0) {
            this.scroll = Mth.clamp(this.scroll + step, 0, maxScroll);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** The raw registry id shown in the sheet (e.g. minecraft:zombie). */
    private String targetId() {
        if (this.explicitId != null && !this.explicitId.isBlank()) {
            return this.explicitId;
        }
        // Sheets label the raw id either "ID" (blocks) or "类型" (live entities).
        for (InfoProvider.Row row : this.rows) {
            if (!row.header() && ("ID".equals(row.label()) || Tr.get("类型").equals(row.label()))) {
                return row.value();
            }
        }
        return this.title == null ? "" : this.title.getString();
    }

    /** Copies just the registry id, for commands or configs. */
    private void copyId() {
        if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(this.targetId());
        }
    }

    /** Copies the whole sheet as plain text, handy for sharing or scripting. */
    private void copyToClipboard() {
        StringBuilder builder = new StringBuilder(this.title.getString());
        builder.append('\n');
        for (InfoProvider.Row row : this.rows) {
            if (row.header()) {
                builder.append('\n').append('[').append(row.label()).append(']').append('\n');
            } else {
                builder.append(row.label()).append(": ").append(row.value()).append('\n');
            }
        }
        if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(builder.toString());
        }
    }
    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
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
