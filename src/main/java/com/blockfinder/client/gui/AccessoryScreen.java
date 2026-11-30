package com.blockfinder.client.gui;

import com.blockfinder.BlockFinder;
import com.blockfinder.client.accessory.AccessoryHighlights;
import com.blockfinder.client.accessory.AccessoryOptimizer;
import com.blockfinder.search.Pinyin;
import com.blockfinder.util.TextMatch;
import com.blockfinder.util.Tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Accessory optimizer: target attributes on the left, current vs best per slot on the right, with
 * pinning on both sides, a clear/auto toggle, draggable scrollbars and an export button.
 */
public class AccessoryScreen extends Screen {

    private static final int ROW = 16;

    private final Screen parent;
    private final Set<String> chosen = new LinkedHashSet<>();
    private final List<int[]> barRects = new ArrayList<>();
    private String query = "";
    private EditBox searchField;
    private AccessoryOptimizer.Plan plan;
    private List<AccessoryOptimizer.Scored> ranked = new ArrayList<>();
    private String status = "";
    private long statusUntil;
    private int attrScroll;
    private int goalScroll;
    private int slotScroll;
    private int rankScroll;
    private int dragBar;
    private ItemStack hoveredStack;
    private boolean showSlotItems;
    private int candidateSort;
    private final List<ItemStack> slotItems = new ArrayList<>();

    public AccessoryScreen(Screen parent) {
        super(Component.literal(Tr.get("饰品优化")));
        this.parent = parent;
        this.chosen.addAll(BlockFinder.CONFIG.accessoryAttributes);
    }

    private int totalWidth() {
        return Math.min(640, this.width - 24);
    }

    private int left() {
        return Math.max(12, (this.width - this.totalWidth()) / 2);
    }

    private int attrWidth() {
        return 200;
    }

    private int goalWidth() {
        return 120;
    }

    private int goalLeft() {
        return this.left() + this.attrWidth() + 6;
    }

    private int rightLeft() {
        return this.goalLeft() + this.goalWidth() + 6;
    }

    private int rightWidth() {
        return this.totalWidth() - this.attrWidth() - this.goalWidth() - 12;
    }

    private int top() {
        return 76;
    }

    private int bottom() {
        return this.height - 34;
    }

    private int split() {
        return this.top() + Math.min(150, (this.bottom() - this.top()) / 2);
    }

    @Override
    protected void init() {
        int left = this.left();
        int y = 28;
        this.searchField = new EditBox(this.font, left, y, this.attrWidth(), 18, Component.literal(Tr.get("搜索属性")));
        this.searchField.setMaxLength(40);
        this.searchField.setValue(this.query);
        this.searchField.setHint(Component.literal(Tr.get("搜索属性名 / 拼音")));
        this.searchField.setResponder(text -> {
            this.query = text;
            this.attrScroll = 0;
        });
        this.addRenderableWidget(this.searchField);

        int right = left + this.totalWidth();
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("导出清单")), button -> this.exportShoppingList())
                .bounds(right - 262, y, 64, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("导出方案")), button -> this.exportPlan())
                .bounds(right - 190, y, 68, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("计算")), button -> this.compute())
                .bounds(right - 116, y, 56, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("清空禁用")), button -> {
            BlockFinder.CONFIG.accessoryDisabled.clear();
            BlockFinder.CONFIG.save();
            this.compute();
        }).bounds(right - 56, y, 56, 18).build());

        this.addRenderableWidget(Button.builder(sourceLabel(), button -> {
            BlockFinder.CONFIG.accessorySource = (BlockFinder.CONFIG.accessorySource + 1) % 3;
            BlockFinder.CONFIG.save();
            button.setMessage(sourceLabel());
            this.compute();
        }).bounds(left, 52, 96, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("全选")), button -> {
            List<AccessoryOptimizer.Attr> filtered = this.filtered();
            if (filtered.stream().allMatch(attr -> this.chosen.contains(attr.id()))) {
                filtered.forEach(attr -> this.chosen.remove(attr.id()));
            } else {
                filtered.forEach(attr -> this.chosen.add(attr.id()));
            }
            this.compute();
        }).bounds(left + 100, 52, 48, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("加槽位")), button -> {
            this.showSlotItems = !this.showSlotItems;
            if (this.showSlotItems && this.slotItems.isEmpty()) {
                this.buildSlotItems();
            }
        }).bounds(left + 152, 52, 56, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("导出加槽位")),
                        button -> this.exportSlotItems())
                .bounds(left + 212, 52, 88, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("星图")),
                        button -> this.minecraft.setScreen(
                                new com.blockfinder.client.starmap.StarMapScreen(this)))
                .bounds(left + 304, 52, 56, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("快照列表…")),
                        button -> this.minecraft.setScreen(new SnapshotScreen(this)))
                .bounds(this.left() + 4, this.height - 28, 96, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("禁用列表…")),
                        button -> this.minecraft.setScreen(new AccessoryDisableScreen(this)))
                .bounds(this.width / 2 - 148, this.height - 28, 100, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
        this.compute();
    }

    private static Component sourceLabel() {
        String[] names = {Tr.get("来源：身上"), Tr.get("来源：快照"), Tr.get("来源：全部")};
        return Component.literal(names[Math.floorMod(BlockFinder.CONFIG.accessorySource, 3)]);
    }

    private List<AccessoryOptimizer.Attr> filtered() {
        List<AccessoryOptimizer.Attr> list = new ArrayList<>();
        String needle = this.query == null ? "" : this.query.trim().toLowerCase(Locale.ROOT);
        for (AccessoryOptimizer.Attr attr : AccessoryOptimizer.attributes()) {
            if (needle.isEmpty() || attr.name().toLowerCase(Locale.ROOT).contains(needle)
                    || attr.id().toLowerCase(Locale.ROOT).contains(needle)) {
                list.add(attr);
                continue;
            }
            if (!TextMatch.isAsciiLetters(needle)) {
                continue;
            }
            List<String> syllables = Pinyin.syllables(attr.name());
            StringBuilder initials = new StringBuilder();
            for (String syllable : syllables) {
                if (!syllable.isEmpty()) {
                    initials.append(syllable.charAt(0));
                }
            }
            if (TextMatch.partialPinyin(syllables, needle) || initials.toString().startsWith(needle)
                    || initials.toString().contains(needle)) {
                list.add(attr);
            }
        }
        return list;
    }

    private Set<String> targetAttributes() {
        return this.chosen.isEmpty() ? AccessoryOptimizer.allAttributeIds() : new LinkedHashSet<>(this.chosen);
    }

    /** Every accessory in the pack that grants extra Curios slots. */
    private void buildSlotItems() {
        this.slotItems.clear();
        if (this.minecraft == null || this.minecraft.player == null) {
            return;
        }
        for (ItemStack stack : AccessoryOptimizer.allRegistered()) {
            if (AccessoryOptimizer.slotBonus(stack, this.minecraft.player).isEmpty()) {
                continue;
            }
            if (AccessoryOptimizer.eligibleSlots(stack, this.minecraft.player).isEmpty()) {
                continue;
            }
            this.slotItems.add(stack);
        }
    }

    private void compute() {
        if (!AccessoryOptimizer.available()) {
            this.status = Tr.get("未安装 Curios，无法读取饰品槽");
            this.statusUntil = System.currentTimeMillis() + 4000L;
            return;
        }
        if (this.minecraft == null || this.minecraft.player == null) {
            return;
        }
        BlockFinder.CONFIG.accessoryAttributes.clear();
        BlockFinder.CONFIG.accessoryAttributes.addAll(this.chosen);
        BlockFinder.CONFIG.save();
        Set<String> attributes = this.targetAttributes();
        this.plan = AccessoryOptimizer.plan(this.minecraft, BlockFinder.CONFIG.accessorySource,
                attributes, BlockFinder.CONFIG.accessoryPrimary, !BlockFinder.CONFIG.accessoryPlanCleared);
        AccessoryHighlights.update(this.plan);
        List<ItemStack> candidates = AccessoryOptimizer.candidates(this.minecraft, BlockFinder.CONFIG.accessorySource);
        this.ranked = AccessoryOptimizer.rank(candidates, attributes, BlockFinder.CONFIG.accessoryPrimary);
        java.util.Set<String> worn = AccessoryOptimizer.equippedIds(this.minecraft.player);
        this.ranked.removeIf(scored -> worn.contains(AccessoryOptimizer.itemId(scored.stack()))
                || AccessoryOptimizer.isPinned(scored.stack()));
        this.status = Tr.get("已计算：") + this.plan.rows().size() + Tr.get(" 个槽位，候选 ")
                + this.ranked.size();
        this.statusUntil = System.currentTimeMillis() + 3000L;
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.displayClientMessage(Component.literal("饰品高亮：" + AccessoryHighlights.size()
                    + " 个槽位" + (BlockFinder.CONFIG.accessoryPlanCleared ? "（推荐已清空）" : "")), true);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.hoveredStack = null;
        this.barRects.clear();

        int left = this.left();
        String title = Tr.get("饰品优化 v1.82") + (AccessoryOptimizer.available() ? "" : Tr.get("（未安装 Curios）"));
        graphics.drawString(this.font, title, left, 10, 0xFFFFFFFF, false);
        String primary = BlockFinder.CONFIG.accessoryPrimary == null || BlockFinder.CONFIG.accessoryPrimary.isBlank()
                ? Tr.get("主属性：未设置（按所选属性之和）")
                : Tr.get("主属性：") + AccessoryOptimizer.attributeName(BlockFinder.CONFIG.accessoryPrimary);
        graphics.drawString(this.font, primary, left + 120, 10, 0xFFFFEE88, false);
        if (System.currentTimeMillis() < this.statusUntil) {
            graphics.drawString(this.font, this.status, left + 300, 10, 0xFF9BE0A0, false);
        }

        this.renderAttributes(graphics, mouseX, mouseY);
        this.renderGoals(graphics, mouseX, mouseY);
        this.renderPlan(graphics, mouseX, mouseY);
        if (this.showSlotItems) {
            this.renderSlotItems(graphics, mouseX, mouseY);
        } else {
            this.renderRanked(graphics, mouseX, mouseY);
        }

        if (this.hoveredStack != null && !this.hoveredStack.isEmpty()) {
            graphics.renderTooltip(this.font, this.hoveredStack, mouseX, mouseY);
        }
        graphics.drawString(this.font, Tr.get("逐槽左右 ☆ 分别收藏「已装备 / 推荐」；清空推荐后可手动收藏"),
                left, this.height - 24, 0xFF777777, false);
    }

    private void renderAttributes(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = this.left();
        int width = this.attrWidth();
        int top = this.top();
        int bottom = this.bottom();
        List<AccessoryOptimizer.Attr> attrs = this.filtered();
        graphics.fill(left - 2, top - 2, left + width + 2, bottom, 0x66000000);
        graphics.drawString(this.font, Tr.get("属性 ") + attrs.size(), left + 4, top + 2, 0xFFB9D9C4, false);
        int visible = Math.max(1, (bottom - top - 16) / ROW);
        this.attrScroll = Mth.clamp(this.attrScroll, 0, Math.max(0, attrs.size() - visible));
        graphics.enableScissor(left, top + 14, left + width, bottom);
        for (int i = 0; i < visible; i++) {
            int index = this.attrScroll + i;
            if (index >= attrs.size()) {
                break;
            }
            AccessoryOptimizer.Attr attr = attrs.get(index);
            int y = top + 16 + i * ROW;
            boolean ticked = this.chosen.contains(attr.id());
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            if (hovered) {
                graphics.fill(left, y, left + width, y + ROW - 1, 0x33FFFFFF);
            }
            graphics.fill(left + 2, y + 3, left + 12, y + 13, ticked ? 0xFF33FF99 : 0xFF2A2A2A);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(attr.name(), width - 18), left + 16,
                    y + 4, ticked ? 0xFFFFEE88 : 0xFFDDDDDD, false);
        }
        graphics.disableScissor();
        this.bar(graphics, left + width + 3, top + 14, bottom, this.attrScroll, attrs.size(), visible);
    }

    private void renderGoals(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = this.goalLeft();
        int width = this.goalWidth();
        int top = this.top();
        int bottom = this.bottom();
        graphics.fill(left - 2, top - 2, left + width + 2, bottom, 0x66000000);
        graphics.drawString(this.font, Tr.get("目标 / 主属性"), left + 4, top + 2, 0xFFB9D9C4, false);
        List<String> ids = new ArrayList<>(this.chosen);
        int visible = Math.max(1, (bottom - top - 16) / ROW);
        this.goalScroll = Mth.clamp(this.goalScroll, 0, Math.max(0, ids.size() - visible));
        graphics.enableScissor(left, top + 14, left + width, bottom);
        for (int i = 0; i < visible; i++) {
            int index = this.goalScroll + i;
            if (index >= ids.size()) {
                break;
            }
            String id = ids.get(index);
            int y = top + 16 + i * ROW;
            boolean primary = id.equals(BlockFinder.CONFIG.accessoryPrimary);
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            if (hovered) {
                graphics.fill(left, y, left + width, y + ROW - 1, 0x33FFFFFF);
            }
            graphics.drawString(this.font, primary ? "★" : "☆", left + 2, y + 4,
                    primary ? 0xFFFFE08A : 0xFF888888, false);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(
                            AccessoryOptimizer.attributeName(id), width - 30), left + 14, y + 4, 0xFFDDDDDD, false);
            graphics.drawString(this.font, "×", left + width - 12, y + 4, 0xFFFF8A8A, false);
        }
        graphics.disableScissor();
        if (this.chosen.isEmpty()) {
            graphics.drawString(this.font, Tr.get("未选=全部属性"), left + 4, top + 16, 0xFF888888, false);
        }
        this.bar(graphics, left + width + 3, top + 14, bottom, this.goalScroll, ids.size(), visible);
    }

    private void renderPlan(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = this.rightLeft();
        int width = this.rightWidth();
        int top = this.top();
        int planBottom = this.split();
        graphics.fill(left - 2, top - 2, left + width + 2, planBottom, 0x66000000);
        graphics.drawString(this.font, Tr.get("逐槽对比：当前 → 推荐"), left + 4, top + 2, 0xFFB9D9C4, false);
        String clearLabel = BlockFinder.CONFIG.accessoryPlanCleared ? Tr.get("自动推荐") : Tr.get("清空推荐");
        graphics.drawString(this.font, clearLabel, left + width - this.font.width(clearLabel) - 4, top + 2,
                0xFFFFCC66, false);
        List<AccessoryOptimizer.SlotRow> rows = this.plan == null ? List.of() : this.plan.rows();
        int visible = Math.max(1, (planBottom - top - 16) / ROW);
        this.slotScroll = Mth.clamp(this.slotScroll, 0, Math.max(0, rows.size() - visible));
        graphics.enableScissor(left, top + 14, left + width, planBottom);
        for (int i = 0; i < visible; i++) {
            int index = this.slotScroll + i;
            if (index >= rows.size()) {
                break;
            }
            AccessoryOptimizer.SlotRow row = rows.get(index);
            int y = top + 16 + i * ROW;
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            if (hovered) {
                graphics.fill(left, y, left + width, y + ROW - 1, 0x33FFFFFF);
                this.hoveredStack = row.best().isEmpty() ? row.current() : row.best();
            }
            boolean leftPinned = AccessoryOptimizer.isSlotLocked(row.id(), row.index());
            String pinnedItem = AccessoryOptimizer.slotPin(row.id(), row.index());
            boolean rightPinned = pinnedItem != null && !row.best().isEmpty()
                    && pinnedItem.equals(AccessoryOptimizer.itemId(row.best()));
            graphics.drawString(this.font, leftPinned ? "★" : "☆", left + 2, y + 4,
                    leftPinned ? 0xFFFFE08A : 0xFF777777, false);
            graphics.drawString(this.font, rightPinned ? "★" : "☆", left + width - 14, y + 4,
                    rightPinned ? 0xFFFFE08A : 0xFF777777, false);
            graphics.drawString(this.font, AccessoryOptimizer.slotName(row.id()) + (row.index() + 1),
                    left + 16, y + 4, 0xFFB9D9C4, false);
            String current = row.current().isEmpty() ? "—" : row.current().getHoverName().getString();
            String best = row.best().isEmpty() ? "—" : row.best().getHoverName().getString();
            boolean same = !row.current().isEmpty() && !row.best().isEmpty()
                    && ItemStack.isSameItem(row.current(), row.best());
            if (same) {
                // One item only: drawing both names was overlapping into "朋友的礼物朋友的礼物".
                graphics.drawString(this.font,
                        this.font.plainSubstrByWidth(best, width - 104), left + 86, y + 4, 0xFFFFFFFF, false);
            } else {
                int currentWidth = Math.max(10, width / 2 - 96);
                graphics.drawString(this.font, this.font.plainSubstrByWidth(current, currentWidth), left + 86,
                        y + 4, 0xFFAAAAAA, false);
                graphics.drawString(this.font, "→", left + width / 2 + 2, y + 4, 0xFF888888, false);
                int bestWidth = Math.max(10, width / 2 - 26);
                graphics.drawString(this.font, this.font.plainSubstrByWidth(best, bestWidth),
                        left + width / 2 + 12, y + 4, 0xFFFFFFFF, false);
            }
        }
        graphics.disableScissor();
        this.bar(graphics, left + width + 3, top + 14, planBottom, this.slotScroll, rows.size(), visible);
        if (this.plan != null) {
            graphics.drawString(this.font, Tr.get("当前 ") + fmt(this.plan.currentTotal())
                            + "  →  理论最大 " + fmt(this.plan.bestTotal()) ,
                    left + 4, planBottom + 4, 0xFFFFEE88, false);
        }
    }

    private void renderRanked(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = this.rightLeft();
        int width = this.rightWidth();
        int top = this.split() + 14;
        int bottom = this.bottom();
        graphics.fill(left - 2, top - 2, left + width + 2, bottom, 0x66000000);
        graphics.drawString(this.font, Tr.get("候选 ") + this.ranked.size(), left + 4, top + 2, 0xFFB9D9C4, false);
        int visible = Math.max(1, (bottom - top - 16) / ROW);
        this.rankScroll = Mth.clamp(this.rankScroll, 0, Math.max(0, this.ranked.size() - visible));
        graphics.enableScissor(left, top + 14, left + width, bottom);
        for (int i = 0; i < visible; i++) {
            int index = this.rankScroll + i;
            if (index >= this.ranked.size()) {
                break;
            }
            AccessoryOptimizer.Scored scored = this.ranked.get(index);
            int y = top + 16 + i * ROW;
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            if (hovered) {
                graphics.fill(left, y, left + width, y + ROW - 1, 0x33FFFFFF);
                this.hoveredStack = scored.stack();
            }
            graphics.renderItem(scored.stack(), left + 2, y);
            if (AccessoryOptimizer.isPinned(scored.stack())) {
                graphics.drawString(this.font, "★", left + 2, y - 2, 0xFFFFE08A, false);
            }
            graphics.drawString(this.font, this.font.plainSubstrByWidth(scored.stack().getHoverName().getString(),
                    width - 70), left + 20, y + 4, 0xFFFFFFFF, false);
            String value = this.valueText(scored);
            graphics.drawString(this.font, value, left + width - 6 - this.font.width(value), y + 4,
                    0xFF9BE0A0, false);
        }
        graphics.disableScissor();
        this.bar(graphics, left + width + 3, top + 14, bottom, this.rankScroll, this.ranked.size(), visible);
    }

    private void renderSlotItems(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = this.rightLeft();
        int width = this.rightWidth();
        int top = this.split() + 14;
        int bottom = this.bottom();
        graphics.fill(left - 2, top - 2, left + width + 2, bottom, 0x66000000);
        graphics.drawString(this.font, Tr.get("加槽位饰品 ") + this.slotItems.size(), left + 4, top + 2,
                0xFFB9D9C4, false);
        int visible = Math.max(1, (bottom - top - 16) / ROW);
        this.rankScroll = Mth.clamp(this.rankScroll, 0, Math.max(0, this.slotItems.size() - visible));
        graphics.enableScissor(left, top + 14, left + width, bottom);
        for (int i = 0; i < visible; i++) {
            int index = this.rankScroll + i;
            if (index >= this.slotItems.size()) {
                break;
            }
            ItemStack stack = this.slotItems.get(index);
            int y = top + 16 + i * ROW;
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            if (hovered) {
                graphics.fill(left, y, left + width, y + ROW - 1, 0x33FFFFFF);
                this.hoveredStack = stack;
            }
            graphics.renderItem(stack, left + 2, y);
            if (AccessoryOptimizer.isPinned(stack)) {
                graphics.drawString(this.font, "★", left + 2, y - 2, 0xFFFFE08A, false);
            }
            graphics.drawString(this.font, this.font.plainSubstrByWidth(stack.getHoverName().getString(),
                    width - 90), left + 20, y + 4, 0xFFFFFFFF, false);
            StringBuilder slots = new StringBuilder();
            AccessoryOptimizer.slotBonus(stack, this.minecraft.player).forEach((slot, amount) -> {
                if (slots.length() > 0) {
                    slots.append(" ");
                }
                slots.append("+").append(amount).append(" ").append(AccessoryOptimizer.slotName(slot));
            });
            graphics.drawString(this.font, this.font.plainSubstrByWidth(slots.toString(), 70),
                    left + width - 76, y + 4, 0xFF9BE0A0, false);
        }
        graphics.disableScissor();
        this.bar(graphics, left + width + 3, top + 14, bottom, this.rankScroll, this.slotItems.size(), visible);
    }

    private void bar(GuiGraphics graphics, int x, int top, int bottom, int scroll, int total, int visible) {
        this.barRects.add(new int[]{x, top, bottom, this.barRects.size() + 1});
        int trackH = bottom - top;
        graphics.fill(x, top, x + 5, bottom, 0x22FFFFFF);
        if (total <= visible) {
            return;
        }
        int thumbH = Math.max(10, trackH * visible / Math.max(1, total));
        int max = total - visible;
        int thumbY = top + (int) ((trackH - thumbH) * (scroll / (double) max));
        graphics.fill(x, thumbY, x + 5, thumbY + thumbH, 0xCCCCCCCC);
    }

    /** Vanilla tooltip plus "= +0.1x" after every percentage, e.g. "+10% (=+0.1x)". */
    private java.util.List<Component> tooltipWithMultiplier(ItemStack stack) {
        java.util.List<Component> lines = new java.util.ArrayList<>();
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("([+-]?\\d+(?:[.,]\\d+)?)\\s*[%％]");
        for (Component line : stack.getTooltipLines(this.minecraft == null ? null : this.minecraft.player,
                net.minecraft.world.item.TooltipFlag.NORMAL)) {
            String text = line.getString();
            java.util.regex.Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                double percent = Double.parseDouble(matcher.group(1).replace(',', '.'));
                text = text + " (=+" + fmt(percent / 100.0) + "x)";
            }
            lines.add(Component.literal(text));
        }
        return lines;
    }

    /** Candidate column: the primary bonus itself, shown as "+5" or "+10%". */
    private String valueText(AccessoryOptimizer.Scored scored) {
        String primary = BlockFinder.CONFIG.accessoryPrimary;
        if (primary != null && !primary.isBlank()) {
            AccessoryOptimizer.Bonus bonus = scored.bonuses().get(primary);
            if (bonus != null) {
                if (bonus.percent() != 0.0) {
                    return "+" + fmt(bonus.percent()) + "%";
                }
                return "+" + fmt(bonus.flat());
            }
        }
        return fmt(scored.total());
    }

    private static String fmt(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value)
                : String.format(Locale.ROOT, "%.1f", value);
    }

    /** Dump every detected slot-expanding accessory with its registry id, for testing. */
    private void exportSlotItems() {
        if (this.slotItems.isEmpty()) {
            this.buildSlotItems();
        }
        StringBuilder text = new StringBuilder("Block Finder 加槽位饰品名单\n");
        text.append("共 ").append(this.slotItems.size()).append(" 件\n\n");
        for (ItemStack stack : this.slotItems) {
            StringBuilder slots = new StringBuilder();
            AccessoryOptimizer.slotBonus(stack, this.minecraft == null ? null : this.minecraft.player)
                    .forEach((slot, amount) -> {
                        if (slots.length() > 0) {
                            slots.append(" ");
                        }
                        slots.append("+").append(amount).append(" ").append(slot);
                    });
            text.append(AccessoryOptimizer.itemId(stack)).append(" | ")
                    .append(stack.getHoverName().getString()).append(" | ")
                    .append(slots).append("\n");
        }
        String body = text.toString();
        if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(body);
        }
        try {
            Path path = FMLPaths.CONFIGDIR.get().resolve("blockfinder-slot-items.txt");
            Files.writeString(path, body, StandardCharsets.UTF_8);
            this.status = Tr.get("加槽位名单已复制并保存");
        } catch (Exception e) {
            this.status = Tr.get("名单已复制到剪贴板");
        }
        this.statusUntil = System.currentTimeMillis() + 4000L;
    }

    private void exportShoppingList() {
        if (this.plan == null) {
            return;
        }
        Map<String, Integer> need = new LinkedHashMap<>();
        for (AccessoryOptimizer.SlotRow row : this.plan.rows()) {
            if (row.best().isEmpty()) {
                continue;
            }
            if (!row.current().isEmpty() && ItemStack.isSameItem(row.current(), row.best())) {
                continue;
            }
            need.merge(row.best().getHoverName().getString(), 1, Integer::sum);
        }
        StringBuilder text = new StringBuilder("Block Finder 饰品更换清单\n");
        text.append("目标: ").append(BlockFinder.CONFIG.accessoryPrimary == null
                || BlockFinder.CONFIG.accessoryPrimary.isBlank() ? "所选属性之和"
                : AccessoryOptimizer.attributeName(BlockFinder.CONFIG.accessoryPrimary)).append("\n\n");
        if (need.isEmpty()) {
            text.append("（当前方案已经是最优，无需更换）\n");
        } else {
            need.forEach((name, count) -> text.append(count).append("x ").append(name).append("\n"));
        }
        String body = text.toString();
        if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(body);
        }
        try {
            Path path = FMLPaths.CONFIGDIR.get().resolve("blockfinder-accessory-shopping.txt");
            Files.writeString(path, body, StandardCharsets.UTF_8);
            this.status = Tr.get("清单已复制并保存");
        } catch (Exception e) {
            this.status = Tr.get("清单已复制到剪贴板");
        }
        this.statusUntil = System.currentTimeMillis() + 3000L;
    }

    private void exportPlan() {
        if (this.plan == null) {
            return;
        }
        StringBuilder text = new StringBuilder();
        text.append("Block Finder 饰品方案 v1.82.0\n");
        text.append("来源: ").append(sourceLabel().getString()).append('\n');
        text.append("目标: ").append(BlockFinder.CONFIG.accessoryPrimary == null
                        || BlockFinder.CONFIG.accessoryPrimary.isBlank()
                        ? (this.chosen.isEmpty() ? "全部属性" : "所选属性之和")
                        : AccessoryOptimizer.attributeName(BlockFinder.CONFIG.accessoryPrimary)).append('\n');
        text.append("收藏: ").append(String.join(", ", BlockFinder.CONFIG.accessoryPinned)).append("\n\n");
        for (AccessoryOptimizer.SlotRow row : this.plan.rows()) {
            text.append(AccessoryOptimizer.slotName(row.id())).append(row.index() + 1).append(": ")
                    .append(row.current().isEmpty() ? "（空）" : row.current().getHoverName().getString())
                    .append(" -> ")
                    .append(row.best().isEmpty() ? "（无）" : row.best().getHoverName().getString())
                    .append("  目标值 ").append(fmt(row.bestScore())).append('\n');
        }
        text.append("\n当前目标值: ").append(fmt(this.plan.currentTotal()))
                .append("\n最优目标值: ").append(fmt(this.plan.bestTotal())).append('\n');
        String body = text.toString();
        if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(body);
        }
        try {
            Path path = FMLPaths.CONFIGDIR.get().resolve("blockfinder-accessory-plan.txt");
            Files.writeString(path, body, StandardCharsets.UTF_8);
            this.status = Tr.get("已复制并保存 config/blockfinder-accessory-plan.txt");
        } catch (Exception e) {
            this.status = Tr.get("已复制到剪贴板（写文件失败）");
        }
        this.statusUntil = System.currentTimeMillis() + 4000L;
    }

    private int barHit(double mouseX, double mouseY) {
        for (int[] rect : this.barRects) {
            if (mouseX >= rect[0] - 5 && mouseX <= rect[0] + 7 && mouseY >= rect[1] && mouseY <= rect[2]) {
                return rect[3];
            }
        }
        return 0;
    }

    private void jumpBar(int bar, double mouseY) {
        int top = this.top() + 14;
        int bottom = this.bottom();
        for (int[] rect : this.barRects) {
            if (rect[3] == bar) {
                top = rect[1];
                bottom = rect[2];
                break;
            }
        }
        int visible = Math.max(1, (bottom - top) / ROW);
        double ratio = Mth.clamp((mouseY - top) / (double) Math.max(1, bottom - top), 0.0, 1.0);
        if (bar == 1) {
            this.attrScroll = (int) (ratio * Math.max(0, this.filtered().size() - visible));
        } else if (bar == 2) {
            this.goalScroll = (int) (ratio * Math.max(0, this.chosen.size() - visible));
        } else if (bar == 3) {
            int rows = this.plan == null ? 0 : this.plan.rows().size();
            this.slotScroll = (int) (ratio * Math.max(0, rows - visible));
        } else if (bar == 4) {
            this.rankScroll = (int) (ratio * Math.max(0, this.ranked.size() - visible));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int bar = this.barHit(mouseX, mouseY);
        if (bar != 0 && button == 0) {
            this.dragBar = bar;
            this.jumpBar(bar, mouseY);
            return true;
        }
        // plan header: clear / auto
        if (button == 0 && mouseX >= this.rightLeft() && mouseX < this.rightLeft() + this.rightWidth()
                && mouseY >= this.top() + 1 && mouseY < this.top() + 14) {
            String clearLabel = BlockFinder.CONFIG.accessoryPlanCleared ? Tr.get("自动推荐") : Tr.get("清空推荐");
            int labelX = this.rightLeft() + this.rightWidth() - this.font.width(clearLabel) - 4;
            if (mouseX >= labelX - 4) {
                BlockFinder.CONFIG.accessoryPlanCleared = !BlockFinder.CONFIG.accessoryPlanCleared;
                BlockFinder.CONFIG.save();
                this.compute();
                this.status = BlockFinder.CONFIG.accessoryPlanCleared
                        ? Tr.get("已清空推荐（收藏保留）") : Tr.get("已恢复自动推荐");
                this.statusUntil = System.currentTimeMillis() + 3000L;
                return true;
            }
        }
        if (mouseX >= this.left() && mouseX < this.left() + this.attrWidth()
                && mouseY >= this.top() + 14 && mouseY < this.bottom() && button == 0) {
            int index = this.attrScroll + (int) ((mouseY - this.top() - 16) / ROW);
            List<AccessoryOptimizer.Attr> attrs = this.filtered();
            if (index >= 0 && index < attrs.size()) {
                String id = attrs.get(index).id();
                if (!this.chosen.remove(id)) {
                    this.chosen.add(id);
                    if (BlockFinder.CONFIG.accessoryPrimary == null || BlockFinder.CONFIG.accessoryPrimary.isBlank()) {
                        BlockFinder.CONFIG.accessoryPrimary = id;
                    }
                }
                BlockFinder.CONFIG.save();
                this.compute();
                return true;
            }
        }
        if (mouseX >= this.goalLeft() && mouseX < this.goalLeft() + this.goalWidth()
                && mouseY >= this.top() + 14 && mouseY < this.bottom()) {
            int index = this.goalScroll + (int) ((mouseY - this.top() - 16) / ROW);
            List<String> ids = new ArrayList<>(this.chosen);
            if (index >= 0 && index < ids.size()) {
                String id = ids.get(index);
                if (mouseX >= this.goalLeft() + this.goalWidth() - 16) {
                    this.chosen.remove(id);
                    if (id.equals(BlockFinder.CONFIG.accessoryPrimary)) {
                        BlockFinder.CONFIG.accessoryPrimary = "";
                    }
                } else {
                    BlockFinder.CONFIG.accessoryPrimary = id.equals(BlockFinder.CONFIG.accessoryPrimary) ? "" : id;
                }
                BlockFinder.CONFIG.save();
                this.compute();
                return true;
            }
        }
        // plan rows: left star pins current, right star pins recommended
        int planTop = this.top() + 16;
        int planBottom = this.split();
        if (button == 0 && this.plan != null && mouseX >= this.rightLeft()
                && mouseX < this.rightLeft() + this.rightWidth()
                && mouseY >= planTop && mouseY < planBottom) {
            int index = this.slotScroll + (int) ((mouseY - planTop) / ROW);
            List<AccessoryOptimizer.SlotRow> rows = this.plan == null
                    ? List.of() : this.plan.rows();
            if (index >= 0 && index < rows.size()) {
                AccessoryOptimizer.SlotRow row = rows.get(index);
                boolean rightSide = mouseX >= this.rightLeft() + this.rightWidth() - 16;
                if (rightSide) {
                    if (!row.best().isEmpty()) {
                        AccessoryOptimizer.togglePinned(row.best());
                        this.compute();
                    }
                } else {
                    AccessoryOptimizer.toggleSlotLock(row.id(), row.index());
                    this.compute();
                }
                return true;
            }
        }
        int rankTop = this.split() + 14;
        if (mouseX >= this.rightLeft() && mouseX < this.rightLeft() + this.rightWidth()
                && mouseY >= rankTop + 14 && mouseY < this.bottom()) {
            int index = this.rankScroll + (int) ((mouseY - rankTop - 16) / ROW);
            if (this.showSlotItems) {
                if (index >= 0 && index < this.slotItems.size()) {
                    ItemStack stack = this.slotItems.get(index);
                    if (button == 0) {
                        AccessoryOptimizer.togglePinned(stack);
                        this.slotItems.clear();
                        this.buildSlotItems();
                        this.compute();
                        return true;
                    }
                    if (button == 1 && this.minecraft != null) {
                        String id = AccessoryOptimizer.itemId(stack);
                        this.minecraft.keyboardHandler.setClipboard(id);
                        this.status = Tr.get("已复制 ID：") + id;
                        this.statusUntil = System.currentTimeMillis() + 3000L;
                        return true;
                    }
                }
                return false;
            }
            if (index >= 0 && index < this.ranked.size()) {
                if (button == 0) {
                    AccessoryOptimizer.togglePinned(this.ranked.get(index).stack());
                } else if (button == 1) {
                    AccessoryOptimizer.toggleDisabled(this.ranked.get(index).stack());
                } else {
                    return false;
                }
                this.compute();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.dragBar != 0) {
            this.jumpBar(this.dragBar, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.dragBar != 0) {
            this.dragBar = 0;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int step = (int) Math.signum(delta);
        if (mouseX < this.goalLeft()) {
            this.attrScroll -= step;
        } else if (mouseX < this.rightLeft()) {
            this.goalScroll -= step;
        } else if (mouseY < this.split() + 14) {
            this.slotScroll -= step;
        } else {
            this.rankScroll -= step;
        }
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
