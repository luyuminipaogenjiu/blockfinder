package com.blockfinder.client.gui;

import com.blockfinder.BlockFinder;
import com.blockfinder.BlockFinderConfig;
import com.blockfinder.client.BlockCensus;
import com.blockfinder.client.ClientEvents;
import com.blockfinder.search.BlockFilter;
import com.blockfinder.search.Pinyin;
import com.blockfinder.util.TextMatch;
import com.blockfinder.util.Tr;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Overview of every block found in the scan area, sorted by count. Left click toggles tracking,
 * right click opens a small menu, and the right panel filters the list by mod.
 */
public class BlockOverviewScreen extends Screen {

    private static final int ROW = 18;
    private static final int TRACK_W = 4;
    private static final int[] RADII = {4, 6, 8, 12, 16};

    private final Screen parent;
    private int listLeft;
    private int listWidth;
    private int statsLeft;
    private int statsWidth;
    private int listTop;
    private int listBottom;
    private int scroll;
    private String status = "";
    private long statusUntil;
    private String modFilter;
    private String tagFilter;
    private boolean tagPanel;
    private int tagScroll;
    private String tooltipId;
    private String query = "";
    private boolean draggingScroll;
    private EditBox searchField;
    private final Map<String, ItemStack> iconCache = new HashMap<>();
    private final List<String> statMods = new ArrayList<>();
    private final List<int[]> statBounds = new ArrayList<>();
    private final java.util.Set<String> selected = new java.util.HashSet<>();
    private String menuId;
    private int menuX;
    private int menuY;

    public BlockOverviewScreen(Screen parent) {
        super(Component.literal(Tr.get("方块总览")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int totalWidth = Math.min(this.width - 16, 640);
        this.statsWidth = Mth.clamp((totalWidth - 160) / 3, 110, 190);
        this.listWidth = totalWidth - this.statsWidth - 8;
        this.listLeft = (this.width - totalWidth) / 2;
        this.statsLeft = this.listLeft + this.listWidth + 8;
        this.listTop = 72;
        this.listBottom = this.height - 34;
        this.scroll = 0;

        BlockCensus.INSTANCE.start(this.minecraft, BlockFinder.CONFIG.blockOverviewRadius,
                BlockFinder.CONFIG.blockOverviewSkipSoft);

        this.searchField = new EditBox(this.font, this.listLeft, 28, this.listWidth, 18,
                Component.literal(Tr.get("搜索方块")));
        this.searchField.setMaxLength(48);
        this.searchField.setValue(this.query);
        this.searchField.setHint(Component.literal(Tr.get("搜索名称 / ID / 标签")));
        this.searchField.setResponder(text -> {
            this.query = text;
            this.scroll = 0;
        });
        this.addRenderableWidget(this.searchField);

        int y = 50;
        int gap = 5;
        int sortWidth = 62;
        int filterWidth = 78;
        int radiusWidth = 62;
        int refreshWidth = 54;
        this.addRenderableWidget(Button.builder(sortLabel(), button -> {
            BlockFinder.CONFIG.blockOverviewSort = (BlockFinder.CONFIG.blockOverviewSort + 1) % 2;
            BlockFinder.CONFIG.save();
            button.setMessage(sortLabel());
        }).bounds(this.listLeft, y, sortWidth, 18).build());
        this.addRenderableWidget(Button.builder(filterLabel(), button -> {
            BlockFinder.CONFIG.blockOverviewSkipSoft = !BlockFinder.CONFIG.blockOverviewSkipSoft;
            BlockFinder.CONFIG.save();
            button.setMessage(filterLabel());
            this.restartScan();
        }).bounds(this.listLeft + sortWidth + gap, y, filterWidth, 18).build());
        this.addRenderableWidget(Button.builder(radiusLabel(), button -> {
            int current = BlockFinder.CONFIG.blockOverviewRadius;
            int next = RADII[0];
            for (int i = 0; i < RADII.length; i++) {
                if (RADII[i] == current) {
                    next = RADII[(i + 1) % RADII.length];
                    break;
                }
            }
            BlockFinder.CONFIG.blockOverviewRadius = next;
            BlockFinder.CONFIG.save();
            button.setMessage(radiusLabel());
            this.restartScan();
        }).bounds(this.listLeft + sortWidth + gap + filterWidth + gap, y, radiusWidth, 18).build());
        int selectAllWidth = 46;
        int blacklistWidth = 84;
        int actionsX = this.listLeft + sortWidth + gap + filterWidth + gap + radiusWidth + gap;
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("全选")), button -> {
            java.util.List<String> ids = this.sortedIds();
            if (this.selected.size() >= ids.size()) {
                this.selected.clear();
            } else {
                this.selected.addAll(ids);
            }
        }).bounds(actionsX, y, selectAllWidth, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("加入黑名单")),
                        button -> this.addSelectedBlacklist())
                .bounds(actionsX + selectAllWidth + gap, y, blacklistWidth, 18).build());
        int refreshX = this.listLeft + this.listWidth - refreshWidth;
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("重新扫描")), button -> this.restartScan())
                .bounds(refreshX, y, refreshWidth, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
    }

    /** Adds all rows ticked with the left checkbox to the blacklist. */
    private void addSelectedBlacklist() {
        if (this.selected.isEmpty()) {
            this.status = Tr.get("先勾选左侧选框，再点加入黑名单");
            this.statusUntil = System.currentTimeMillis() + 2000L;
            return;
        }
        int added = 0;
        for (String id : this.selected) {
            if (!BlockFinder.CONFIG.blacklist.contains(id)) {
                BlockFinder.CONFIG.blacklist.add(id);
                added++;
            }
        }
        int total = this.selected.size();
        this.selected.clear();
        BlockFinder.CONFIG.save();
        ClientEvents.reloadTargets();
        this.status = Tr.get("已加入黑名单：") + added + Tr.get(" / ") + total;
        this.statusUntil = System.currentTimeMillis() + 2000L;
        this.restartScan();
    }

    private void restartScan() {
        BlockCensus.INSTANCE.start(this.minecraft, BlockFinder.CONFIG.blockOverviewRadius,
                BlockFinder.CONFIG.blockOverviewSkipSoft);
        this.scroll = 0;
    }

    private static Component sortLabel() {
        return Component.literal(BlockFinder.CONFIG.blockOverviewSort == 1
                ? Tr.get("排序：名称") : Tr.get("排序：数量"));
    }

    private static Component filterLabel() {
        return Component.literal(BlockFinder.CONFIG.blockOverviewSkipSoft
                ? Tr.get("过滤植物 开") : Tr.get("过滤植物 关"));
    }

    private static Component radiusLabel() {
        return Component.literal(Tr.get("半径 ") + BlockFinder.CONFIG.blockOverviewRadius);
    }

    private static String namespaceOf(String id) {
        int colon = id.indexOf(':');
        return colon > 0 ? id.substring(0, colon) : "minecraft";
    }

    private boolean matches(String id) {
        if (this.query == null || this.query.isBlank()) {
            return true;
        }
        String needle = this.query.trim().toLowerCase(Locale.ROOT);
        String tagNeedle = needle.startsWith("#") ? needle.substring(1) : needle;
        String name = BlockCensus.INSTANCE.name(id);
        if (id.toLowerCase(Locale.ROOT).contains(needle)
                || name.toLowerCase(Locale.ROOT).contains(needle)) {
            return true;
        }
        if (!needle.startsWith("#")
                && TextMatch.isAsciiLetters(needle)
                && TextMatch.partialPinyin(Pinyin.syllables(name), needle)) {
            return true;
        }
        for (String tag : BlockCensus.INSTANCE.tags(id)) {
            if (tag.toLowerCase(Locale.ROOT).contains(tagNeedle)
                    || tagLabel(tag).toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesTag(String id) {
        return this.tagFilter == null || BlockCensus.INSTANCE.tags(id).contains(this.tagFilter);
    }

    private List<String> sortedIds() {
        Map<String, Integer> counts = BlockCensus.INSTANCE.counts();
        List<String> ids = new ArrayList<>();
        for (String id : counts.keySet()) {
            if ((this.modFilter == null || this.modFilter.equals(namespaceOf(id)))
                    && this.matchesTag(id) && this.matches(id)) {
                ids.add(id);
            }
        }
        if (BlockFinder.CONFIG.blockOverviewSort == 1) {
            ids.sort(Comparator.comparing(BlockCensus.INSTANCE::name, String.CASE_INSENSITIVE_ORDER));
        } else {
            ids.sort(Comparator.comparingInt((String id) -> counts.getOrDefault(id, 0)).reversed()
                    .thenComparing(BlockCensus.INSTANCE::name, String.CASE_INSENSITIVE_ORDER));
        }
        return ids;
    }

    /** Human label for a block tag; falls back to the raw {@code #namespace:path}. */
    private static String tagLabel(String tag) {
        String key = "tag.block." + tag.replace(':', '.').replace('/', '.');
        return I18n.exists(key) ? I18n.get(key) : "#" + tag;
    }

    private List<Map.Entry<String, Integer>> sortedTags() {
        List<Map.Entry<String, Integer>> tags =
                new ArrayList<>(BlockCensus.INSTANCE.tagCounts().entrySet());
        tags.sort(Map.Entry.<String, Integer>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey()));
        return tags;
    }

    private int visibleRows() {
        return Math.max(1, (this.listBottom - this.listTop) / ROW);
    }

    private int maxScroll(List<String> ids) {
        return Math.max(0, ids.size() - this.visibleRows());
    }

    private int trackX() {
        return this.listLeft + this.listWidth + 2;
    }

    private int thumbHeight(List<String> ids) {
        int trackH = this.listBottom - this.listTop;
        return Math.max(12, trackH * this.visibleRows() / Math.max(1, ids.size()));
    }

    private void updateScrollFromMouse(double mouseY) {
        List<String> ids = this.sortedIds();
        int max = this.maxScroll(ids);
        int trackH = this.listBottom - this.listTop;
        int thumbH = this.thumbHeight(ids);
        int usable = Math.max(1, trackH - thumbH);
        int y = (int) (mouseY - this.listTop - thumbH / 2.0);
        this.scroll = Mth.clamp((int) Math.round(y * (double) max / usable), 0, max);
    }

    @Override
    public void tick() {
        BlockCensus.INSTANCE.tick(this.minecraft);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        Map<String, Integer> counts = BlockCensus.INSTANCE.counts();
        int total = 0;
        for (int value : counts.values()) {
            total += value;
        }
        String title = Tr.get("方块总览") + "  " + counts.size() + Tr.get(" 种 / ") + total + Tr.get(" 个");
        if (BlockCensus.INSTANCE.isScanning()) {
            title += Tr.get("  [扫描 ") + BlockCensus.INSTANCE.progress() + "%]";
        }
        if (this.modFilter != null) {
            title += Tr.get("  [仅 ") + this.modFilter + "]";
        }
        if (this.tagFilter != null) {
            title += Tr.get("  [标签 ") + tagLabel(this.tagFilter) + "]";
        }
        graphics.drawString(this.font, title, this.listLeft, 10, 0xFFFFFFFF, false);
        if (System.currentTimeMillis() < this.statusUntil) {
            graphics.drawString(this.font, this.status, this.listLeft + this.font.width(title) + 12, 10,
                    0xFF9BE0A0, false);
        }

        List<String> ids = this.sortedIds();
        this.tooltipId = null;
        this.renderList(graphics, ids, counts, mouseX, mouseY);
        this.renderScrollbar(graphics, ids);
        this.renderStats(graphics, counts, total, mouseX, mouseY);
        this.renderMenu(graphics, mouseX, mouseY);
        this.renderHoverTooltip(graphics, mouseX, mouseY);
    }

    private void renderList(GuiGraphics graphics, List<String> ids, Map<String, Integer> counts,
                            int mouseX, int mouseY) {
        graphics.enableScissor(this.listLeft, this.listTop, this.listLeft + this.listWidth, this.listBottom);
        for (int i = 0; i < this.visibleRows(); i++) {
            int index = this.scroll + i;
            if (index >= ids.size()) {
                break;
            }
            String id = ids.get(index);
            int y = this.listTop + i * ROW;
            boolean hovered = mouseX >= this.listLeft && mouseX < this.listLeft + this.listWidth
                    && mouseY >= y && mouseY < y + ROW;
            if (hovered) {
                graphics.fill(this.listLeft, y, this.listLeft + this.listWidth, y + ROW - 1, 0x33FFFFFF);
                this.tooltipId = id;
            }
            boolean ticked = this.selected.contains(id);
            int boxX = this.listLeft + 2;
            graphics.fill(boxX, y + 3, boxX + 12, y + 15, ticked ? 0xFF33FF99 : 0xFF2A2A2A);
            graphics.fill(boxX, y + 3, boxX + 12, y + 4, 0xFF8FA0A8);
            if (ticked) {
                graphics.fill(boxX + 3, y + 8, boxX + 9, y + 10, 0xFF102010);
            }
            ItemStack icon = this.iconCache.computeIfAbsent(id, BlockFilter::iconOf);
            if (!icon.isEmpty()) {
                graphics.renderItem(icon, this.listLeft + 17, y + 1);
            }
            String countText = String.valueOf(counts.getOrDefault(id, 0));
            int countW = this.font.width(countText);
            int countX = this.listLeft + this.listWidth - 6 - countW;
            int idLeft = this.listLeft + this.listWidth - 150;
            int idWidth = Math.max(20, countX - 6 - idLeft);
            String name = this.font.plainSubstrByWidth(BlockCensus.INSTANCE.name(id),
                    idLeft - (this.listLeft + 37) - 6);
            graphics.drawString(this.font, name, this.listLeft + 37, y + 4, 0xFFFFFFFF, false);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(id, idWidth), idLeft, y + 4,
                    0xFF8FA0A8, false);
            graphics.drawString(this.font, countText, countX, y + 4, 0xFF9BE0A0, false);
        }
        graphics.disableScissor();

        if (BlockCensus.INSTANCE.isScanning()) {
            graphics.drawString(this.font, Tr.get("正在扫描…"), this.listLeft, this.listBottom + 4, 0xFF777777, false);
        } else if (ids.isEmpty()) {
            graphics.drawString(this.font, Tr.get("没有匹配的方块"), this.listLeft, this.listTop + 4, 0xFF888888, false);
        }
        graphics.drawString(this.font, Tr.get("勾选框可批量加黑名单；左键行加入/移除追踪；右键更多"),
                this.listLeft, this.height - 24, 0xFF777777, false);
    }

    /** Item tooltip for the hovered row, plus its count and block tags. */
    private void renderHoverTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (this.menuId != null || this.tooltipId == null) {
            return;
        }
        String id = this.tooltipId;
        ItemStack icon = this.iconCache.computeIfAbsent(id, BlockFilter::iconOf);
        List<Component> lines = new ArrayList<>();
        if (!icon.isEmpty() && this.minecraft != null && this.minecraft.player != null) {
            lines.addAll(icon.getTooltipLines(this.minecraft.player, TooltipFlag.Default.NORMAL));
        } else {
            lines.add(Component.literal(BlockCensus.INSTANCE.name(id)));
            lines.add(Component.literal(id).withStyle(ChatFormatting.GRAY));
        }
        int count = BlockCensus.INSTANCE.counts().getOrDefault(id, 0);
        lines.add(Component.literal(Tr.get("数量 ") + count).withStyle(ChatFormatting.GRAY));
        List<String> tags = BlockCensus.INSTANCE.tags(id);
        if (!tags.isEmpty()) {
            String joined = String.join(", ", tags.subList(0, Math.min(6, tags.size())));
            if (tags.size() > 6) {
                joined += " …";
            }
            lines.add(Component.literal(Tr.get("标签: ") + joined).withStyle(ChatFormatting.DARK_GRAY));
        }
        graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
    }

    private void renderScrollbar(GuiGraphics graphics, List<String> ids) {
        int max = this.maxScroll(ids);
        if (max <= 0) {
            return;
        }
        int x = this.trackX();
        int trackH = this.listBottom - this.listTop;
        int thumbH = this.thumbHeight(ids);
        int thumbY = this.listTop + (int) ((trackH - thumbH) * (this.scroll / (double) max));
        graphics.fill(x, this.listTop, x + TRACK_W, this.listBottom, 0x33FFFFFF);
        graphics.fill(x, thumbY, x + TRACK_W, thumbY + thumbH, 0xCCCCCCCC);
    }

    private int statsTop() {
        return 28;
    }

    private int statsBottom() {
        return this.height - 34;
    }

    private int tagToggleX() {
        return this.statsLeft + this.statsWidth - 36;
    }

    private int tagToggleY() {
        return this.statsTop() + 1;
    }

    private int tagToggleWidth() {
        return 34;
    }

    private int tagToggleHeight() {
        return 14;
    }

    private int tagListTop() {
        return this.statsTop() + 18;
    }

    private int tagRowsTop() {
        return this.tagListTop() + 14;
    }

    private int tagRowHeight() {
        return 14;
    }

    private int visibleTagRows() {
        return Math.max(1, (this.statsBottom() - 40 - this.tagRowsTop()) / this.tagRowHeight());
    }

    private int maxTagScroll() {
        return Math.max(0, this.sortedTags().size() - this.visibleTagRows());
    }

    private void renderStats(GuiGraphics graphics, Map<String, Integer> counts, int total,
                             int mouseX, int mouseY) {
        int top = this.statsTop();
        int bottom = this.statsBottom();
        graphics.fill(this.statsLeft - 2, top - 2, this.statsLeft + this.statsWidth + 2, bottom, 0x66000000);

        boolean speciesMode = BlockFinder.CONFIG.blockOverviewStatMode == 1;
        String header = this.tagPanel ? Tr.get("标签筛选")
                : (speciesMode ? Tr.get("模组种类数") : Tr.get("模组占比"));
        graphics.drawString(this.font, header, this.statsLeft + 4, top + 2, 0xFFB9D9C4, false);
        if (!this.tagPanel) {
            String hint = Tr.get("(点击切换)");
            int hintX = this.statsLeft + 6 + this.font.width(header);
            if (hintX + this.font.width(hint) < this.tagToggleX()) {
                graphics.drawString(this.font, hint, hintX, top + 2, 0xFF777777, false);
            }
        }

        int toggleX = this.tagToggleX();
        graphics.fill(toggleX, this.tagToggleY(), toggleX + this.tagToggleWidth(),
                this.tagToggleY() + this.tagToggleHeight(), this.tagPanel ? 0xFF2E5E46 : 0xFF2A2A2A);
        graphics.drawCenteredString(this.font, this.tagPanel ? Tr.get("模组") : Tr.get("标签"),
                toggleX + this.tagToggleWidth() / 2, this.tagToggleY() + 3, 0xFFFFFFFF);

        if (this.tagPanel) {
            this.renderTagStats(graphics, total, mouseX, mouseY);
            return;
        }

        Map<String, Integer> byNamespace = new LinkedHashMap<>();
        Map<String, Integer> speciesByNamespace = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            String ns = namespaceOf(entry.getKey());
            byNamespace.merge(ns, entry.getValue(), Integer::sum);
            speciesByNamespace.merge(ns, 1, Integer::sum);
        }
        Map<String, Integer> source = speciesMode ? speciesByNamespace : byNamespace;
        List<Map.Entry<String, Integer>> mods = new ArrayList<>(source.entrySet());
        mods.sort(Map.Entry.<String, Integer>comparingByValue().reversed());

        int maximum = 1;
        for (int value : source.values()) {
            maximum = Math.max(maximum, value);
        }

        this.statMods.clear();
        this.statBounds.clear();
        int y = top + 18;
        for (Map.Entry<String, Integer> mod : mods) {
            if (y > bottom - 40) {
                break;
            }
            int value = mod.getValue();
            boolean hovered = mouseX >= this.statsLeft && mouseX < this.statsLeft + this.statsWidth
                    && mouseY >= y - 1 && mouseY < y + 12;
            if (mod.getKey().equals(this.modFilter)) {
                graphics.fill(this.statsLeft, y - 1, this.statsLeft + this.statsWidth, y + 12, 0x5533FF99);
            } else if (hovered) {
                graphics.fill(this.statsLeft, y - 1, this.statsLeft + this.statsWidth, y + 12, 0x33FFFFFF);
            }
            int barWidth = Math.max(1, (int) ((this.statsWidth - 8) * (value / (double) maximum)));
            graphics.fill(this.statsLeft + 4, y, this.statsLeft + 4 + barWidth, y + 10, 0x5533FF99);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(mod.getKey(), this.statsWidth - 60),
                    this.statsLeft + 6, y + 1, 0xFFFFFFFF, false);
            String right = speciesMode ? (value + Tr.get(" 种")) : ((total == 0 ? 0 : value * 100L / total) + "%");
            graphics.drawString(this.font, right, this.statsLeft + this.statsWidth - 6 - this.font.width(right),
                    y + 1, 0xFF9BE0A0, false);
            this.statMods.add(mod.getKey());
            this.statBounds.add(new int[]{y - 1, y + 12});
            y += 14;
        }

        int footerY = Math.min(bottom - 26, y + 6);
        graphics.drawString(this.font, Tr.get("方块种类 ") + counts.size(), this.statsLeft + 4, footerY, 0xFFB9D9C4, false);
        graphics.drawString(this.font, Tr.get("方块总数 ") + total, this.statsLeft + 4, footerY + 12, 0xFFB9D9C4, false);
    }

    private void renderTagStats(GuiGraphics graphics, int total, int mouseX, int mouseY) {
        int rowsTop = this.tagRowsTop();
        int rowH = this.tagRowHeight();
        int visible = this.visibleTagRows();
        List<Map.Entry<String, Integer>> tags = this.sortedTags();
        this.tagScroll = Mth.clamp(this.tagScroll, 0, Math.max(0, tags.size() - visible));

        boolean allHovered = mouseX >= this.statsLeft && mouseX < this.statsLeft + this.statsWidth
                && mouseY >= this.tagListTop() && mouseY < this.tagListTop() + rowH;
        if (this.tagFilter == null) {
            graphics.fill(this.statsLeft, this.tagListTop(), this.statsLeft + this.statsWidth,
                    this.tagListTop() + rowH, 0x5533FF99);
        } else if (allHovered) {
            graphics.fill(this.statsLeft, this.tagListTop(), this.statsLeft + this.statsWidth,
                    this.tagListTop() + rowH, 0x33FFFFFF);
        }
        graphics.drawString(this.font, Tr.get("全部"), this.statsLeft + 6, this.tagListTop() + 3,
                0xFFFFFFFF, false);
        String allCount = String.valueOf(total);
        graphics.drawString(this.font, allCount,
                this.statsLeft + this.statsWidth - 6 - this.font.width(allCount),
                this.tagListTop() + 3, 0xFF9BE0A0, false);

        graphics.enableScissor(this.statsLeft, rowsTop, this.statsLeft + this.statsWidth,
                rowsTop + visible * rowH);
        for (int i = 0; i < visible; i++) {
            int index = this.tagScroll + i;
            if (index >= tags.size()) {
                break;
            }
            Map.Entry<String, Integer> tag = tags.get(index);
            int y = rowsTop + i * rowH;
            boolean hovered = mouseX >= this.statsLeft && mouseX < this.statsLeft + this.statsWidth
                    && mouseY >= y && mouseY < y + rowH;
            if (tag.getKey().equals(this.tagFilter)) {
                graphics.fill(this.statsLeft, y, this.statsLeft + this.statsWidth, y + rowH, 0x5533FF99);
            } else if (hovered) {
                graphics.fill(this.statsLeft, y, this.statsLeft + this.statsWidth, y + rowH, 0x33FFFFFF);
            }
            String label = tagLabel(tag.getKey());
            graphics.drawString(this.font, this.font.plainSubstrByWidth(label, this.statsWidth - 38),
                    this.statsLeft + 6, y + 3, 0xFFFFFFFF, false);
            String right = String.valueOf(tag.getValue());
            graphics.drawString(this.font, right,
                    this.statsLeft + this.statsWidth - 6 - this.font.width(right), y + 3, 0xFF9BE0A0, false);
        }
        graphics.disableScissor();

        int max = Math.max(0, tags.size() - visible);
        if (max > 0) {
            int x = this.statsLeft + this.statsWidth - 4;
            int trackH = visible * rowH;
            int thumbH = Math.max(12, trackH * visible / Math.max(1, tags.size()));
            int thumbY = rowsTop + (int) ((trackH - thumbH) * (this.tagScroll / (double) max));
            graphics.fill(x, rowsTop, x + 3, rowsTop + trackH, 0x33FFFFFF);
            graphics.fill(x, thumbY, x + 3, thumbY + thumbH, 0xCCCCCCCC);
        }

        int footerY = this.statsBottom() - 26;
        graphics.drawString(this.font, Tr.get("标签 ") + tags.size() + Tr.get(" 个"), this.statsLeft + 4,
                footerY, 0xFFB9D9C4, false);
        if (this.tagFilter != null) {
            graphics.drawString(this.font, this.font.plainSubstrByWidth(tagLabel(this.tagFilter),
                    this.statsWidth - 12), this.statsLeft + 4, footerY + 12, 0xFF8FE3B0, false);
        }
    }

    private void renderMenu(GuiGraphics graphics, int mouseX, int mouseY) {
        if (this.menuId == null) {
            return;
        }
        String[] options = {this.isTracked(this.menuId) ? Tr.get("移除追踪") : Tr.get("加入追踪"),
                Tr.get("复制 ID"), Tr.get("只看该模组"), Tr.get("加入黑名单")};
        int width = 86;
        int height = options.length * 14 + 4;
        graphics.fill(this.menuX - 2, this.menuY - 2, this.menuX + width, this.menuY + height, 0xF0202020);
        for (int i = 0; i < options.length; i++) {
            int y = this.menuY + i * 14;
            boolean hovered = mouseX >= this.menuX && mouseX < this.menuX + width && mouseY >= y && mouseY < y + 14;
            if (hovered) {
                graphics.fill(this.menuX, y, this.menuX + width, y + 14, 0x5533FF99);
            }
            graphics.drawString(this.font, options[i], this.menuX + 4, y + 3, 0xFFFFFFFF, false);
        }
    }

    private boolean isTracked(String id) {
        for (BlockFinderConfig.TargetEntry entry : BlockFinder.CONFIG.blocks) {
            if (entry.id.equalsIgnoreCase(id)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.menuId != null) {
            int width = 86;
            int height = 4 * 14 + 4;
            if (mouseX >= this.menuX && mouseX < this.menuX + width
                    && mouseY >= this.menuY && mouseY < this.menuY + height) {
                int option = (int) ((mouseY - this.menuY) / 14);
                String id = this.menuId;
                if (option == 0) {
                    this.toggleTarget(id);
                } else if (option == 1) {
                    if (this.minecraft != null) {
                        this.minecraft.keyboardHandler.setClipboard(id);
                        this.status = Tr.get("已复制：") + id;
                        this.statusUntil = System.currentTimeMillis() + 2000L;
                    }
                } else if (option == 2) {
                    this.modFilter = namespaceOf(id);
                    this.scroll = 0;
                } else {
                    if (!BlockFinder.CONFIG.blacklist.contains(id)) {
                        BlockFinder.CONFIG.blacklist.add(id);
                        BlockFinder.CONFIG.save();
                        ClientEvents.reloadTargets();
                    }
                    this.status = Tr.get("已加入黑名单：") + BlockCensus.INSTANCE.name(id);
                    this.statusUntil = System.currentTimeMillis() + 2000L;
                    this.restartScan();
                }
                this.menuId = null;
                return true;
            }
            this.menuId = null;
            return true;
        }
        if (button == 0) {
            if (mouseX >= this.tagToggleX() && mouseX < this.tagToggleX() + this.tagToggleWidth()
                    && mouseY >= this.tagToggleY() && mouseY < this.tagToggleY() + this.tagToggleHeight()) {
                this.tagPanel = !this.tagPanel;
                this.tagScroll = 0;
                return true;
            }
            if (this.tagPanel && mouseX >= this.statsLeft && mouseX < this.statsLeft + this.statsWidth
                    && mouseY >= this.tagListTop() && mouseY < this.tagRowsTop() + this.visibleTagRows() * this.tagRowHeight()) {
                if (mouseY < this.tagRowsTop()) {
                    this.tagFilter = null;
                    this.scroll = 0;
                    return true;
                }
                int index = this.tagScroll + (int) ((mouseY - this.tagRowsTop()) / this.tagRowHeight());
                List<Map.Entry<String, Integer>> tags = this.sortedTags();
                if (index >= 0 && index < tags.size()) {
                    String tag = tags.get(index).getKey();
                    this.tagFilter = tag.equals(this.tagFilter) ? null : tag;
                    this.scroll = 0;
                    return true;
                }
            }
            int x = this.trackX();
            if (mouseX >= x - 1 && mouseX < x + TRACK_W + 1
                    && mouseY >= this.listTop && mouseY <= this.listBottom) {
                this.draggingScroll = true;
                this.updateScrollFromMouse(mouseY);
                return true;
            }
            if (mouseX >= this.listLeft && mouseX < this.listLeft + this.listWidth
                    && mouseY >= this.listTop && mouseY < this.listBottom) {
                List<String> ids = this.sortedIds();
                int index = this.scroll + (int) ((mouseY - this.listTop) / ROW);
                if (index >= 0 && index < ids.size()) {
                    String rowId = ids.get(index);
                    if (mouseX >= this.listLeft + 2 && mouseX < this.listLeft + 15) {
                        if (!this.selected.remove(rowId)) {
                            this.selected.add(rowId);
                        }
                        return true;
                    }
                    this.toggleTarget(rowId);
                    return true;
                }
            }
            if (!this.tagPanel && mouseX >= this.statsLeft && mouseX < this.statsLeft + this.statsWidth
                    && mouseY >= 28 && mouseY < 42) {
                BlockFinder.CONFIG.blockOverviewStatMode = (BlockFinder.CONFIG.blockOverviewStatMode + 1) % 2;
                BlockFinder.CONFIG.save();
                return true;
            }
            if (!this.tagPanel) {
                for (int i = 0; i < this.statBounds.size(); i++) {
                    int[] bounds = this.statBounds.get(i);
                    if (mouseX >= this.statsLeft && mouseX < this.statsLeft + this.statsWidth
                            && mouseY >= bounds[0] && mouseY < bounds[1]) {
                        String mod = this.statMods.get(i);
                        this.modFilter = mod.equals(this.modFilter) ? null : mod;
                        this.scroll = 0;
                        return true;
                    }
                }
            }
        } else if (button == 1) {
            if (mouseX >= this.listLeft && mouseX < this.listLeft + this.listWidth
                    && mouseY >= this.listTop && mouseY < this.listBottom) {
                List<String> ids = this.sortedIds();
                int index = this.scroll + (int) ((mouseY - this.listTop) / ROW);
                if (index >= 0 && index < ids.size()) {
                    this.menuId = ids.get(index);
                    this.menuX = (int) mouseX;
                    this.menuY = (int) mouseY;
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void toggleTarget(String id) {
        if (this.isTracked(id)) {
            BlockFinder.CONFIG.blocks.removeIf(entry -> entry.id.equalsIgnoreCase(id));
            BlockFinder.CONFIG.save();
            ClientEvents.reloadTargets();
            this.status = Tr.get("已移除追踪：") + BlockCensus.INSTANCE.name(id);
        } else {
            BlockFinder.CONFIG.blocks.add(new BlockFinderConfig.TargetEntry(id));
            BlockFinder.CONFIG.save();
            ClientEvents.reloadTargets();
            this.status = Tr.get("已加入追踪：") + BlockCensus.INSTANCE.name(id);
        }
        this.statusUntil = System.currentTimeMillis() + 2000L;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingScroll) {
            this.updateScrollFromMouse(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.draggingScroll) {
            this.draggingScroll = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (this.tagPanel && mouseX >= this.statsLeft && mouseX < this.statsLeft + this.statsWidth
                && mouseY >= this.statsTop() && mouseY < this.statsBottom()) {
            this.tagScroll = Mth.clamp(this.tagScroll - (int) Math.signum(delta), 0, this.maxTagScroll());
            return true;
        }
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0,
                this.maxScroll(this.sortedIds()));
        return true;
    }

    @Override
    public void onClose() {
        BlockCensus.INSTANCE.stop();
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
