package com.blockfinder.client.gui;

import com.blockfinder.BlockFinder;
import com.blockfinder.client.accessory.AccessoryOptimizer;
import com.blockfinder.search.Pinyin;
import com.blockfinder.util.TextMatch;
import com.blockfinder.util.Tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Browse every Curios accessory in the pack and toggle whether the optimizer may use it.
 * The disabled ids live in the config, so they survive restarts.
 */
public class AccessoryDisableScreen extends Screen {

    private static final int ROW = 18;
    private static final int TRACK_W = 5;

    private final Screen parent;
    private final List<ItemStack> items = new ArrayList<>();
    private String query = "";
    private EditBox searchField;
    private int scroll;
    private boolean dragging;
    private String status = "";
    private long statusUntil;

    public AccessoryDisableScreen(Screen parent) {
        super(Component.literal(Tr.get("饰品禁用列表")));
        this.parent = parent;
    }

    private int left() {
        return Math.max(12, this.width / 2 - 220);
    }

    private int width() {
        return Math.min(440, this.width - 24);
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
        this.searchField = new EditBox(this.font, left, 28, width - 80, 18, Component.literal(Tr.get("搜索饰品")));
        this.searchField.setMaxLength(48);
        this.searchField.setValue(this.query);
        this.searchField.setHint(Component.literal(Tr.get("名称 / ID / 拼音")));
        this.searchField.setResponder(text -> {
            this.query = text;
            this.scroll = 0;
        });
        this.addRenderableWidget(this.searchField);
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("全解禁")), button -> {
            BlockFinder.CONFIG.accessoryDisabled.clear();
            BlockFinder.CONFIG.save();
            this.status = Tr.get("已全部解禁");
            this.statusUntil = System.currentTimeMillis() + 2000L;
        }).bounds(left + width - 76, 28, 76, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
        this.reload();
    }

    private void reload() {
        this.items.clear();
        if (!AccessoryOptimizer.available() || this.minecraft == null || this.minecraft.player == null) {
            return;
        }
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        List<ItemStack> list = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            ItemStack stack = new ItemStack(item);
            String id = AccessoryOptimizer.itemId(stack);
            if (!seen.add(id)) {
                continue;
            }
            if (AccessoryOptimizer.eligibleSlots(stack, this.minecraft.player).isEmpty()) {
                continue;
            }
            list.add(stack);
        }
        list.sort(Comparator.comparing(stack -> stack.getHoverName().getString(),
                String.CASE_INSENSITIVE_ORDER));
        this.items.addAll(list);
        this.scroll = 0;
    }

    private List<ItemStack> filtered() {
        List<ItemStack> list = new ArrayList<>();
        String needle = this.query == null ? "" : this.query.trim().toLowerCase(Locale.ROOT);
        for (ItemStack stack : this.items) {
            String name = stack.getHoverName().getString();
            String id = AccessoryOptimizer.itemId(stack);
            if (needle.isEmpty() || name.toLowerCase(Locale.ROOT).contains(needle)
                    || id.toLowerCase(Locale.ROOT).contains(needle)) {
                list.add(stack);
                continue;
            }
            if (TextMatch.isAsciiLetters(needle)) {
                List<String> syllables = Pinyin.syllables(name);
                StringBuilder initials = new StringBuilder();
                for (String syllable : syllables) {
                    if (!syllable.isEmpty()) {
                        initials.append(syllable.charAt(0));
                    }
                }
                if (TextMatch.partialPinyin(syllables, needle)
                        || initials.toString().startsWith(needle) || initials.toString().contains(needle)) {
                    list.add(stack);
                }
            }
        }
        return list;
    }

    private int visibleRows() {
        return Math.max(1, (this.bottom() - this.top()) / ROW);
    }

    private int maxScroll() {
        return Math.max(0, this.filtered().size() - this.visibleRows());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        int left = this.left();
        int width = this.width();
        int top = this.top();
        int bottom = this.bottom();
        List<ItemStack> list = this.filtered();
        String title = Tr.get("饰品禁用列表  ") + BlockFinder.CONFIG.accessoryDisabled.size()
                + Tr.get(" 个已禁用 / ") + this.items.size() + Tr.get(" 个饰品");
        graphics.drawString(this.font, title, left, 10, 0xFFFFFFFF, false);
        if (System.currentTimeMillis() < this.statusUntil) {
            graphics.drawString(this.font, this.status, left + this.font.width(title) + 12, 10,
                    0xFF9BE0A0, false);
        }
        graphics.fill(left - 2, top - 2, left + width + 2, bottom, 0x66000000);

        if (!AccessoryOptimizer.available()) {
            graphics.drawString(this.font, Tr.get("未安装 Curios"), left + 4, top + 4, 0xFF888888, false);
            return;
        }
        int visible = this.visibleRows();
        this.scroll = Mth.clamp(this.scroll, 0, Math.max(0, list.size() - visible));
        graphics.enableScissor(left, top, left + width, bottom);
        for (int i = 0; i < visible; i++) {
            int index = this.scroll + i;
            if (index >= list.size()) {
                break;
            }
            ItemStack stack = list.get(index);
            int y = top + i * ROW;
            boolean disabled = AccessoryOptimizer.isDisabled(stack);
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            UiTheme.row(graphics, left, left + width, y - 1, ROW, hovered, disabled);
            if (disabled) {
                graphics.fill(left, y, left + width, y + ROW - 1, 0x22FF6666);
            }
            graphics.fill(left + 2, y + 4, left + 13, y + 15, disabled ? 0xFFFF6666 : 0xFF2A2A2A);
            graphics.renderItem(stack, left + 17, y + 1);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(stack.getHoverName().getString(),
                    width - 130), left + 37, y + 5, disabled ? 0xFFAAAAAA : 0xFFFFFFFF, false);
            String id = AccessoryOptimizer.itemId(stack);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(id, 100),
                    left + width - 106, y + 5, 0xFF8FA0A8, false);
        }
        graphics.disableScissor();

        int trackH = bottom - top;
        graphics.fill(left + width + 2, top, left + width + 2 + TRACK_W, bottom, 0x22FFFFFF);
        if (list.size() > visible) {
            int thumbH = Math.max(10, trackH * visible / list.size());
            int max = list.size() - visible;
            int thumbY = top + (int) ((trackH - thumbH) * (this.scroll / (double) max));
            graphics.fill(left + width + 2, thumbY, left + width + 2 + TRACK_W, thumbY + thumbH, 0xCCCCCCCC);
        }
        graphics.drawString(this.font, Tr.get("左键切换禁用；禁用只影响计算，不会动物品"),
                left, this.height - 24, 0xFF777777, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int left = this.left();
        int width = this.width();
        int top = this.top();
        if (button == 0 && mouseX >= left + width + 1 && mouseX <= left + width + 2 + TRACK_W
                && mouseY >= top && mouseY <= this.bottom()) {
            this.dragging = true;
            this.jumpTo(mouseY);
            return true;
        }
        if (mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < this.bottom()) {
            int index = this.scroll + (int) ((mouseY - top) / ROW);
            List<ItemStack> list = this.filtered();
            if (index >= 0 && index < list.size()) {
                AccessoryOptimizer.toggleDisabled(list.get(index));
                this.status = AccessoryOptimizer.isDisabled(list.get(index))
                        ? Tr.get("已禁用：") + list.get(index).getHoverName().getString()
                        : Tr.get("已解禁：") + list.get(index).getHoverName().getString();
                this.statusUntil = System.currentTimeMillis() + 2000L;
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void jumpTo(double mouseY) {
        int top = this.top();
        int bottom = this.bottom();
        int visible = this.visibleRows();
        int trackH = bottom - top;
        int thumbH = Math.max(10, trackH * visible / Math.max(1, this.filtered().size()));
        int usable = Math.max(1, trackH - thumbH);
        int y = (int) (mouseY - top - thumbH / 2.0);
        this.scroll = Mth.clamp((int) Math.round(y * (double) this.maxScroll() / usable), 0, this.maxScroll());
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.dragging) {
            this.jumpTo(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.dragging) {
            this.dragging = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0, this.maxScroll());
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
