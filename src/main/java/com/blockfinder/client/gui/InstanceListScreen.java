package com.blockfinder.client.gui;

import com.blockfinder.util.Tr;

import com.blockfinder.BlockFinder;
import com.blockfinder.client.EntityTracker;
import com.blockfinder.search.Pinyin;
import com.blockfinder.util.TextMatch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lists every entity the client knows about (i.e. inside loaded chunks), sorted by name and then
 * distance, with a search box and a per-type share table on the right. Each row can be opened as a
 * live data sheet or tracked.
 */
public class InstanceListScreen extends Screen {

    private static final int ROW_HEIGHT = 16;
    private static final int STATS_ROW = 17;

    private static final class Entry {
        final Entity entity;
        final String name;
        final String typeId;
        final String typeName;
        final double distance;

        Entry(Entity entity, String name, String typeId, String typeName, double distance) {
            this.entity = entity;
            this.name = name;
            this.typeId = typeId;
            this.typeName = typeName;
            this.distance = distance;
        }
    }

    private static final class Stat {
        final String name;
        int count;

        Stat(String name) {
            this.name = name;
        }
    }

    private final Screen parent;
    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Stat> typeStats = new LinkedHashMap<>();
    private boolean livingOnly;
    private final Map<String, List<String>> syllableCache = new java.util.HashMap<>();
    private String query = "";
    private int scroll;
    private int statsScroll;
    private int listTop;
    private int listBottom;
    private int listLeft;
    private int listWidth;
    private int statsLeft;
    private int statsWidth;
    private int totalLiving;
    private int totalAll;
    private boolean draggingList;
    private boolean draggingStats;
    private int refreshTimer;
    private String jumpHighlightType = "";
    private long jumpHighlightUntil;

    @Nullable
    private EditBox searchField;

    public InstanceListScreen(Screen parent) {
        super(Component.literal(Tr.get("实体实例")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int totalWidth = Math.min(this.width - 16, 620);
        this.statsWidth = Mth.clamp((totalWidth - 160) / 3, 96, 170);
        this.listWidth = totalWidth - this.statsWidth - 8;
        this.listLeft = (this.width - totalWidth) / 2;
        this.statsLeft = this.listLeft + this.listWidth + 8;
        this.listTop = 52;
        this.listBottom = this.height - 34;
        this.rebuild();

        int filterWidth = 62;
        int refreshWidth = 54;
        int autoWidth = 58;
        int sortWidth = 66;
        int searchWidth = Math.max(50, this.listWidth - filterWidth - refreshWidth - autoWidth - sortWidth - 24);
        this.searchField = new EditBox(this.font, this.listLeft, 28, searchWidth, 18, Component.literal(Tr.get("搜索")));
        this.searchField.setMaxLength(48);
        this.searchField.setValue(this.query);
        this.searchField.setHint(Component.literal(Tr.get("搜索名称/ID")));
        this.searchField.setResponder(text -> {
            this.query = text;
            this.scroll = 0;
            this.rebuild();
        });
        this.addRenderableWidget(this.searchField);

        this.addRenderableWidget(Button.builder(filterLabel(), button -> {
            this.livingOnly = !this.livingOnly;
            button.setMessage(filterLabel());
            this.scroll = 0;
            this.rebuild();
        }).bounds(this.listLeft + searchWidth + 6, 28, filterWidth, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("刷新")), button -> this.rebuild())
                .bounds(this.listLeft + searchWidth + 6 + filterWidth + 6, 28, refreshWidth, 18).build());
        this.addRenderableWidget(Button.builder(refreshLabel(), button -> {
            this.cycleRefreshInterval();
            button.setMessage(refreshLabel());
        }).bounds(this.listLeft + searchWidth + 6 + filterWidth + 6 + refreshWidth + 6, 28, autoWidth, 18).build());
        int sortX = this.listLeft + searchWidth + 6 + filterWidth + 6 + refreshWidth + 6 + autoWidth + 6;
        this.addRenderableWidget(Button.builder(sortLabel(), button -> {
            BlockFinder.CONFIG.instanceSort = (BlockFinder.CONFIG.instanceSort + 1) % 3;
            BlockFinder.CONFIG.save();
            button.setMessage(sortLabel());
            this.rebuild();
        }).bounds(sortX, 28, sortWidth, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
    }

    private static final int[] REFRESH_OPTIONS = {0, 20, 40, 100, 200};

    private static Component sortLabel() {
        String[] labels = {Tr.get("排序：距离"), Tr.get("排序：名称"), Tr.get("排序：类型")};
        return Component.literal(labels[Math.floorMod(BlockFinder.CONFIG.instanceSort, 3)]);
    }

    private static Component refreshLabel() {
        int ticks = BlockFinder.CONFIG.instanceRefreshTicks;
        if (ticks <= 0) {
            return Component.literal(Tr.get("自动关"));
        }
        return Component.literal(Tr.get("自动") + Math.max(1, ticks / 20) + "s");
    }

    private void cycleRefreshInterval() {
        int current = BlockFinder.CONFIG.instanceRefreshTicks;
        int index = 0;
        for (int i = 0; i < REFRESH_OPTIONS.length; i++) {
            if (REFRESH_OPTIONS[i] == current) {
                index = i;
                break;
            }
        }
        BlockFinder.CONFIG.instanceRefreshTicks = REFRESH_OPTIONS[(index + 1) % REFRESH_OPTIONS.length];
        BlockFinder.CONFIG.save();
        this.refreshTimer = 0;
    }
    private Component filterLabel() {
        return Component.literal(this.livingOnly ? Tr.get("仅生物") : Tr.get("全部"));
    }

    /** Pinyin syllables are re-used across refreshes; custom names would otherwise re-parse every second. */
    private List<String> syllables(String text) {
        List<String> cached = this.syllableCache.get(text);
        if (cached == null) {
            if (this.syllableCache.size() > 512) {
                this.syllableCache.clear();
            }
            cached = Pinyin.syllables(text);
            this.syllableCache.put(text, cached);
        }
        return cached;
    }

    private void rebuild() {
        this.entries.clear();
        this.typeStats.clear();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        String needle = this.query.trim().toLowerCase(Locale.ROOT);
        this.totalAll = 0;
        this.totalLiving = 0;
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (entity == null || entity == minecraft.player || !entity.isAlive()) {
                continue;
            }
            this.totalAll++;
            boolean living = entity instanceof LivingEntity;
            if (living) {
                this.totalLiving++;
            }
            if (this.livingOnly && !living) {
                continue;
            }
            var key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            String typeId = key == null ? "?" : key.toString();
            String typeName = entity instanceof net.minecraft.world.entity.player.Player
                    ? Tr.get("玩家") : entity.getType().getDescription().getString();
            String name = entity.getName().getString();

            this.typeStats.computeIfAbsent(typeId, id -> new Stat(typeName)).count++;

            if (!needle.isEmpty()) {
                boolean match = name.toLowerCase(Locale.ROOT).contains(needle)
                        || typeName.toLowerCase(Locale.ROOT).contains(needle)
                        || typeId.contains(needle);
                if (!match && TextMatch.isAsciiLetters(needle)) {
                    match = TextMatch.partialPinyin(this.syllables(name), needle)
                            || TextMatch.partialPinyin(this.syllables(typeName), needle);
                }
                if (!match) {
                    continue;
                }
            }
            this.entries.add(new Entry(entity, name, typeId, typeName,
                    Math.sqrt(entity.distanceToSqr(minecraft.player))));
        }
        switch (Math.floorMod(BlockFinder.CONFIG.instanceSort, 3)) {
            case 1 -> this.entries.sort(
                    Comparator.comparing((Entry entry) -> entry.name, String.CASE_INSENSITIVE_ORDER)
                            .thenComparingDouble(entry -> entry.distance));
            case 2 -> this.entries.sort(
                    Comparator.comparing((Entry entry) -> entry.typeName, String.CASE_INSENSITIVE_ORDER)
                            .thenComparing(entry -> entry.typeId)
                            .thenComparingDouble(entry -> entry.distance));
            default -> this.entries.sort(
                    Comparator.comparingDouble((Entry entry) -> entry.distance)
                            .thenComparing(entry -> entry.typeName, String.CASE_INSENSITIVE_ORDER));
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        String title = Tr.get("加载区块内实体  ") + this.entries.size()
                + Tr.get("（全部 ") + this.totalAll + Tr.get(" / 生物 ") + this.totalLiving + "）";
        graphics.drawCenteredString(this.font, title, this.width / 2, 10, 0xFFFFFFFF);
        this.renderList(graphics, mouseX, mouseY);
        this.renderStats(graphics, mouseX, mouseY);
    }

    private void renderList(GuiGraphics graphics, int mouseX, int mouseY) {
        int visible = this.visibleRows();
        int maxScroll = Math.max(0, this.entries.size() - visible);
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll);

        graphics.fill(this.listLeft - 2, this.listTop - 2, this.listLeft + this.listWidth + 2,
                this.listBottom + 2, 0x66000000);
        if (this.entries.isEmpty()) {
            graphics.drawCenteredString(this.font, Tr.get("没有可显示的实体"),
                    this.listLeft + this.listWidth / 2, this.listTop + 12, 0xFF888888);
            return;
        }

        graphics.enableScissor(this.listLeft, this.listTop, this.listLeft + this.listWidth, this.listBottom);
        for (int i = 0; i < visible; i++) {
            int index = this.scroll + i;
            if (index >= this.entries.size()) {
                break;
            }
            Entry entry = this.entries.get(index);
            int y = this.listTop + i * ROW_HEIGHT;
            boolean hovered = mouseX >= this.listLeft && mouseX < this.listLeft + this.listWidth
                    && mouseY >= y && mouseY < y + ROW_HEIGHT;
            boolean tracked = EntityTracker.INSTANCE.isTracking(entry.entity.getId());
            boolean flashed = System.currentTimeMillis() < this.jumpHighlightUntil
                    && entry.typeId.equals(this.jumpHighlightType);
            int background = flashed ? 0x6633AA66
                    : (tracked ? 0x5533AACC : (hovered ? 0x44FFFFFF : 0x22000000));
            graphics.fill(this.listLeft, y, this.listLeft + this.listWidth, y + ROW_HEIGHT - 1, background);

            int color = entry.entity instanceof LivingEntity ? 0xFFFFFFFF : 0xFFB8B8B8;
            graphics.drawString(this.font, this.font.plainSubstrByWidth(entry.name, this.listWidth - 158),
                    this.listLeft + 4, y + 4, color, false);

            String distance = Math.round(entry.distance) + "m";
            graphics.drawString(this.font, distance,
                    this.listLeft + this.listWidth - 62 - this.font.width(distance), y + 4, 0xFF8FE3B0, false);

            String type = this.font.plainSubstrByWidth(shortType(entry.typeId), 60);
            graphics.drawString(this.font, type,
                    this.listLeft + this.listWidth - 96 - this.font.width(type), y + 4, 0xFF7E7E7E, false);

            int buttonX = this.listLeft + this.listWidth - 22;
            graphics.fill(buttonX, y + 2, buttonX + 18, y + 14, tracked ? 0xFF1F6F86 : 0xFF2F4A6B);
            graphics.drawCenteredString(this.font, Tr.get("追"), buttonX + 9, y + 4, 0xFFE6F0FF);
        }
        graphics.disableScissor();

        this.drawScrollbar(graphics, this.listLeft + this.listWidth - 4, this.listTop, this.listBottom,
                this.scroll, maxScroll, visible);
    }

    private List<Map.Entry<String, Stat>> sortedStats() {
        List<Map.Entry<String, Stat>> sorted = new ArrayList<>(this.typeStats.entrySet());
        sorted.sort(Comparator.<Map.Entry<String, Stat>>comparingInt(entry -> entry.getValue().count).reversed()
                .thenComparing(entry -> entry.getValue().name, String.CASE_INSENSITIVE_ORDER));
        return sorted;
    }

    private void renderStats(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(this.statsLeft - 2, this.listTop - 2, this.statsLeft + this.statsWidth + 2,
                this.listBottom + 2, 0x66000000);
        graphics.drawString(this.font, Tr.get("各类型占比"), this.statsLeft + 4, this.listTop + 2, 0xFFB9D9C4, false);

        List<Map.Entry<String, Stat>> sorted = this.sortedStats();

        int total = 0;
        for (Stat stat : this.typeStats.values()) {
            total += stat.count;
        }
        int rowsTop = this.listTop + 16;
        int rowsBottom = this.listBottom - 14;
        int visible = Math.max(1, (rowsBottom - rowsTop) / STATS_ROW);
        int maxScroll = Math.max(0, sorted.size() - visible);
        this.statsScroll = Mth.clamp(this.statsScroll, 0, maxScroll);

        graphics.enableScissor(this.statsLeft, rowsTop, this.statsLeft + this.statsWidth, rowsBottom);
        for (int i = 0; i < visible; i++) {
            int index = this.statsScroll + i;
            if (index >= sorted.size()) {
                break;
            }
            Map.Entry<String, Stat> entry = sorted.get(index);
            int count = entry.getValue().count;
            float percent = total == 0 ? 0.0F : count * 100.0F / total;
            int y = rowsTop + i * STATS_ROW;
            boolean hovered = mouseX >= this.statsLeft && mouseX < this.statsLeft + this.statsWidth - 6
                    && mouseY >= y && mouseY < y + STATS_ROW;
            if (hovered) {
                graphics.fill(this.statsLeft, y - 1, this.statsLeft + this.statsWidth - 5, y + STATS_ROW - 2,
                        0x33FFFFFF);
            }

            String label = this.font.plainSubstrByWidth(entry.getValue().name, this.statsWidth - 52);
            graphics.drawString(this.font, label, this.statsLeft + 4, y, 0xFFE0E0E0, false);
            String value = count + "  " + Math.round(percent) + "%";
            graphics.drawString(this.font, value,
                    this.statsLeft + this.statsWidth - 6 - this.font.width(value), y, 0xFF8FE3B0, false);

            int barWidth = this.statsWidth - 10;
            int filled = Math.max(1, (int) (barWidth * percent / 100.0F));
            graphics.fill(this.statsLeft + 4, y + 10, this.statsLeft + 4 + barWidth, y + 12, 0xFF2A2A2A);
            graphics.fill(this.statsLeft + 4, y + 10, this.statsLeft + 4 + filled, y + 12, 0xFF3E8E6B);
        }
        graphics.disableScissor();

        this.drawScrollbar(graphics, this.statsLeft + this.statsWidth - 4, rowsTop, rowsBottom,
                this.statsScroll, maxScroll, visible);
        String footer = Tr.get("共 ") + total + Tr.get(" 个 / ") + sorted.size() + Tr.get(" 种 · 点类型跳转");
        graphics.drawString(this.font, footer, this.statsLeft + 4, this.listBottom - 10, 0xFF777777, false);
    }

    private void drawScrollbar(GuiGraphics graphics, int x, int top, int bottom, int scroll, int maxScroll, int visible) {
        if (maxScroll <= 0) {
            return;
        }
        int trackHeight = bottom - top;
        graphics.fill(x, top, x + 3, bottom, 0xFF242424);
        int thumbHeight = Math.max(14, (int) (trackHeight * (double) visible / (visible + maxScroll)));
        int thumbY = top + (int) ((trackHeight - thumbHeight) * (double) scroll / maxScroll);
        graphics.fill(x, thumbY, x + 3, thumbY + thumbHeight, 0xFF6FA88C);
    }

    /** Scrolls the list to the first entity of that type and flashes the matching rows. */
    private void jumpToType(String typeId) {
        int target = -1;
        for (int i = 0; i < this.entries.size(); i++) {
            if (this.entries.get(i).typeId.equals(typeId)) {
                target = i;
                break;
            }
        }
        if (target < 0) {
            return;
        }
        int visible = this.visibleRows();
        this.scroll = Mth.clamp(target - visible / 2, 0, Math.max(0, this.entries.size() - visible));
        this.jumpHighlightType = typeId;
        this.jumpHighlightUntil = System.currentTimeMillis()
                + Math.max(200, BlockFinder.CONFIG.jumpHighlightMs);
    }

    private static String shortType(String id) {
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    private int visibleRows() {
        return Math.max(1, (this.listBottom - this.listTop) / ROW_HEIGHT);
    }

    private int statsVisibleRows() {
        return Math.max(1, (this.listBottom - 14 - (this.listTop + 16)) / STATS_ROW);
    }

    // -------------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && this.minecraft != null) {
            if (this.isOnListScrollbar(mouseX, mouseY)) {
                this.draggingList = true;
                this.scroll = this.scrollFor(mouseY, this.listTop, this.listBottom,
                        Math.max(0, this.entries.size() - this.visibleRows()));
                return true;
            }
            if (this.isOnStatsScrollbar(mouseX, mouseY)) {
                this.draggingStats = true;
                this.statsScroll = this.scrollFor(mouseY, this.listTop + 16, this.listBottom - 14,
                        Math.max(0, this.typeStats.size() - this.statsVisibleRows()));
                return true;
            }
            int statsRowsTop = this.listTop + 16;
            if (mouseX >= this.statsLeft && mouseX < this.statsLeft + this.statsWidth - 6
                    && mouseY >= statsRowsTop && mouseY < this.listBottom - 14) {
                int row = (int) ((mouseY - statsRowsTop) / STATS_ROW);
                List<Map.Entry<String, Stat>> sorted = this.sortedStats();
                int index = this.statsScroll + row;
                if (index >= 0 && index < sorted.size()) {
                    this.jumpToType(sorted.get(index).getKey());
                    return true;
                }
            }
            int visible = this.visibleRows();
            if (mouseX >= this.listLeft && mouseX < this.listLeft + this.listWidth - 6
                    && mouseY >= this.listTop && mouseY < this.listTop + visible * ROW_HEIGHT) {
                int row = (int) ((mouseY - this.listTop) / ROW_HEIGHT);
                int index = this.scroll + row;
                if (index >= 0 && index < this.entries.size()) {
                    Entry entry = this.entries.get(index);
                    if (mouseX >= this.listLeft + this.listWidth - 24) {
                        EntityTracker.INSTANCE.toggle(entry.entity);
                        return true;
                    }
                    this.minecraft.setScreen(new InfoScreen(this, entry.name, InfoProvider.liveEntity(entry.entity),
                entry.typeId));
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingList) {
            this.scroll = this.scrollFor(mouseY, this.listTop, this.listBottom,
                    Math.max(0, this.entries.size() - this.visibleRows()));
            return true;
        }
        if (this.draggingStats) {
            this.statsScroll = this.scrollFor(mouseY, this.listTop + 16, this.listBottom - 14,
                    Math.max(0, this.typeStats.size() - this.statsVisibleRows()));
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        this.draggingList = false;
        this.draggingStats = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private boolean isOnListScrollbar(double mouseX, double mouseY) {
        return Math.max(0, this.entries.size() - this.visibleRows()) > 0
                && mouseX >= this.listLeft + this.listWidth - 6 && mouseX <= this.listLeft + this.listWidth
                && mouseY >= this.listTop && mouseY <= this.listBottom;
    }

    private boolean isOnStatsScrollbar(double mouseX, double mouseY) {
        return Math.max(0, this.typeStats.size() - this.statsVisibleRows()) > 0
                && mouseX >= this.statsLeft + this.statsWidth - 6 && mouseX <= this.statsLeft + this.statsWidth
                && mouseY >= this.listTop + 16 && mouseY <= this.listBottom - 14;
    }

    private int scrollFor(double mouseY, int top, int bottom, int maxScroll) {
        double ratio = (mouseY - top) / (double) Math.max(1, bottom - top);
        return Mth.clamp((int) Math.round(ratio * maxScroll), 0, maxScroll);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseX >= this.statsLeft) {
            int maxScroll = Math.max(0, this.typeStats.size() - this.statsVisibleRows());
            this.statsScroll = Mth.clamp(this.statsScroll - (int) Math.signum(delta), 0, maxScroll);
            return true;
        }
        int maxScroll = Math.max(0, this.entries.size() - this.visibleRows());
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0, maxScroll);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.searchField != null && this.searchField.isFocused()) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        int step = 0;
        if (keyCode == GLFW.GLFW_KEY_DOWN) {
            step = 1;
        } else if (keyCode == GLFW.GLFW_KEY_UP) {
            step = -1;
        } else if (keyCode == GLFW.GLFW_KEY_PAGE_DOWN) {
            step = this.visibleRows();
        } else if (keyCode == GLFW.GLFW_KEY_PAGE_UP) {
            step = -this.visibleRows();
        }
        if (step != 0) {
            int maxScroll = Math.max(0, this.entries.size() - this.visibleRows());
            this.scroll = Mth.clamp(this.scroll + step, 0, maxScroll);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.draggingList || this.draggingStats) {
            return;
        }
        // Do not rebuild while a jumped-to type is flashing: the flash and its scroll must survive.
        if (System.currentTimeMillis() < this.jumpHighlightUntil) {
            return;
        }
        int interval = BlockFinder.CONFIG.instanceRefreshTicks;
        if (interval <= 0) {
            return;
        }
        if (++this.refreshTimer >= interval) {
            this.refreshTimer = 0;
            int keepScroll = this.scroll;
            int keepStats = this.statsScroll;
            this.rebuild();
            this.scroll = keepScroll;
            this.statsScroll = keepStats;
        }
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
