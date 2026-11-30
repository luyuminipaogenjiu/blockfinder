package com.blockfinder.client.gui;

import com.blockfinder.util.Tr;

import com.blockfinder.BlockFinder;
import com.blockfinder.BlockFinderConfig;
import com.blockfinder.client.ClientEvents;
import com.blockfinder.search.BlockFilter;
import com.blockfinder.search.EntityFilter;
import com.blockfinder.search.EntitySearchManager;
import com.blockfinder.search.SearchIndex;
import com.blockfinder.search.SearchManager;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.GuiGraphics;

import javax.annotation.Nullable;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The whole UI: four tabs (block search, entity search, target lists, settings).
 *
 * <p>Search tabs show the result list in the same area the target list would occupy, so the
 * dropdown can never overlap the list. Lists live on their own tab with per-row
 * enable / edit / delete.</p>
 */
public class FinderScreen extends Screen {

    private static final int TAB_BLOCKS = 0;
    private static final int TAB_ENTITIES = 1;
    private static final int TAB_LISTS = 2;
    private static final int TAB_SETTINGS = 3;

    private static final int TAB_Y = 6;
    private static final int TAB_H = 20;
    private static final int ROW_H = 20;
    private static final int RESULT_ROW = 17;
    private static final int RESULT_MAX = 10;

    private static final int INPUT_Y = 44;
    private static final int PANEL_TOP = 70;


    private final BlockFinderConfig config = BlockFinder.CONFIG;

    private int tab = TAB_BLOCKS;
    private int listKind = TAB_BLOCKS;
    private boolean hideTabs;
    private Screen returnTo;
    private int contentWidth;
    private int contentX;
    private int panelBottom;
    private int resultRows;

    private EditBox input;
    private List<SearchIndex.Entry> results = List.of();
    private int resultTotal;
    private int resultScroll;
    private int resultIndex;

    private int listScroll;
    private int editingKind = -1;
    private int editingIndex = -1;
    private String pendingInput;

    private String pendingQuery;
    private long pendingQueryAt;
    private String statusMessage = "";
    private long statusUntil;

    private boolean dirty;
    private boolean rebuildPending;
    private boolean refreshPending;
    private final Map<String, ItemStack> iconCache = new java.util.HashMap<>();
    private boolean hoverBlocks;
    private String hoverId;
    private final java.util.LinkedHashSet<String> selectedResults = new java.util.LinkedHashSet<>();
    private final java.util.LinkedHashSet<String> selectedListIds = new java.util.LinkedHashSet<>();
    private Button addButton;

    public FinderScreen() {
        super(Component.literal(Tr.get("方块搜索器")));
    }

    /** Opens on a specific tab: 0 = blocks, 1 = entities, 2 = lists. */
    public FinderScreen(int initialTab) {
        this();
        this.tab = initialTab;
        this.listKind = initialTab;
    }

    /** Opened from the hub as a single-purpose page: no tab rail, closes back to the hub. */
    public FinderScreen(int initialTab, Screen returnTo) {
        this(initialTab);
        this.hideTabs = true;
        this.returnTo = returnTo;
    }

    // ------------------------------------------------------------------- layout

    @Override
    protected void init() {
        this.contentWidth = Math.min(this.width - (this.hideTabs ? 16 : 128), 420);
        this.contentX = this.hideTabs
                ? (this.width - this.contentWidth) / 2
                : 104 + Math.max(0, (this.width - 104 - this.contentWidth) / 2);
        this.panelBottom = this.height - 30;
        this.resultRows = Math.max(1, Math.min(RESULT_MAX, (this.panelBottom - PANEL_TOP - 16) / RESULT_ROW));

        this.addTabs();

        this.input = null;
        if (this.tab == TAB_LISTS) {
            this.buildListsTab();
        } else {
            this.buildSearchTab();
        }

        int footerY = this.height - 26;
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> actions = new java.util.ArrayList<>();
        if (this.tab == TAB_LISTS) {
            labels.add(Tr.get("＋ 添加"));
            actions.add(() -> this.openSearchFor(this.listKind));
            boolean allSelected = !this.listForKind().isEmpty()
                    && this.selectedListIds.size() >= this.listForKind().size();
            labels.add(allSelected ? Tr.get("全不选") : Tr.get("全选"));
            actions.add(this::toggleSelectAll);
            if (!this.selectedListIds.isEmpty()) {
                labels.add(Tr.get("删所选") + this.selectedListIds.size());
                actions.add(this::deleteSelectedListEntries);
            }
            labels.add(Tr.get("存预设"));
            actions.add(this::openPresetFromList);
            if (this.hideTabs && this.listKind != TAB_LISTS) {
                labels.add(Tr.get("返回搜索"));
                actions.add(() -> this.switchTab(this.listKind));
            }
        } else {
            labels.add(Tr.get("查看"));
            actions.add(this::openInfoForInput);
            labels.add(Tr.get("清空"));
            actions.add(this::clearCurrentTargets);
            if (this.hideTabs) {
                labels.add(Tr.get("追踪列表"));
                actions.add(() -> this.switchTab(TAB_LISTS));
            }
            if (this.tab == TAB_BLOCKS && !this.hideTabs) {
                labels.add(Tr.get("群系"));
                actions.add(this::openBiomes);
                labels.add(Tr.get("结构"));
                actions.add(this::openStructures);
                labels.add(Tr.get("路点"));
                actions.add(this::openWaypoints);
                labels.add(Tr.get("总览"));
                actions.add(this::openBlockOverview);
            }
            if (this.tab == TAB_ENTITIES && !this.hideTabs) {
                labels.add(Tr.get("实例"));
                actions.add(this::openLiveEntity);
            }
        }
        int doneWidth = 56;
        int gap = 4;
        int available = Math.max(36, this.contentWidth - doneWidth - gap);
        int count = Math.max(1, labels.size());
        int buttonWidth = Math.max(32, Math.min(56, (available - gap * (count - 1)) / count));
        int x = this.contentX;
        for (int i = 0; i < labels.size(); i++) {
            final int index = i;
            this.addRenderableWidget(Button.builder(Component.literal(labels.get(i)),
                            button -> actions.get(index).run())
                    .bounds(x, footerY, buttonWidth, ROW_H).build());
            x += buttonWidth + gap;
        }
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("完成")), button -> this.onClose())
                .bounds(this.contentX + this.contentWidth - doneWidth, footerY, doneWidth, ROW_H).build());
        if (this.editingKind >= 0) {
            this.addRenderableWidget(Button.builder(Component.literal(Tr.get("取消修改")), button -> this.cancelEdit())
                    .bounds(this.contentX, footerY - 24, 74, ROW_H).build());
        }
    }

    private void addTabs() {
        // Drawn and hit-tested manually so the rail matches the hub/card style.
        if (this.hideTabs) {
            this.addRenderableWidget(Button.builder(Component.literal(Tr.get("返回主菜单")), button -> {
                if (this.minecraft != null) {
                    this.minecraft.setScreen(this.returnTo);
                }
            }).bounds(8, this.height - 26, 76, 18).build());
        }
    }

    private void switchTab(int newTab) {
        if (newTab == TAB_SETTINGS) {
            this.openSettings();
            return;
        }
        if (this.tab == newTab) {
            return;
        }
        this.tab = newTab;
        this.results = List.of();
        this.selectedResults.clear();
        this.selectedListIds.clear();
        this.resultScroll = 0;
        this.resultIndex = 0;
        this.listScroll = 0;
        this.rebuildPending = true;
    }

    private void openSearchFor(int kind) {
        this.listKind = kind;
        this.tab = kind == TAB_BLOCKS ? TAB_BLOCKS : TAB_ENTITIES;
        this.rebuildPending = true;
    }

    private List<BlockFinderConfig.TargetEntry> currentList() {
        return this.tab == TAB_ENTITIES ? this.config.entities : this.config.blocks;
    }

    private void clearCurrentTargets() {
        this.currentList().clear();
        this.listScroll = 0;
        this.refreshPending = true;
        this.dirty = true;
        this.status(Tr.get("已清空列表"));
    }

    private void buildSearchTab() {
        boolean blocks = this.tab == TAB_BLOCKS;
        this.input = new EditBox(this.font, this.contentX, INPUT_Y, this.contentWidth - 88, ROW_H,
                Component.literal("search"));
        this.input.setMaxLength(120);
        String initial = this.pendingInput != null ? this.pendingInput
                : (blocks ? this.config.query : this.config.entityQuery);
        this.pendingInput = null;
        this.input.setValue(initial);
        this.input.setHint(Component.literal(blocks ? Tr.get("钻石 / diamond_ore") : Tr.get("僵尸 / zombie / *")));
        this.input.setResponder(text -> {
            if (blocks) {
                this.config.query = text;
            } else {
                this.config.entityQuery = text;
            }
            this.dirty = true;
            this.scheduleQuery(text);
        });
        this.addRenderableWidget(this.input);
        this.addRenderableWidget(Button.builder(Component.literal("★"), button -> {
            String text = this.input == null ? "" : this.input.getValue().trim();
            if (!text.isEmpty()) {
                this.toggleFavorite(text);
            }
        }).bounds(this.contentX + this.contentWidth - 84, INPUT_Y, 20, ROW_H).build());
        this.setInitialFocus(this.input);
        this.refreshResults(initial);

        this.addButton = Button.builder(Component.literal(Tr.get("添加")), button -> {
            if (this.selectedResults.isEmpty()) {
                this.confirm();
            } else {
                this.addSelected();
            }
        }).bounds(this.contentX + this.contentWidth - 58, INPUT_Y, 58, ROW_H).build();
        this.addRenderableWidget(this.addButton);
    }

    private void buildListsTab() {
        int third = (this.contentWidth - 12) / 3;
        this.addRenderableWidget(Button.builder(Component.literal(listLabel(Tr.get("方块列表"), this.config.blocks.size(), TAB_BLOCKS)),
                button -> {
                    this.listKind = TAB_BLOCKS;
                    this.listScroll = 0;
                    this.selectedListIds.clear();
                    this.rebuildPending = true;
                }).bounds(this.contentX, 44, third, ROW_H).build());
        this.addRenderableWidget(Button.builder(Component.literal(listLabel(Tr.get("生物列表"), this.config.entities.size(), TAB_ENTITIES)),
                button -> {
                    this.listKind = TAB_ENTITIES;
                    this.listScroll = 0;
                    this.selectedListIds.clear();
                    this.rebuildPending = true;
                }).bounds(this.contentX + third + 6, 44, third, ROW_H).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("预设…")), button -> this.openPresets())
                .bounds(this.contentX + (third + 6) * 2, 44, third, ROW_H).build());
    }

    private String listLabel(String name, int count, int kind) {
        String prefix = this.listKind == kind ? "▌" : "";
        return prefix + name + " " + count;
    }

    /** Removes a query from both the favourites and the history list. */
    private void removeSuggestion(String text) {
        this.config.favorites.remove(text);
        this.config.searchHistory.remove(text);
        this.dirty = true;
        this.rebuildPending = true;
    }
    private void toggleFavorite(String text) {
        if (!this.config.favorites.remove(text)) {
            this.config.favorites.add(0, text);
            while (this.config.favorites.size() > 24) {
                this.config.favorites.remove(this.config.favorites.size() - 1);
            }
        }
        this.dirty = true;
        this.rebuildPending = true;
    }

    private void recordHistory(String text) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            return;
        }
        this.config.searchHistory.remove(value);
        this.config.searchHistory.add(0, value);
        while (this.config.searchHistory.size() > 20) {
            this.config.searchHistory.remove(this.config.searchHistory.size() - 1);
        }
        this.dirty = true;
    }

    /** Favourites first, then recent queries, without duplicates. */
    private List<String> suggestions() {
        List<String> out = new ArrayList<>();
        for (String text : this.config.favorites) {
            if (!out.contains(text)) {
                out.add(text);
            }
        }
        for (String text : this.config.searchHistory) {
            if (!out.contains(text)) {
                out.add(text);
            }
        }
        return out.subList(0, Math.min(10, out.size()));
    }
    private void openStructures() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new StructureScreen(this));
        }
    }

    private void openBiomes() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new BiomeScreen(this));
        }
    }

    private void openPresets() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new PresetScreen(this));
        }
    }

    /** Saves the checked entries (or both full tracking lists when nothing is checked) as a new preset. */
    private void openPresetFromList() {
        if (this.minecraft == null) {
            return;
        }
        List<String> blocks = new ArrayList<>();
        List<String> entities = new ArrayList<>();
        if (this.selectedListIds.isEmpty()) {
            for (BlockFinderConfig.TargetEntry entry : this.config.blocks) {
                blocks.add(entry.id);
            }
            for (BlockFinderConfig.TargetEntry entry : this.config.entities) {
                entities.add(entry.id);
            }
        } else {
            for (BlockFinderConfig.TargetEntry entry : this.listForKind()) {
                if (!this.selectedListIds.contains(entry.id)) {
                    continue;
                }
                if (this.listKind == TAB_BLOCKS) {
                    blocks.add(entry.id);
                } else {
                    entities.add(entry.id);
                }
            }
        }
        this.minecraft.setScreen(PresetEditScreen.create(this, blocks, entities));
    }

    private void openBlockOverview() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new BlockOverviewScreen(this));
        }
    }

    private void openWaypoints() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new WaypointScreen(this));
        }
    }

    private void openSettings() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new SettingsScreen(this));
        }
    }

    /** "@create stone" restricts the search to one namespace. */
    private static String queryNamespace(String text) {
        if (text == null) {
            return null;
        }
        for (String token : text.trim().split("\\s+")) {
            if (token.startsWith("@") && token.length() > 1) {
                return token.substring(1).toLowerCase(java.util.Locale.ROOT);
            }
        }
        return null;
    }

    private static String stripNamespace(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (String token : text.trim().split("\\s+")) {
            if (token.startsWith("@") && token.length() > 1) {
                continue;
            }
            if (!builder.isEmpty()) {
                builder.append(' ');
            }
            builder.append(token);
        }
        return builder.toString();
    }
    /** Typing is debounced so a big index is not re-scored on every keystroke. */
    private void scheduleQuery(String text) {
        this.pendingQuery = text;
        this.pendingQueryAt = System.currentTimeMillis() + 120L;
    }

    /** Applies a pending debounced query immediately (used by Enter). */
    private void flushQuery() {
        if (this.pendingQuery != null) {
            String text = this.pendingQuery;
            this.pendingQuery = null;
            this.refreshResults(text);
        }
    }

    private void refreshResults(String text) {
        if (text == null || text.isBlank()) {
            this.results = List.of();
            this.resultTotal = 0;
            return;
        }
        boolean blocks = this.tab == TAB_BLOCKS;
        String namespace = queryNamespace(text);
        String query = stripNamespace(text);
        if (query.isBlank()) {
            this.results = List.of();
            this.resultTotal = 0;
            return;
        }
        this.results = SearchIndex.search(blocks, query, 200, namespace);
        this.resultTotal = SearchIndex.count(blocks, query, namespace);
    }
    private void confirm() {
        if (this.input == null) {
            return;
        }
        this.flushQuery();
        String text = this.input.getValue().trim();
        if (!this.results.isEmpty() && this.resultIndex >= 0 && this.resultIndex < this.results.size()
                && !text.startsWith("#") && !text.equals("*")) {
            this.choose(this.results.get(this.resultIndex));
            return;
        }
        this.addRaw(text);
    }

    private void addRaw(String text) {
        if (text.isEmpty()) {
            return;
        }
        String error = this.tab == TAB_BLOCKS ? BlockFilter.parse(text).getError() : EntityFilter.parse(text).getError();
        if (error != null) {
            this.status(error);
            return;
        }
        this.addTarget(text);
    }

    private void choose(SearchIndex.Entry entry) {
        this.addTarget(entry.id);
    }

    private enum AddResult {
        ADDED,
        REPLACED,
        DUPLICATE
    }

    private AddResult addEntry(String id, boolean allowEdit) {
        List<BlockFinderConfig.TargetEntry> list = this.currentList();
        if (allowEdit && this.editingKind == this.tab && this.editingIndex >= 0 && this.editingIndex < list.size()) {
            list.get(this.editingIndex).id = id;
            list.get(this.editingIndex).enabled = true;
            this.editingKind = -1;
            this.editingIndex = -1;
            return AddResult.REPLACED;
        }
        for (BlockFinderConfig.TargetEntry entry : list) {
            if (entry.id.equalsIgnoreCase(id)) {
                return AddResult.DUPLICATE;
            }
        }
        list.add(new BlockFinderConfig.TargetEntry(id));
        return AddResult.ADDED;
    }

    private void addTarget(String id) {
        AddResult result = addEntry(id, true);
        if (result == AddResult.DUPLICATE) {
            this.status(Tr.get("列表里已经有了"));
            return;
        }
        this.status(result == AddResult.REPLACED ? Tr.get("已修改为 ") + id : Tr.get("已添加 ") + id);
        if (this.input != null) {
            this.recordHistory(this.input.getValue());
        }
        this.finishAdd();
    }

    /** Adds every ticked result in one go. */
    private void addSelected() {
        if (this.selectedResults.isEmpty()) {
            return;
        }
        int added = 0;
        int skipped = 0;
        for (String id : new ArrayList<>(this.selectedResults)) {
            if (this.addEntry(id, false) == AddResult.DUPLICATE) {
                skipped++;
            } else {
                added++;
            }
        }
        this.selectedResults.clear();
        // Keep the query and the results visible so another batch can be picked right away.
        this.refreshPending = true;
        this.dirty = true;
        this.rebuildPending = true;
        this.status(Tr.get("已添加 ") + added + Tr.get(" 个") + (skipped > 0 ? Tr.get("，跳过重复 ") + skipped + Tr.get(" 个") : ""));
    }

    private void finishAdd() {
        if (this.input != null) {
            this.input.setValue("");
        }
        this.results = List.of();
        this.resultTotal = 0;
        this.resultScroll = 0;
        this.resultIndex = 0;
        this.refreshPending = true;
        this.dirty = true;
        this.rebuildPending = true;
    }

    private java.util.List<BlockFinderConfig.TargetEntry> listForKind() {
        return this.listKind == TAB_BLOCKS ? this.config.blocks : this.config.entities;
    }

    private void toggleListSelection(String id) {
        if (!this.selectedListIds.remove(id)) {
            this.selectedListIds.add(id);
        }
    }

    private void toggleSelectAll() {
        java.util.List<BlockFinderConfig.TargetEntry> list = this.listForKind();
        if (!list.isEmpty() && this.selectedListIds.size() >= list.size()) {
            this.selectedListIds.clear();
        } else {
            this.selectedListIds.clear();
            for (BlockFinderConfig.TargetEntry entry : list) {
                this.selectedListIds.add(entry.id);
            }
        }
    }

    private void deleteSelectedListEntries() {
        java.util.List<BlockFinderConfig.TargetEntry> list = this.listForKind();
        int before = list.size();
        list.removeIf(entry -> this.selectedListIds.contains(entry.id));
        int removed = before - list.size();
        this.selectedListIds.clear();
        this.refreshPending = true;
        this.dirty = true;
        this.rebuildPending = true;
        this.status(Tr.get("已删除 ") + removed + Tr.get(" 个目标"));
    }
    private void toggleSelection(String id) {
        if (!this.selectedResults.remove(id)) {
            this.selectedResults.add(id);
        }
    }

    private void startEdit(int kind, int index) {
        List<BlockFinderConfig.TargetEntry> list = kind == TAB_BLOCKS ? this.config.blocks : this.config.entities;
        if (index < 0 || index >= list.size()) {
            return;
        }
        this.editingKind = kind;
        this.editingIndex = index;
        this.listKind = kind;
        this.tab = kind;
        this.pendingInput = list.get(index).id;
        this.rebuildPending = true;
    }

    private void cancelEdit() {
        this.editingKind = -1;
        this.editingIndex = -1;
        this.pendingInput = "";
        this.rebuildPending = true;
    }

    private void status(String message) {
        this.statusMessage = message;
        this.statusUntil = System.currentTimeMillis() + 3000L;
    }

    // ------------------------------------------------------------------- render

    private void renderTabRail(GuiGraphics graphics, int mouseX, int mouseY) {
        String[] names = {Tr.get("方块"), Tr.get("生物"), Tr.get("列表"), Tr.get("设置")};
        int[] tabs = {TAB_BLOCKS, TAB_ENTITIES, TAB_LISTS, TAB_SETTINGS};
        int y = 56;
        for (int i = 0; i < names.length; i++) {
            boolean active = this.tab == tabs[i];
            boolean hovered = mouseX < 100 && mouseY >= y && mouseY < y + 22;
            if (active) {
                graphics.fill(4, y, 100, y + 22, 0xFF1A2430);
                graphics.fill(0, y, 3, y + 22, UiTheme.ACCENT);
            } else if (hovered) {
                graphics.fill(4, y, 100, y + 22, 0xFF141A24);
            }
            graphics.drawString(this.font, names[i], 14, y + 7, active ? UiTheme.TEXT : 0xFFB9C4D0, false);
            y += 26;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        if (!this.hideTabs) {
            graphics.fill(0, 0, 104, this.height, 0xFF0B0F14);
            graphics.fill(102, 0, 104, this.height, 0xFF1E2A36);
            graphics.fill(0, 0, 104, 2, UiTheme.ACCENT);
            graphics.drawString(this.font, Tr.get("搜索"), 12, 16, UiTheme.TEXT, false);
            graphics.drawString(this.font, "BLOCK / ENTITY", 12, 30, 0xFF3A4654, false);
            this.renderTabRail(graphics, mouseX, mouseY);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        this.hoverId = null;
        this.renderHint(graphics);
        if (this.tab == TAB_LISTS) {
            this.renderLists(graphics, mouseX, mouseY);
        } else {
            this.renderSearch(graphics, mouseX, mouseY);
        }
        if (this.hoverId != null) {
            this.renderPreview(graphics, mouseX, mouseY);
        }
    }

    private void renderHint(GuiGraphics graphics) {
        if (System.currentTimeMillis() < this.statusUntil && !this.statusMessage.isEmpty()) {
            graphics.drawString(this.font, this.statusMessage, this.contentX, 30, 0xFFFFDD66, false);
            return;
        }
        String hint;
        if (this.editingKind >= 0) {
            hint = Tr.get("修改中：选一个新目标或在输入框里改 ID，然后按「添加」保存（可取消）");
        } else if (this.tab == TAB_SETTINGS) {
            hint = Tr.get("改动立即生效；「仅最近 N 个」配合编号就是挖矿路线");
        } else if (this.tab == TAB_LISTS) {
            hint = Tr.get("点「开/关」暂停查找，点「改」修改，点「x」删除");
        } else {
            hint = this.tab == TAB_BLOCKS
                    ? Tr.get("输入方块名称或 ID（支持中文名），↑↓ 选择，回车添加")
                    : Tr.get("输入生物名称或 ID，* 表示全部生物，↑↓ 选择，回车添加");
        }
        graphics.drawString(this.font, this.font.plainSubstrByWidth(hint, this.contentWidth), this.contentX, 30,
                0xFF9E9E9E, false);
    }

    private static java.util.List<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>> blockTagCache;

    /** All block tags, sorted; tags are static for a session so this is cached. */
    private static java.util.List<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>> blockTags() {
        if (blockTagCache == null) {
            java.util.List<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>> list =
                    new java.util.ArrayList<>();
            net.minecraft.core.registries.BuiltInRegistries.BLOCK.getTags()
                    .forEach(pair -> list.add(pair.getFirst()));
            list.sort(java.util.Comparator.comparing(tag -> tag.location().toString()));
            blockTagCache = list;
        }
        return blockTagCache;
    }

    private java.util.List<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>> matchingTags(String prefix) {
        java.util.List<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>> out = new java.util.ArrayList<>();
        String needle = prefix == null ? "" : prefix.trim().toLowerCase(java.util.Locale.ROOT);
        for (net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> tag : blockTags()) {
            String id = tag.location().toString();
            if (needle.isEmpty() || id.contains(needle)) {
                out.add(tag);
            }
            if (out.size() >= 12) {
                break;
            }
        }
        return out;
    }

    private void renderTagSuggestions(GuiGraphics graphics, String prefix, int mouseX, int mouseY) {
        java.util.List<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>> tags = this.matchingTags(prefix);
        graphics.fill(this.contentX, PANEL_TOP, this.contentX + this.contentWidth, this.panelBottom, 0x44000000);
        graphics.drawString(this.font, Tr.get("标签匹配 ") + tags.size() + Tr.get(" 个（点一行填入，再按「添加」）"),
                this.contentX + 4, PANEL_TOP + 4, 0xFFB9D9C4, false);
        int y = PANEL_TOP + 18;
        for (int i = 0; i < tags.size(); i++) {
            net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> tag = tags.get(i);
            String id = "#" + tag.location();
            boolean hovered = mouseX >= this.contentX && mouseX < this.contentX + this.contentWidth
                    && mouseY >= y && mouseY < y + 17;
            if (hovered) {
                graphics.fill(this.contentX, y, this.contentX + this.contentWidth, y + 16, 0x33FFFFFF);
            }
            graphics.drawString(this.font, id, this.contentX + 6, y + 4, 0xFFFFFFFF, false);
            int count = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getTag(tag)
                    .map(set -> set.size()).orElse(0);
            String right = count + Tr.get(" 个方块");
            graphics.drawString(this.font, right,
                    this.contentX + this.contentWidth - 6 - this.font.width(right), y + 4, 0xFF8FE3B0, false);
            y += 17;
        }
        if (tags.isEmpty()) {
            graphics.drawString(this.font, Tr.get("没有匹配的标签"), this.contentX + 6, PANEL_TOP + 24, 0xFF888888, false);
        }
    }
    private void renderSearch(GuiGraphics graphics, int mouseX, int mouseY) {
        boolean blocks = this.tab == TAB_BLOCKS;
        String rawQuery = this.input == null ? "" : this.input.getValue().trim();
        if (blocks && rawQuery.startsWith("#")) {
            this.renderTagSuggestions(graphics, rawQuery.substring(1), mouseX, mouseY);
            return;
        }
        if (this.addButton != null) {
            String buttonLabel = this.selectedResults.isEmpty() ? Tr.get("添加") : Tr.get("加所选") + this.selectedResults.size();
            if (!buttonLabel.equals(this.addButton.getMessage().getString())) {
                this.addButton.setMessage(Component.literal(buttonLabel));
            }
        }
        if (this.input == null || this.input.getValue().isBlank()) {
            int added = this.currentList().size();
            graphics.fill(this.contentX, PANEL_TOP, this.contentX + this.contentWidth, this.panelBottom, 0x33000000);
            graphics.drawCenteredString(this.font, Tr.get("已添加 ") + added + Tr.get(" 个目标，输入关键词开始搜索"),
                    this.contentX + this.contentWidth / 2, PANEL_TOP + 14, 0xFFAAAAAA);
            List<String> suggestions = this.suggestions();
            if (suggestions.isEmpty()) {
                graphics.drawCenteredString(this.font, Tr.get("结果会显示在这里，选一个即可加入列表"),
                        this.contentX + this.contentWidth / 2, PANEL_TOP + 28, 0xFF777777);
            } else {
                graphics.drawString(this.font, Tr.get("★ 收藏 / 最近使用"), this.contentX + 6, PANEL_TOP + 44,
                        0xFFB9D9C4, false);
                int rowY = PANEL_TOP + 58;
                for (int i = 0; i < suggestions.size(); i++) {
                    String text = suggestions.get(i);
                    boolean favorite = this.config.favorites.contains(text);
                    boolean hovered = mouseX >= this.contentX && mouseX < this.contentX + this.contentWidth
                            && mouseY >= rowY && mouseY < rowY + 16;
                    if (hovered) {
                        graphics.fill(this.contentX, rowY, this.contentX + this.contentWidth, rowY + 15, 0x33FFFFFF);
                    }
                    graphics.drawString(this.font, (favorite ? "★ " : "· ") + text, this.contentX + 8, rowY + 4,
                            favorite ? 0xFFFFE08A : 0xFFCCCCCC, false);
                    graphics.drawString(this.font, "×", this.contentX + this.contentWidth - 14, rowY + 4, 0xFFFF8A8A, false);
                    rowY += 16;
                }
            }
            return;
        }

        graphics.fill(this.contentX, PANEL_TOP, this.contentX + this.contentWidth, this.panelBottom, 0x44000000);

        int total = Math.max(this.resultTotal, this.results.size());
        int shownFrom = Math.min(total, this.resultScroll + 1);
        int shownTo = Math.min(total, this.resultScroll + this.resultRows);
        String header = total == 0 ? Tr.get("没有匹配的目标") : (Tr.get("共 ") + total + Tr.get(" 个    ") + shownFrom + "-" + shownTo);
        graphics.drawString(this.font, header, this.contentX + 4, PANEL_TOP + 4, 0xFFB9D9C4, false);

        if (this.results.isEmpty()) {
            return;
        }

        int top = PANEL_TOP + 16;
        int visible = Math.min(this.resultRows, this.results.size() - this.resultScroll);
        for (int i = 0; i < visible; i++) {
            int index = this.resultScroll + i;
            SearchIndex.Entry entry = this.results.get(index);
            int y = top + i * RESULT_ROW;
            boolean hovered = mouseX >= this.contentX && mouseX < this.contentX + this.contentWidth
                    && mouseY >= y && mouseY < y + RESULT_ROW;
            if (hovered) {
                this.hoverId = entry.id;
                this.hoverBlocks = blocks;
            }
            if (index == this.resultIndex) {
                graphics.fill(this.contentX + 2, y, this.contentX + this.contentWidth - 2, y + RESULT_ROW - 1, 0xFF2E5E46);
            } else if (hovered) {
                graphics.fill(this.contentX + 2, y, this.contentX + this.contentWidth - 2, y + RESULT_ROW - 1, 0x33FFFFFF);
            }
            boolean checked = this.selectedResults.contains(entry.id);
            int checkX = this.contentX + 4;
            graphics.fill(checkX, y + 4, checkX + 10, y + 14, checked ? 0xFF3E8E6B : 0xFF2A2A2A);
            if (checked) {
                graphics.drawString(this.font, "v", checkX + 2, y + 5, 0xFFFFFFFF, false);
            }

            this.renderIcon(graphics, blocks, entry, this.contentX + 20, y, hovered);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(entry.name, this.contentWidth - 84),
                    this.contentX + 38, y + 4, 0xFFFFFFFF, false);
            String id = entry.id;
            int idWidth = this.font.width(id);
            if (38 + this.font.width(entry.name) + 8 + idWidth < this.contentWidth - 44) {
                graphics.drawString(this.font, id, this.contentX + 38 + this.font.width(entry.name) + 8, y + 4,
                        0xFF8FBFA0, false);
            }
            int buttonRight = this.contentX + this.contentWidth - 4;
            graphics.fill(buttonRight - 30, y + 2, buttonRight, y + RESULT_ROW - 3, 0xFF2F4A6B);
            graphics.drawCenteredString(this.font, Tr.get("查"), buttonRight - 15, y + 4, 0xFFE6F0FF);
        }
    }

    private void renderIcon(GuiGraphics graphics, boolean blocks, SearchIndex.Entry entry, int x, int y,
                            boolean hovered) {
        if (blocks) {
            if (!entry.icon().isEmpty()) {
                graphics.renderItem(entry.icon(), x, y);
            } else {
                graphics.fill(x + 1, y + 1, x + 16, y + 16, 0xFF000000 | (Math.abs(entry.id.hashCode()) & 0x5F5F5F));
            }
        } else {
            // Rendering a full entity model every frame for every row is expensive, so only the
            // hovered row gets the model; the rest use the (cheap) spawn egg.
            graphics.enableScissor(x, y, x + 17, y + 17);
            if (hovered) {
                EntityPreview.render(graphics, entry.id, x - 1, y, 17);
            } else {
                EntityPreview.renderEgg(graphics, entry.id, x - 1, y, 16);
            }
            graphics.disableScissor();
        }
    }

    private void renderLists(GuiGraphics graphics, int mouseX, int mouseY) {
        List<BlockFinderConfig.TargetEntry> list = this.listKind == TAB_BLOCKS ? this.config.blocks : this.config.entities;
        Map<String, Integer> counts = this.listKind == TAB_BLOCKS
                ? SearchManager.INSTANCE.getCounts() : EntitySearchManager.INSTANCE.getCounts();
        int total = this.listKind == TAB_BLOCKS
                ? SearchManager.INSTANCE.getTotalFound() : EntitySearchManager.INSTANCE.getTotalFound();

        int top = 70;
        int bottom = this.panelBottom;
        graphics.fill(this.contentX, top - 2, this.contentX + this.contentWidth, bottom, 0x33000000);

        if (list.isEmpty()) {
            graphics.drawCenteredString(this.font, Tr.get("这个列表还是空的，去上面的搜索页签添加"),
                    this.contentX + this.contentWidth / 2, top + 14, 0xFF888888);
            return;
        }

        int rows = Math.max(1, (bottom - top) / ROW_H);
        int maxScroll = Math.max(0, list.size() - rows);
        this.listScroll = Mth.clamp(this.listScroll, 0, maxScroll);

        for (int i = 0; i < rows; i++) {
            int index = this.listScroll + i;
            if (index >= list.size()) {
                break;
            }
            this.renderListRow(graphics, list.get(index), index, top + i * ROW_H,
                    counts.getOrDefault(list.get(index).id, 0), mouseX, mouseY);
        }

        // The list header would sit on top of the tab buttons, so the counters live in the footer hint.
        if (maxScroll > 0) {
            graphics.drawString(this.font, (this.listScroll + 1) + "-" + Math.min(list.size(), this.listScroll + rows)
                    + "/" + list.size(), this.contentX, this.height - 40, 0xFF777777, false);
        }
        if (total > 0) {
            graphics.drawString(this.font, Tr.get("命中 ×") + total, this.contentX + this.contentWidth - 60,
                    this.height - 40, 0xFF8FE3B0, false);
        }
    }

    private void renderListRow(GuiGraphics graphics, BlockFinderConfig.TargetEntry entry, int index,
                               int y, int count, int mouseX, int mouseY) {
        int x = this.contentX;
        int w = this.contentWidth;
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + ROW_H;
        if (hovered) {
            this.hoverId = entry.id;
            this.hoverBlocks = this.listKind == TAB_BLOCKS;
        }
        graphics.fill(x, y, x + w, y + ROW_H - 1, hovered ? 0x33FFFFFF : 0x22000000);

        boolean checked = this.selectedListIds.contains(entry.id);
        graphics.fill(x + 3, y + 5, x + 13, y + 15, checked ? 0xFF3E8E6B : 0xFF2A2A2A);
        if (checked) {
            graphics.drawString(this.font, "v", x + 5, y + 6, 0xFFFFFFFF, false);
        }

        if (this.listKind == TAB_BLOCKS) {
            var icon = this.blockIcon(entry.id);
            if (!icon.isEmpty()) {
                graphics.renderItem(icon, x + 17, y + 2);
            } else {
                graphics.fill(x + 18, y + 3, x + 32, y + 17, 0xFF000000 | (Math.abs(entry.id.hashCode()) & 0x5F5F5F));
            }
        } else {
            // Clipped: entity models are not pixel art and easily overflow a single row.
            graphics.enableScissor(x + 16, y + 1, x + 34, y + 19);
            EntityPreview.render(graphics, entry.id, x + 16, y, 18);
            graphics.disableScissor();
        }

        int color = entry.enabled ? 0xFFFFFFFF : 0xFF808080;
        graphics.drawString(this.font, this.font.plainSubstrByWidth(entry.id, w - 192),
                x + 37, y + 6, color, false);
        if (count > 0) {
            String countText = "×" + count;
            graphics.drawString(this.font, countText, x + w - 156 - this.font.width(countText), y + 6,
                    entry.enabled ? 0xFF8FE3B0 : 0xFF6A6A6A, false);
        }

        int entryColor = entry.color != 0 ? (entry.color & 0xFFFFFF) : SearchManager.autoColor(index);
        String nLabel = entry.nearestN == 0 ? "N" : "N" + entry.nearestN;
        this.miniButton(graphics, x + w - 182, y + 2, 26, nLabel, entry.nearestN == 0 ? 0xFF3C3C3C : 0xFF6B531F,
                entry.nearestN == 0 ? 0xFFAAAAAA : 0xFFFFE08A);
        this.miniButton(graphics, x + w - 152, y + 2, 26, "", entryColor | 0xFF000000, 0xFFFFFFFF);
        this.miniButton(graphics, x + w - 122, y + 2, 26, entry.rare ? "★" : "☆",
                entry.rare ? 0xFF6B531F : 0xFF3C3C3C, entry.rare ? 0xFFFFE08A : 0xFFAAAAAA);
        this.miniButton(graphics, x + w - 92, y + 2, 26, entry.enabled ? Tr.get("开") : Tr.get("关"),
                entry.enabled ? 0xFF1F5C3A : 0xFF3C3C3C, 0xFFFFFFFF);
        this.miniButton(graphics, x + w - 62, y + 2, 26, Tr.get("改"), 0xFF2F4A6B, 0xFFE6F0FF);
        this.miniButton(graphics, x + w - 32, y + 2, 26, "x", 0xFF6B2F2F, 0xFFFFDADA);
    }

    /** Cycles through the palette for the Tr.get("色") button (0 means automatic). */
    private static int nextNearestN(int current) {
        int[] steps = {0, 1, 3, 5, 10, 20};
        for (int i = 0; i < steps.length; i++) {
            if (steps[i] == current) {
                return steps[(i + 1) % steps.length];
            }
        }
        return 0;
    }

    private static int nextTargetColor(int current) {
        int[] palette = {0, 0x33FF99, 0x4DA6FF, 0xFFD84D, 0xFF6B6B, 0xB86BFF, 0x4DFFFF, 0xFF9D4D};
        for (int i = 0; i < palette.length; i++) {
            if (palette[i] == current) {
                return palette[(i + 1) % palette.length];
            }
        }
        return 0;
    }
    private void miniButton(GuiGraphics graphics, int x, int y, int width, String label, int background, int textColor) {
        graphics.fill(x, y, x + width, y + 16, background);
        graphics.drawCenteredString(this.font, label, x + width / 2, y + 4, textColor);
    }

    /** Hover preview: full entity model or a scaled block, so similar ids are easy to tell apart. */
    private void renderPreview(GuiGraphics graphics, int mouseX, int mouseY) {
        int width = 104;
        int height = 126;
        int x = Mth.clamp(mouseX + 14, 4, this.width - width - 4);
        int y = Mth.clamp(mouseY + 14, 4, this.height - height - 4);
        graphics.fill(x - 2, y - 2, x + width + 2, y + height + 2, 0xF2121212);
        graphics.fill(x - 2, y - 2, x + width + 2, y - 1, 0xFF3B6B52);

        if (this.hoverBlocks) {
            this.renderBlockModel(graphics, this.hoverId, x + 14, y + 8, 76);
        } else {
            float spin = (System.currentTimeMillis() % 12000L) / 12000.0F * 360.0F;
            EntityPreview.renderRotating(graphics, this.hoverId, x + 6, y + 4, 92, spin);
        }

        String name = this.displayName(this.hoverId, this.hoverBlocks);
        graphics.drawString(this.font, this.font.plainSubstrByWidth(name, width - 8),
                x + 4, y + height - 27, 0xFFFFFFFF, false);
        graphics.drawString(this.font, this.font.plainSubstrByWidth(this.hoverId, width - 8),
                x + 4, y + height - 16, 0xFF9E9E9E, false);
    }

    private void renderBlockModel(GuiGraphics graphics, String id, int x, int y, int size) {
        ItemStack icon = this.blockIcon(id);
        if (icon.isEmpty()) {
            graphics.fill(x + 2, y + 2, x + size - 2, y + size - 2, 0xFF3A3A3A);
            return;
        }
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0.0F);
        float scale = size / 16.0F;
        pose.scale(scale, scale, 1.0F);
        graphics.renderItem(icon, 0, 0);
        pose.popPose();
    }

    private String displayName(String id, boolean blocks) {
        if (blocks) {
            if (id.startsWith("#")) {
                ItemStack icon = this.blockIcon(id);
                return icon.isEmpty() ? id : icon.getHoverName().getString();
            }
            ResourceLocation location = ResourceLocation.tryParse(id);
            Block block = location == null ? null : BuiltInRegistries.BLOCK.getOptional(location).orElse(null);
            return block == null ? id : block.getName().getString();
        }
        ResourceLocation location = ResourceLocation.tryParse(id);
        EntityType<?> type = location == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(location).orElse(null);
        return type == null ? id : type.getDescription().getString();
    }

    /** Parsing a block id (especially a tag) is not free, so list icons are cached. */
    private ItemStack blockIcon(String id) {
        ItemStack cached = this.iconCache.get(id);
        if (cached == null) {
            cached = BlockFilter.iconOf(id);
            this.iconCache.put(id, cached);
        }
        return cached;
    }
    // -------------------------------------------------------------- info panel
    // -------------------------------------------------------------- info panel

    private void openInfoForInput() {
        boolean blocks = this.tab == TAB_BLOCKS;
        String typed = this.input == null ? "" : this.input.getValue().trim();
        String id = null;
        if (!typed.isEmpty()) {
            String normalized = typed.indexOf(':') >= 0 ? typed : "minecraft:" + typed;
            if (this.exists(normalized, blocks)) {
                id = normalized;
            }
        }
        if (id == null && this.resultIndex >= 0 && this.resultIndex < this.results.size()) {
            id = this.results.get(this.resultIndex).id;
        }
        if (id == null || id.isBlank()) {
            this.status(Tr.get("先输入完整的 ID，或在结果里选一个"));
            return;
        }
        this.openInfo(id, blocks);
    }

    /** Opens the list of every entity currently loaded; each row leads to its live data sheet. */
    private void openLiveEntity() {
        if (this.minecraft == null) {
            return;
        }
        this.minecraft.setScreen(new InstanceListScreen(this));
    }
    /** Opens the data sheet as its own screen, so it can be scrolled and read in full. */
    private void openInfo(String id, boolean blocks) {
        String title = blocks ? InfoProvider.blockTitle(id) : InfoProvider.entityTitle(id);
        List<InfoProvider.Row> rows = blocks ? InfoProvider.block(id) : InfoProvider.entity(id);
        this.minecraft.setScreen(new InfoScreen(this, title, rows, id));
    }
    private boolean exists(String id, boolean blocks) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) {
            return false;
        }
        return blocks
                ? BuiltInRegistries.BLOCK.getOptional(location).isPresent()
                : BuiltInRegistries.ENTITY_TYPE.getOptional(location).isPresent();
    }

    // -------------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && !this.hideTabs && mouseX < 100 && mouseY >= 56 && mouseY < 56 + 4 * 26) {
            int index = (int) ((mouseY - 56) / 26);
            int[] tabs = {TAB_BLOCKS, TAB_ENTITIES, TAB_LISTS, TAB_SETTINGS};
            if (index >= 0 && index < tabs.length) {
                this.switchTab(tabs[index]);
                return true;
            }
        }
        if (button == 0 && this.tab == TAB_BLOCKS && this.input != null) {
            String raw = this.input.getValue().trim();
            if (raw.startsWith("#")) {
                java.util.List<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>> tags =
                        this.matchingTags(raw.substring(1));
                int top = PANEL_TOP + 18;
                int index = (int) ((mouseY - top) / 17);
                if (mouseX >= this.contentX && mouseX < this.contentX + this.contentWidth
                        && mouseY >= top && index >= 0 && index < tags.size()) {
                    this.input.setValue("#" + tags.get(index).location());
                    return true;
                }
            }
        }
        if (button == 0 && (this.tab == TAB_BLOCKS || this.tab == TAB_ENTITIES)
                && this.input != null && this.input.getValue().isBlank()) {
            List<String> suggestions = this.suggestions();
            int rowY = PANEL_TOP + 58;
            int index = (int) ((mouseY - rowY) / 16);
            if (mouseX >= this.contentX && mouseX < this.contentX + this.contentWidth
                    && mouseY >= rowY && index >= 0 && index < suggestions.size()) {
                String text = suggestions.get(index);
                if (mouseX >= this.contentX + this.contentWidth - 22) {
                    this.removeSuggestion(text);
                    return true;
                }
                this.input.setValue(text);
                this.refreshResults(text);
                return true;
            }
        }
        if (button == 0) {
            if (this.tab != TAB_LISTS && this.tab != TAB_SETTINGS && !this.results.isEmpty()) {
                int top = PANEL_TOP + 16;
                int visible = Math.min(this.resultRows, this.results.size() - this.resultScroll);
                if (mouseX >= this.contentX && mouseX < this.contentX + this.contentWidth
                        && mouseY >= top && mouseY < top + visible * RESULT_ROW) {
                    int row = (int) ((mouseY - top) / RESULT_ROW);
                    int index = this.resultScroll + row;
                    if (index >= 0 && index < this.results.size()) {
                        this.resultIndex = index;
                        if (mouseX < this.contentX + 18) {
                            this.toggleSelection(this.results.get(index).id);
                            return true;
                        }
                        int right = this.contentX + this.contentWidth;
                        if (mouseX >= right - 36 && mouseX < right - 2) {
                            this.openInfo(this.results.get(index).id, this.tab == TAB_BLOCKS);
                            return true;
                        }
                        this.choose(this.results.get(index));
                        return true;
                    }
                }
            }
            if (this.tab == TAB_LISTS) {
                List<BlockFinderConfig.TargetEntry> list = this.listKind == TAB_BLOCKS ? this.config.blocks : this.config.entities;
                int top = 70;
                int rows = Math.max(1, (this.panelBottom - top) / ROW_H);
                if (mouseX >= this.contentX && mouseX < this.contentX + this.contentWidth
                        && mouseY >= top && mouseY < top + rows * ROW_H) {
                    int row = (int) ((mouseY - top) / ROW_H);
                    int index = this.listScroll + row;
                    if (index >= 0 && index < list.size()) {
                        if (mouseX < this.contentX + 16) {
                            this.toggleListSelection(list.get(index).id);
                            return true;
                        }
                        int right = this.contentX + this.contentWidth;
                        if (mouseX >= right - 122 && mouseX < right - 96) {
                            BlockFinderConfig.TargetEntry entry = list.get(index);
                            entry.rare = !entry.rare;
                            this.refreshPending = true;
                            this.dirty = true;
                            return true;
                        }
                        if (mouseX >= right - 182 && mouseX < right - 156) {
                            BlockFinderConfig.TargetEntry entry = list.get(index);
                            entry.nearestN = nextNearestN(entry.nearestN);
                            this.refreshPending = true;
                            this.dirty = true;
                            this.rebuildPending = true;
                            return true;
                        }
                        if (mouseX >= right - 152 && mouseX < right - 126) {
                            BlockFinderConfig.TargetEntry entry = list.get(index);
                            this.minecraft.setScreen(new ColorPickerScreen(this, entry.color & 0xFFFFFF, color -> {
                                entry.color = color;
                                this.refreshPending = true;
                                this.dirty = true;
                                this.rebuildPending = true;
                            }));
                            return true;
                        }
                        if (mouseX >= right - 92 && mouseX < right - 66) {
                            BlockFinderConfig.TargetEntry entry = list.get(index);
                            entry.enabled = !entry.enabled;
                            this.refreshPending = true;
                            this.dirty = true;
                            return true;
                        }
                        if (mouseX >= right - 62 && mouseX < right - 36) {
                            this.startEdit(this.listKind, index);
                            return true;
                        }
                        if (mouseX >= right - 32) {
                            this.selectedListIds.remove(list.get(index).id);
                            list.remove(index);
                            this.refreshPending = true;
                            this.dirty = true;
                            return true;
                        }
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int step = (int) Math.signum(delta);
        if (this.tab == TAB_LISTS) {
            List<BlockFinderConfig.TargetEntry> list = this.listKind == TAB_BLOCKS ? this.config.blocks : this.config.entities;
            int rows = Math.max(1, (this.panelBottom - 70) / ROW_H);
            int maxScroll = Math.max(0, list.size() - rows);
            this.listScroll = Mth.clamp(this.listScroll - step, 0, maxScroll);
            return true;
        }
        if (!this.results.isEmpty() && mouseY >= PANEL_TOP && mouseY <= this.panelBottom) {
            int maxScroll = Math.max(0, this.results.size() - this.resultRows);
            this.resultScroll = Mth.clamp(this.resultScroll - step, 0, maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.tab != TAB_LISTS && this.input != null && this.input.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_DOWN) {
                this.moveResult(1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_UP) {
                this.moveResult(-1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_PAGE_DOWN) {
                this.moveResult(this.resultRows);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_PAGE_UP) {
                this.moveResult(-this.resultRows);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                this.confirm();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_TAB && !this.results.isEmpty()) {
                String id = this.results.get(this.resultIndex).id;
                this.input.setValue(id);
                this.input.setCursorPosition(id.length());
                this.refreshResults(id);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE && this.editingKind >= 0) {
                this.cancelEdit();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void moveResult(int delta) {
        if (this.results.isEmpty()) {
            return;
        }
        this.resultIndex = Mth.clamp(this.resultIndex + delta, 0, this.results.size() - 1);
        if (this.resultIndex < this.resultScroll) {
            this.resultScroll = this.resultIndex;
        } else if (this.resultIndex >= this.resultScroll + this.resultRows) {
            this.resultScroll = this.resultIndex - this.resultRows + 1;
        }
    }

    @Override
    public void tick() {
        if (this.rebuildPending) {
            this.rebuildPending = false;
            this.rebuildWidgets();
        }
        if (this.refreshPending) {
            this.refreshPending = false;
            ClientEvents.reloadTargets();
        }
        if (this.pendingQuery != null && System.currentTimeMillis() >= this.pendingQueryAt) {
            this.pendingQuery = null;
            this.refreshResults(this.input == null ? "" : this.input.getValue());
        }
        if (this.dirty) {
            this.dirty = false;
            this.config.save();
        }
    }

    @Override
    public void onClose() {
        this.config.save();
        ClientEvents.reloadTargets();
        if (this.hideTabs && this.returnTo != null && this.minecraft != null) {
            this.minecraft.setScreen(this.returnTo);
            return;
        }
        super.onClose();
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
        // No vanilla blur: the world stays readable so highlights can be watched while tuning.
        UiTheme.background(graphics, this.width, this.height);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Tiny indirection so the screen never touches a null config during static init. */
    private static final class BlockFinderConfigHolder {
        static BlockFinderConfig get() {
            return com.blockfinder.BlockFinder.CONFIG;
        }
    }
}
