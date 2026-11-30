package com.blockfinder.client.gui;

import com.blockfinder.util.Tr;

import com.blockfinder.client.BiomeNames;
import com.blockfinder.client.BiomeTracker;
import com.blockfinder.search.Pinyin;
import com.blockfinder.util.TextMatch;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** All biomes, visited marks, and a per-biome detail view. */
public class BiomeScreen extends Screen {

    private static final int ROW = 16;

    private final Screen parent;
    private final List<ResourceKey<Biome>> biomes = new ArrayList<>();
    private String query = "";
    private int scroll;
    private boolean draggingScrollbar;

    @Nullable
    private EditBox searchField;

    public BiomeScreen(Screen parent) {
        super(Component.literal(Tr.get("生物群系")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.biomes.clear();
        if (this.minecraft != null && this.minecraft.level != null) {
            this.biomes.addAll(BiomeTracker.allBiomes(this.minecraft.level));
        }
        this.biomes.sort(Comparator.comparing(key -> key.location().toString()));

        int width = Math.min(420, this.width - 24);
        int left = (this.width - width) / 2;
        this.searchField = new EditBox(this.font, left, 26, width, 18, Component.literal(Tr.get("搜索群系")));
        this.searchField.setMaxLength(64);
        this.searchField.setValue(this.query);
        this.searchField.setHint(Component.literal(Tr.get("搜索群系名称 / ID")));
        this.searchField.setResponder(text -> {
            this.query = text;
            this.scroll = 0;
        });
        this.addRenderableWidget(this.searchField);
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
    }

    private List<ResourceKey<Biome>> filtered() {
        if (this.query.isBlank()) {
            return this.biomes;
        }
        String needle = this.query.trim().toLowerCase(Locale.ROOT);
        List<ResourceKey<Biome>> out = new ArrayList<>();
        for (ResourceKey<Biome> key : this.biomes) {
            String id = key.location().toString();
            String name = BiomeNames.name(id);
            boolean match = id.contains(needle) || name.toLowerCase(Locale.ROOT).contains(needle);
            if (!match && TextMatch.isAsciiLetters(needle)) {
                match = TextMatch.partialPinyin(Pinyin.syllables(name), needle);
            }
            if (match) {
                out.add(key);
            }
        }
        return out;
    }

    private int listLeft() {
        return (this.width - Math.min(420, this.width - 24)) / 2;
    }

    private int listWidth() {
        return Math.min(420, this.width - 24);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        int left = this.listLeft();
        int width = this.listWidth();
        int top = 50;
        int bottom = this.height - 36;
        List<ResourceKey<Biome>> list = filtered();

        graphics.drawCenteredString(this.font, Tr.get("生物群系  已到过 ") + BiomeTracker.visitedCount()
                + " / " + this.biomes.size(), this.width / 2, 10, 0xFFFFFFFF);
        graphics.fill(left - 2, top - 2, left + width + 2, bottom, 0x66000000);

        int visible = Math.max(1, (bottom - top) / ROW);
        int maxScroll = Math.max(0, list.size() - visible);
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll);
        graphics.enableScissor(left, top, left + width, bottom);
        for (int i = 0; i < visible; i++) {
            int index = this.scroll + i;
            if (index >= list.size()) {
                break;
            }
            ResourceLocation id = list.get(index).location();
            String key = id.toString();
            boolean visited = BiomeTracker.isVisited(key);
            int y = top + i * ROW;
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            if (hovered) {
                graphics.fill(left, y, left + width, y + ROW - 1, 0x33FFFFFF);
            }
            graphics.drawString(this.font, visited ? "✔" : "·", left + 4, y + 4,
                    visited ? 0xFF8FE3B0 : 0xFF666666, false);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(BiomeNames.name(key), width - 140),
                    left + 18, y + 4, visited ? 0xFFFFFFFF : 0xFFBBBBBB, false);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(key, width - 60),
                    left + width - 120, y + 4, 0xFF777777, false);

            int buttonX = left + width - 46;
            graphics.fill(buttonX, y + 2, buttonX + 42, y + 14, 0xFF2F4A6B);
            graphics.drawCenteredString(this.font, Tr.get("查看"), buttonX + 21, y + 4, 0xFFE6F0FF);
        }
        graphics.disableScissor();

        // Scrollbar
        if (maxScroll > 0) {
            int x = left + width - 3;
            graphics.fill(x, top, x + 3, bottom, 0xFF242424);
            int thumbHeight = Math.max(14, (int) ((bottom - top) * (double) visible / list.size()));
            int thumbY = top + (int) ((bottom - top - thumbHeight) * (double) this.scroll / maxScroll);
            graphics.fill(x, thumbY, x + 3, thumbY + thumbHeight, 0xFF6FA88C);
        }

        graphics.drawString(this.font, Tr.get("点「查看」看可生成生物与到过坐标；点行切换到过标记"),
                left, this.height - 24, 0xFF777777, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int left = this.listLeft();
            int width = this.listWidth();
            int top = 50;
            int bottom = this.height - 36;
            List<ResourceKey<Biome>> list = filtered();
            int visible = Math.max(1, (bottom - top) / ROW);
            if (mouseX >= left + width - 5 && mouseX <= left + width && mouseY >= top && mouseY <= bottom) {
                this.draggingScrollbar = true;
                this.scroll = scrollFor(mouseY, top, bottom, Math.max(0, list.size() - visible));
                return true;
            }
            if (mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + visible * ROW) {
                int index = this.scroll + (int) ((mouseY - top) / ROW);
                if (index >= 0 && index < list.size()) {
                    ResourceKey<Biome> key = list.get(index);
                    String id = key.location().toString();
                    if (mouseX >= left + width - 50) {
                        if (this.minecraft != null && this.minecraft.level != null) {
                            Biome biome = this.minecraft.level.registryAccess()
                                    .registryOrThrow(net.minecraft.core.registries.Registries.BIOME)
                                    .get(key);
                            if (biome != null) {
                                this.minecraft.setScreen(new BiomeDetailScreen(this, id, biome));
                                return true;
                            }
                        }
                        return true;
                    }
                    BiomeTracker.setVisited(id, !BiomeTracker.isVisited(id));
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingScrollbar) {
            int top = 50;
            int bottom = this.height - 36;
            this.scroll = scrollFor(mouseY, top, bottom,
                    Math.max(0, filtered().size() - Math.max(1, (bottom - top) / ROW)));
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        this.draggingScrollbar = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private static int scrollFor(double mouseY, int top, int bottom, int maxScroll) {
        double ratio = (mouseY - top) / (double) Math.max(1, bottom - top);
        return Mth.clamp((int) Math.round(ratio * maxScroll), 0, maxScroll);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int visible = Math.max(1, (this.height - 36 - 50) / ROW);
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0,
                Math.max(0, filtered().size() - visible));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.searchField != null && this.searchField.isFocused()) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN) {
            this.scroll++;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP) {
            this.scroll = Math.max(0, this.scroll - 1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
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
