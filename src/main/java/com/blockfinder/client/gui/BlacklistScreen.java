package com.blockfinder.client.gui;

import com.blockfinder.BlockFinder;
import com.blockfinder.BlockFinderConfig;
import com.blockfinder.client.ClientEvents;
import com.blockfinder.search.Pinyin;
import com.blockfinder.util.TextMatch;
import com.blockfinder.util.Tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Blocks in this list are skipped by the scanner, including whole chunk sections that only contain
 * blacklisted blocks, which is what makes a large blacklist actually speed scanning up.
 */
public class BlacklistScreen extends Screen {

    private static final int ROW = 18;

    private final Screen parent;
    private int scroll;
    private String status = "";
    private String query = "";
    private EditBox searchField;

    private java.util.List<String> visibleList() {
        String q = this.query.trim();
        if (q.isEmpty()) {
            return BlockFinder.CONFIG.blacklist;
        }
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String id : BlockFinder.CONFIG.blacklist) {
            if (id.toLowerCase().contains(q.toLowerCase()) || com.blockfinder.util.TextMatch.matchesName(this.nameOf(id), q)) {
                out.add(id);
            }
        }
        return out;
    }
    private long statusUntil;
    private final Set<String> selected = new HashSet<>();

    public BlacklistScreen(Screen parent) {
        super(Component.literal(Tr.get("黑名单")));
        this.parent = parent;
    }

    private int left() {
        return Math.max(12, this.width / 2 - 200);
    }

    private int width() {
        return Math.min(400, this.width - 24);
    }

    private int top() {
        return 52;
    }

    private int bottom() {
        return this.height - 34;
    }

    @Override
    protected void init() {
        int left = this.left();
        int width = this.width();
        this.searchField = new EditBox(this.font, left + width - 154, 6, 150, 16,
                Component.literal(Tr.get("搜索")));
        this.searchField.setMaxLength(64);
        this.searchField.setHint(Component.literal(Tr.get("名称 / ID / 拼音")));
        this.searchField.setResponder(value -> this.query = value);
        this.addRenderableWidget(this.searchField);
        int addWidth = 56;
        int deleteWidth = 70;
        int selectWidth = 46;
        int gap = 4;
        int fieldWidth = width - addWidth - deleteWidth - selectWidth - gap * 3;
        EditBox field = new EditBox(this.font, left, 28, fieldWidth, 18, Component.literal(Tr.get("方块 ID")));
        field.setMaxLength(96);
        field.setHint(Component.literal(Tr.get("方块 ID，例如 minecraft:stone")));
        this.addRenderableWidget(field);
        int selectX = left + fieldWidth + gap;
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("全选")), button -> {
            if (this.selected.size() >= BlockFinder.CONFIG.blacklist.size()) {
                this.selected.clear();
            } else {
                this.selected.addAll(BlockFinder.CONFIG.blacklist);
            }
        }).bounds(selectX, 28, selectWidth, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("删除选中")), button -> this.deleteSelected())
                .bounds(selectX + selectWidth + gap, 28, deleteWidth, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("添加")), button -> {
            String typed = field.getValue().trim();
            if (typed.isEmpty()) {
                return;
            }
            this.add(typed);
            field.setValue("");
        }).bounds(selectX + selectWidth + gap + deleteWidth + gap, 28, addWidth, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
    }

    private void add(String typed) {
        String id = typed.contains(":") ? typed.toLowerCase(java.util.Locale.ROOT)
                : "minecraft:" + typed.toLowerCase(java.util.Locale.ROOT);
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null || !BuiltInRegistries.BLOCK.containsKey(key)) {
            this.showStatus(Tr.get("找不到这个方块：") + typed);
            return;
        }
        if (BlockFinder.CONFIG.blacklist.contains(id)) {
            this.showStatus(Tr.get("已在黑名单：") + id);
            return;
        }
        BlockFinder.CONFIG.blacklist.add(id);
        BlockFinder.CONFIG.save();
        ClientEvents.reloadTargets();
        this.showStatus(Tr.get("已加入黑名单：") + id);
    }

    private void deleteSelected() {
        if (this.selected.isEmpty()) {
            return;
        }
        int count = this.selected.size();
        BlockFinder.CONFIG.blacklist.removeAll(this.selected);
        this.selected.clear();
        BlockFinder.CONFIG.save();
        ClientEvents.reloadTargets();
        this.showStatus(Tr.get("已删除：") + count + Tr.get(" 条"));
    }

    private void remove(String id) {
        BlockFinder.CONFIG.blacklist.remove(id);
        BlockFinder.CONFIG.save();
        ClientEvents.reloadTargets();
        this.showStatus(Tr.get("已移除：") + id);
    }

    private void showStatus(String text) {
        this.status = text;
        this.statusUntil = System.currentTimeMillis() + 2000L;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        int left = this.left();
        int width = this.width();
        int top = this.top();
        int bottom = this.bottom();
        List<String> list = this.visibleList();

        String title = Tr.get("黑名单") + "  " + list.size();
        graphics.drawString(this.font, title, left, 10, 0xFFFFFFFF, false);
        if (System.currentTimeMillis() < this.statusUntil) {
            graphics.drawString(this.font, this.status, left + this.font.width(title) + 12, 10,
                    0xFF9BE0A0, false);
        }
        graphics.fill(left - 2, top - 2, left + width + 2, bottom, 0x66000000);

        int visible = Math.max(1, (bottom - top) / ROW);
        this.scroll = Mth.clamp(this.scroll, 0, Math.max(0, list.size() - visible));
        graphics.enableScissor(left, top, left + width, bottom);
        for (int i = 0; i < visible; i++) {
            int index = this.scroll + i;
            if (index >= list.size()) {
                break;
            }
            String id = list.get(index);
            int y = top + i * ROW;
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            UiTheme.row(graphics, left, left + width, y - 1, ROW, hovered, this.selected.contains(id));
            String name = this.nameOf(id);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(name, width - 160), left + 4, y + 4,
                    0xFFFFFFFF, false);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(id, 120), left + width - 130, y + 4,
                    0xFF8FA0A8, false);
            int deleteX = left + width - 22;
            graphics.fill(deleteX, y + 2, deleteX + 16, y + 15, 0xFF6B2F2F);
            graphics.drawCenteredString(this.font, "x", deleteX + 8, y + 4, 0xFFFFDADA);
        }
        graphics.disableScissor();

        if (list.isEmpty()) {
            graphics.drawString(this.font, Tr.get("黑名单为空：加入常用方块（如石头）可加快扫描"),
                    left, top + 4, 0xFF888888, false);
        }
        graphics.drawString(this.font, Tr.get("点 x 移除；黑名单方块不会被扫描、高亮或计数"),
                left, this.height - 24, 0xFF777777, false);
    }

    private String nameOf(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key != null && BuiltInRegistries.BLOCK.containsKey(key)) {
            return BuiltInRegistries.BLOCK.get(key).getName().getString();
        }
        return id;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int left = this.left();
            int width = this.width();
            int top = this.top();
            int bottom = this.bottom();
            List<String> list = this.visibleList();
            int visible = Math.max(1, (bottom - top) / ROW);
            if (mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + visible * ROW) {
                int index = this.scroll + (int) ((mouseY - top) / ROW);
                if (index >= 0 && index < list.size()) {
                    String id = list.get(index);
                    if (mouseX >= left + width - 22) {
                        this.remove(id);
                        return true;
                    }
                    if (!this.selected.remove(id)) {
                        this.selected.add(id);
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int visible = Math.max(1, (this.bottom() - this.top()) / ROW);
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0,
                Math.max(0, BlockFinder.CONFIG.blacklist.size() - visible));
        return true;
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
