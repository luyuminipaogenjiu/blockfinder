package com.blockfinder.client.gui;

import com.blockfinder.search.Pinyin;
import com.blockfinder.util.TextMatch;
import com.blockfinder.util.Tr;

import com.blockfinder.BlockFinder;
import com.blockfinder.BlockFinderConfig;
import com.blockfinder.client.ClientEvents;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/** Dedicated settings screen: grouped, searchable, scrollable, with per-section reset. */
public class SettingsScreen extends Screen {
    private static final int SETTING_ROW_H = 18;
    private static final int SETTING_PITCH = 20;
    private static final int[] COLORS = {0x33FF99, 0xFF4D4D, 0x4DA6FF, 0xFFD84D, 0xB86BFF, 0x4DFFFF, 0xFFFFFF};
    private static final String[] COLOR_NAMES = {Tr.get("绿"), Tr.get("红"), Tr.get("蓝"), Tr.get("黄"), Tr.get("紫"), Tr.get("青"), Tr.get("白")};
    private final Screen parent;
    private final BlockFinderConfig config = BlockFinder.CONFIG;
    private int contentX;
    private int contentWidth;
    private int panelBottom;
    private boolean dirty;
    private boolean refreshPending;
    private boolean rescanScheduled;
    private long rescanAt;
    private boolean rebuildPending;
    private int settingsScroll;
    private boolean draggingSettingsBar;
    private long resetConfirmUntil;
    private NumberField lastFocusedField;
    private final java.util.List<NumberField> numberFields = new java.util.ArrayList<>();
    private final java.util.List<Hint> hints = new java.util.ArrayList<>();
    private final java.util.List<String> settingHeaderText = new java.util.ArrayList<>();
    private final java.util.List<Integer> settingHeaderY = new java.util.ArrayList<>();
    private final java.util.List<SettingSection> settingSections = new java.util.ArrayList<>();
    private int settingRow;
    private int settingCol;
    private int settingsRows;
    private int settingsVisibleItems;
    private String settingsQuery = "";
    @javax.annotation.Nullable
    private EditBox settingsSearchField;

    private static final class SettingSection {
        final String title;
        final java.util.List<Runnable> resets = new java.util.ArrayList<>();
        boolean used;

        SettingSection(String title) {
            this.title = title;
        }
    }
    private int settingsTop() {
        return 70;
    }

    private int settingsColumns() {
        return this.contentWidth < 330 ? 1 : 2;
    }

    private int settingsColWidth() {
        int columns = this.settingsColumns();
        return (this.contentWidth - 6 * (columns - 1)) / columns;
    }

    private int settingsSlotY() {
        return this.settingsTop() + this.settingRow * SETTING_PITCH;
    }

    private int settingsSlotX() {
        return this.settingCol % this.settingsColumns() == 0
                ? this.contentX : this.contentX + this.settingsColWidth() + 6;
    }

    private boolean settingsVisible(int y) {
        return y + SETTING_ROW_H >= this.settingsTop() - 4 && y <= this.panelBottom - 4;
    }

    private int settingsMaxScroll() {
        int contentHeight = Math.max(0, this.settingsRows) * SETTING_PITCH;
        int viewHeight = Math.max(1, this.panelBottom - this.settingsTop());
        return Math.max(0, contentHeight - viewHeight + SETTING_ROW_H);
    }

    private boolean settingsMatches(String label, String hint) {
        if (this.settingsQuery.isBlank()) {
            return true;
        }
        String needle = this.settingsQuery.trim().toLowerCase(java.util.Locale.ROOT);
        return label.toLowerCase(java.util.Locale.ROOT).contains(needle)
                || hint.toLowerCase(java.util.Locale.ROOT).contains(needle);
    }

    private void settingsAdvance() {
        if (++this.settingCol >= this.settingsColumns()) {
            this.settingCol = 0;
            this.settingRow++;
        }
    }

    private void settingsHeader(String text) {
        if (!this.settingsQuery.isBlank()) {
            return;
        }
        if (this.settingCol != 0) {
            this.settingCol = 0;
            this.settingRow++;
        }
        SettingSection section = new SettingSection(text);
        this.settingSections.add(section);
        int y = this.settingsSlotY();
        this.settingHeaderText.add(text);
        this.settingHeaderY.add(this.settingRow);
        int buttonWidth = 62;
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("重置本节")), button -> this.resetSection(section))
                .bounds(this.contentX + this.contentWidth - buttonWidth, y + 2, buttonWidth, SETTING_ROW_H - 2)
                .build());
        this.settingRow++;
    }

    private void resetSection(SettingSection section) {
        for (Runnable reset : section.resets) {
            reset.run();
        }
        this.dirty = true;
        this.refreshPending = true;
        this.settingsScroll = 0;
        this.rebuildPending = true;
    }

    private void registerReset(Runnable reset) {
        if (!this.settingSections.isEmpty()) {
            SettingSection section = this.settingSections.get(this.settingSections.size() - 1);
            section.resets.add(reset);
            section.used = true;
        }
    }

    private void addSettingToggle(String label, java.util.function.BooleanSupplier getter,
                                  java.util.function.Consumer<Boolean> setter, String hint) {
        if (!this.settingsMatches(label, hint)) {
            this.settingsAdvance();
            return;
        }
        this.settingsVisibleItems++;
        this.registerReset(() -> setter.accept(!getter.getAsBoolean()));
        int y = this.settingsSlotY();
        this.addRenderableWidget(this.toggle(this.settingsSlotX(), y, this.settingsColWidth(), label, getter, setter, hint));
        this.settingsAdvance();
    }

    private void addSettingSlider(double min, double max, double step, double value, boolean decimals,
                                  String label, java.util.function.DoubleConsumer setter, String hint,
                                  double defaultValue) {
        if (!this.settingsMatches(label, hint)) {
            this.settingsAdvance();
            return;
        }
        this.settingsVisibleItems++;
        this.registerReset(() -> setter.accept(defaultValue));
        int y = this.settingsSlotY();
        this.addNumberSlider(this.settingsSlotX(), y, this.settingsColWidth(), min, max, step, value,
                decimals, label, setter, hint);
        this.settingsAdvance();
    }

    private void addSettingWidget(java.util.function.BiFunction<Integer, Integer, Button> factory, String hint,
                                  Runnable reset) {
        if (!this.settingsMatches(hint, hint)) {
            this.settingsAdvance();
            return;
        }
        this.settingsVisibleItems++;
        this.registerReset(reset);
        int y = this.settingsSlotY();
        int x = this.settingsSlotX();
        this.addRenderableWidget(factory.apply(x, y));
        this.addHint(x, y, this.settingsColWidth(), SETTING_ROW_H, hint);
        this.settingsAdvance();
    }

    private void renderSettingsHeaders(GuiGraphics graphics) {
        for (int i = 0; i < this.settingHeaderText.size(); i++) {
            int y = this.settingsTop() - this.settingsScroll + this.settingHeaderY.get(i) * SETTING_PITCH;
            graphics.drawString(this.font, this.settingHeaderText.get(i), this.contentX,
                    y + 6, 0xFFB9D9C4, false);
        }
        if (!this.settingsQuery.isBlank() && this.settingsVisibleItems == 0) {
            graphics.drawCenteredString(this.font, Tr.get("没有匹配的设置项"), this.contentX + this.contentWidth / 2,
                    this.settingsTop() + 20, 0xFF888888);
        }
    }

    private boolean hasTarget(String alias) {
        for (BlockFinderConfig.TargetEntry entry : this.config.blocks) {
            if (entry.id.equalsIgnoreCase(alias)) {
                return true;
            }
        }
        return false;
    }

    private void setAliasTarget(String alias, boolean on) {
        this.config.blocks.removeIf(entry -> entry.id.equalsIgnoreCase(alias));
        if (on) {
            this.config.blocks.add(new BlockFinderConfig.TargetEntry(alias));
        }
        this.refreshPending = true;
        this.dirty = true;
        this.rebuildPending = true;
    }

    /** One scrolling page, grouped under section headers, with a search filter. */
    private void buildSettings() {
        BlockFinderConfig cfg = this.config;
        this.numberFields.clear();
        this.hints.clear();
        this.settingHeaderText.clear();
        this.settingHeaderY.clear();
        this.settingSections.clear();
        this.settingRow = 0;
        this.settingCol = 0;
        this.settingsVisibleItems = 0;
        this.settingsScroll = Mth.clamp(this.settingsScroll, 0, this.settingsMaxScroll());

        if (this.settingsSearchField == null) {
            this.settingsSearchField = new EditBox(this.font, this.contentX, 48, this.contentWidth, 16,
                    Component.literal(Tr.get("搜索设置")));
            this.settingsSearchField.setMaxLength(40);
            this.settingsSearchField.setHint(Component.literal(Tr.get("搜索设置项")));
            this.settingsSearchField.setResponder(text -> {
                this.settingsQuery = text;
                this.settingsScroll = 0;
                this.rebuildPending = true;
            });
        }
        this.addRenderableWidget(this.settingsSearchField);

        this.settingsHeader(Tr.get("显示"));
        this.addSettingToggle(Tr.get("线框穿透"), () -> cfg.lineThroughWalls, v -> cfg.lineThroughWalls = v,
                Tr.get("关掉后线框会被墙体挡住，只显示直视得到的方块"));
        this.addSettingToggle(Tr.get("填充面"), () -> cfg.filled, v -> cfg.filled = v, Tr.get("给高亮方块铺一层半透明面"));
        this.addSettingToggle(Tr.get("填充穿透"), () -> cfg.fillThroughWalls, v -> cfg.fillThroughWalls = v,
                Tr.get("填充面是否透过方块可见"));
        this.addSettingToggle(Tr.get("实体发光"), () -> cfg.entityGlow, v -> cfg.entityGlow = v,
                Tr.get("给命中的生物套原版发光描边"));
        this.addSettingToggle(Tr.get("编号"), () -> cfg.showRank, v -> cfg.showRank = v, Tr.get("标签显示 #1 #2"));
        this.addSettingToggle(Tr.get("距离"), () -> cfg.showDistance, v -> cfg.showDistance = v, Tr.get("标签显示距离"));
        this.addSettingToggle(Tr.get("方块名称"), () -> cfg.showBlockName, v -> cfg.showBlockName = v,
                Tr.get("方块高亮标签显示名称"));
        this.addSettingToggle(Tr.get("实体名称"), () -> cfg.showEntityName, v -> cfg.showEntityName = v,
                Tr.get("生物高亮标签显示名称"));
        this.addSettingToggle(Tr.get("警报音"), () -> cfg.alertSound, v -> cfg.alertSound = v,
                Tr.get("稀有目标出现时播放提示音"));

        this.settingsHeader(Tr.get("颜色"));
        this.addSettingWidget((x, y) -> Button.builder(this.colorLabel(cfg.colorRgb), button ->
                        this.pickColor(cfg.colorRgb, color -> cfg.colorRgb = color))
                .bounds(x, y, this.settingsColWidth(), SETTING_ROW_H).build(),
                Tr.get("方块高亮的颜色"), () -> cfg.colorRgb = 0x33FF99);
        this.addSettingWidget((x, y) -> Button.builder(this.entityColorLabel(), button ->
                        this.pickColor(cfg.entityColorRgb, color -> cfg.entityColorRgb = color))
                .bounds(x, y, this.settingsColWidth(), SETTING_ROW_H).build(),
                Tr.get("生物高亮和发光框的颜色"), () -> cfg.entityColorRgb = 0xFF6B6B);

        this.settingsHeader(Tr.get("扫描"));
        this.addSettingSlider(2.0, 32.0, 1.0, cfg.scanRadiusChunks, false, Tr.get("半径"),
                v -> cfg.scanRadiusChunks = (int) Math.round(v), Tr.get("扫描半径（区块）"), 12);
        this.addSettingSlider(1.0, 20000.0, 1.0, cfg.maxHighlights, false, Tr.get("上限"),
                v -> cfg.maxHighlights = (int) Math.round(v), Tr.get("最多同时绘制多少个目标"), 3000);
        this.addSettingSlider(8.0, 256.0, 8.0, cfg.chunksPerTick, false, Tr.get("每tick"),
                v -> cfg.chunksPerTick = (int) Math.round(v), Tr.get("每 tick 扫描的区块数"), 64);
        this.addSettingSlider(1.0, 500.0, 1.0, cfg.nearestCount, false, Tr.get("最近N"),
                v -> cfg.nearestCount = (int) Math.round(v), Tr.get("「仅最近 N 个」里的 N"), 20);
        this.addSettingToggle(Tr.get("仅最近 N 个"), () -> cfg.nearestOnly, v -> cfg.nearestOnly = v,
                Tr.get("只保留最近 N 个目标"));
        this.addSettingToggle(Tr.get("略过已开箱"), () -> cfg.skipOpenedLootr, v -> cfg.skipOpenedLootr = v,
                Tr.get("Lootr 容器（含 quark:lootr_*）开过之后不再高亮和导航"));
        this.addSettingToggle(Tr.get("每类型最近 N 个"), () -> cfg.perTypeNearest, v -> cfg.perTypeNearest = v,
                Tr.get("开启后每种目标各保留最近 N 个，而不是全局只留 N 个"));
        this.addSettingToggle(Tr.get("增量环扫"), () -> cfg.ringScan, v -> cfg.ringScan = v,
                Tr.get("走路时只扫描新进入的区块并移除离开的，半径大时更省；站桩时靠周围补扫与 F9 刷新"));
        this.addSettingToggle(Tr.get("Y 轴过滤"), () -> cfg.yFilter, v -> cfg.yFilter = v,
                Tr.get("只高亮高度在「最低 Y」和「最高 Y」之间的方块"));
        this.addSettingSlider(-128.0, 384.0, 1.0, cfg.yMin, false, Tr.get("最低 Y"),
                v -> cfg.yMin = (int) Math.round(v), Tr.get("Y 轴过滤的下限（含）"), -64.0);
        this.addSettingSlider(-128.0, 384.0, 1.0, cfg.yMax, false, Tr.get("最高 Y"),
                v -> cfg.yMax = (int) Math.round(v), Tr.get("Y 轴过滤的上限（含）"), 320.0);
        this.addSettingSlider(32.0, 512.0, 16.0, cfg.renderDistance, false, Tr.get("渲染距离"),
                v -> cfg.renderDistance = (int) Math.round(v), Tr.get("超过这个距离的方块/生物不再渲染（32-512）"), 128);

        this.addSettingToggle(Tr.get("只统计当前范围"), () -> cfg.countCurrentArea, v -> cfg.countCurrentArea = v,
                Tr.get("开：只统计扫描半径内的命中；关：累计发现数"));
        this.addSettingToggle(Tr.get("自适应扫描"), () -> cfg.adaptiveScan, v -> cfg.adaptiveScan = v,
                Tr.get("扫描某 tick 超时时自动降低每 tick 的区块数，减少卡顿"));
        this.settingsHeader(Tr.get("HUD 与导航"));
        this.addSettingToggle(Tr.get("HUD 状态栏"), () -> cfg.showHud, v -> cfg.showHud = v,
                Tr.get("屏幕角落显示命中数量与导航"));
        this.addSettingWidget((x, y) -> this.hudCornerButton(x, y, this.settingsColWidth()),
                Tr.get("状态栏所在角落"), () -> cfg.hudCorner = 0);
        this.addSettingWidget((x, y) -> this.navButton(x, y, this.settingsColWidth()),
                Tr.get("到最近目标的指引线：关 / 单直线 / 折线"), () -> cfg.navMode = 1);
        this.addSettingSlider(0.5, 2.0, 0.05, cfg.hudScale, true, Tr.get("HUD 缩放"),
                v -> cfg.hudScale = (float) (double) v, Tr.get("HUD 文字整体缩放（0.5-2）"), 1.0);
        this.addSettingWidget((x, y) -> Button.builder(Component.literal(Tr.get("HUD 布局")),
                        button -> this.openHudLayout())
                .bounds(x, y, this.settingsColWidth(), SETTING_ROW_H).build(),
                Tr.get("拖动 HUD 示例框调整位置"), () -> {
                    cfg.hudOffsetX = 0;
                    cfg.hudOffsetY = 0;
                });
        this.addSettingSlider(0.2, 5.0, 0.1, cfg.navWidth, true, Tr.get("线粗"),
                v -> cfg.navWidth = (float) (double) v, Tr.get("导航线粗细倍率（0.2-5）"), 1.0);
        this.addSettingSlider(0.1, 2.5, 0.05, cfg.labelScale, true, Tr.get("字号"),
                v -> cfg.labelScale = (float) (double) v, Tr.get("世界内标签字号（0.1-2.5）"), 1.0);
        this.addSettingSlider(1.0, 4.0, 0.5, cfg.lineWidth, true, Tr.get("线宽"),
                v -> cfg.lineWidth = (float) (double) v, Tr.get("线框粗细（1-4）"), 2.0);

        this.addSettingToggle(Tr.get("HUD 背景板"), () -> cfg.hudBackground, v -> cfg.hudBackground = v,
                Tr.get("在 HUD 文字后面画一层半透明底板，亮背景下更清楚"));
        this.settingsHeader(Tr.get("辅助"));
        this.addSettingToggle(Tr.get("黑暗免疫"), () -> cfg.clearDarkness, v -> cfg.clearDarkness = v,
                Tr.get("客户端移除黑暗效果（深暗之域/监守者）"));
        this.addSettingToggle(Tr.get("火焰遮挡"), () -> cfg.hideFireOverlay, v -> cfg.hideFireOverlay = v,
                Tr.get("着火时不再有火焰贴图挡住视野"));
        this.addSettingToggle(Tr.get("追踪转向"), () -> cfg.snapToTracked, v -> cfg.snapToTracked = v,
                Tr.get("长按 O 持续把视角转向追踪目标"));
        this.addSettingToggle(Tr.get("自动拾取"), () -> cfg.autoLootOnOpen, v -> {
            cfg.autoLootOnOpen = v;
            if (v) {
                com.blockfinder.client.AutoLoot.trigger();
            }
        }, Tr.get("打开容器后自动把物品搬进背包；也可按 L 手动执行"));
        this.addSettingToggle(Tr.get("高亮所有床"), () -> this.hasTarget("beds"), v -> this.setAliasTarget("beds", v),
                Tr.get("一键把所有床加入高亮"));
        this.addSettingToggle(Tr.get("高亮工作方块"), () -> this.hasTarget("jobsite"), v -> this.setAliasTarget("jobsite", v),
                Tr.get("一键高亮 13 种村民工作站"));
        this.addSettingToggle(Tr.get("交易按钮"), () -> cfg.showTrades, v -> cfg.showTrades = v,
                Tr.get("生物页显示「交易」按钮"));
        this.addSettingToggle(Tr.get("竖直光柱"), () -> cfg.beams, v -> cfg.beams = v,
                Tr.get("在最近的目标上方画一道竖直光柱，远处/被遮挡时更容易找到"));
        this.addSettingSlider(200.0, 5000.0, 100.0, cfg.jumpHighlightMs, false, Tr.get("占比高亮"),
                v -> cfg.jumpHighlightMs = (int) Math.round(v), Tr.get("实例页点类型后高亮持续多久（毫秒，期间暂停自动刷新）"),
                1800.0);

        this.addSettingToggle(Tr.get("到达提示"), () -> cfg.arrivalAlerts, v -> cfg.arrivalAlerts = v,
                Tr.get("走到最近目标 3 格内时提示并轻响一声"));
        this.addSettingToggle(Tr.get("追踪切换模式"), () -> cfg.trackToggle, v -> cfg.trackToggle = v,
                Tr.get("开：按一下追踪键锁定、再按松开；关：必须一直按住"));
        this.addSettingToggle(Tr.get("防御模式"), () -> cfg.trackDefense, v -> cfg.trackDefense = v,
                Tr.get("开：目标丢失时自动锁定最近生物；关：追杀模式，目标固定到死亡"));
        this.addSettingToggle(Tr.get("锁定其他玩家"), () -> cfg.trackPlayers, v -> cfg.trackPlayers = v,
                Tr.get("追踪键自动锁定最近生物时，是否也把玩家算进去"));
        this.addSettingWidget((x, y) -> Button.builder(Component.literal(Tr.get("饰品优化…")),
                        button -> this.openAccessory())
                .bounds(x, y, this.settingsColWidth(), SETTING_ROW_H).build(),
                Tr.get("基于 Curios 与属性系统计算饰品最优搭配（只读）"),
                () -> BlockFinder.CONFIG.accessoryDisabled.clear());
        this.addSettingWidget((x, y) -> Button.builder(Component.literal(Tr.get("饰品禁用…")),
                        button -> this.openAccessoryDisable())
                .bounds(x, y, this.settingsColWidth(), SETTING_ROW_H).build(),
                Tr.get("管理饰品禁用列表，禁用项会被保存"),
                () -> BlockFinder.CONFIG.accessoryDisabled.clear());
        this.addSettingToggle(Tr.get("自动考虑加槽位饰品"),
                () -> cfg.accessoryAutoSlotItems, v -> cfg.accessoryAutoSlotItems = v,
                Tr.get("方案会自动装上一件扩展槽位的饰品，再按扩展后的槽位推荐"));
        this.addSettingToggle(Tr.get("手册句子提示"),
                () -> cfg.guideHoverTips, v -> cfg.guideHoverTips = v,
                Tr.get("悬停物品时，在 tooltip 末尾追加本地手册里提到它的一句话（Patchouli / GuideME）"));
        this.addSettingToggle(Tr.get("兜底：配方来源"),
                () -> cfg.guideHintRecipe, v -> cfg.guideHintRecipe = v,
                Tr.get("手册没提到时，用客户端配方反查「合成/烧炼/切石/锻造」"));
        this.addSettingToggle(Tr.get("兜底：进度"),
                () -> cfg.guideHintAdvancement, v -> cfg.guideHintAdvancement = v,
                Tr.get("按进度图标匹配物品，显示进度标题与描述"));
        this.addSettingToggle(Tr.get("兜底：所属模组"),
                () -> cfg.guideHintMod, v -> cfg.guideHintMod = v,
                Tr.get("最后兜底显示物品来自哪个模组"));
        this.addSettingToggle(Tr.get("允许同 ID 饰品占多个槽"),
                () -> cfg.accessoryAllowDuplicateIds, v -> cfg.accessoryAllowDuplicateIds = v,
                Tr.get("默认关闭；只有确实能同时装备多件的饰品才需要打开"));
        this.addSettingToggle(Tr.get("高亮饰品槽位"),
                () -> cfg.accessoryHighlightCurios, v -> cfg.accessoryHighlightCurios = v,
                Tr.get("在 Curios 界面用绿框和虚影标出建议更换的槽位"));
        this.addSettingWidget((x, y) -> Button.builder(Component.literal(Tr.get("黑名单…")),
                        button -> this.openBlacklist())
                .bounds(x, y, this.settingsColWidth(), SETTING_ROW_H).build(),
                Tr.get("排除的方块：不扫描、不高亮，带整段跳过可加快搜索"),
                () -> BlockFinder.CONFIG.blacklist.clear());

        this.settingsRows = this.settingRow + (this.settingCol == 0 ? 0 : 1);
        this.captureScrollWidgets();
    }
    private Button navButton(int x, int y, int width) {
        String[] names = {Tr.get("关"), Tr.get("直线"), Tr.get("折线")};
        Button button = Button.builder(Component.literal(Tr.get("导航 ") + names[Mth.clamp(this.config.navMode, 0, 2)]), b -> {
            this.config.navMode = (this.config.navMode + 1) % 3;
            b.setMessage(Component.literal(Tr.get("导航 ") + names[this.config.navMode]));
            this.dirty = true;
        }).bounds(x, y, width, SETTING_ROW_H).build();
        this.addHint(x, y, width, SETTING_ROW_H, Tr.get("到最近目标的指引线：关 / 单直线 / 折线"));
        return button;
    }

    private Button hudCornerButton(int x, int y, int width) {
        String[] names = {Tr.get("左上"), Tr.get("右上"), Tr.get("左下"), Tr.get("右下")};
        Button button = Button.builder(Component.literal("HUD " + names[Mth.clamp(this.config.hudCorner, 0, 3)]), b -> {
            this.config.hudCorner = (this.config.hudCorner + 1) % 4;
            b.setMessage(Component.literal("HUD " + names[this.config.hudCorner]));
            this.dirty = true;
        }).bounds(x, y, width, SETTING_ROW_H).build();
        this.addHint(x, y, width, SETTING_ROW_H, Tr.get("状态栏所在角落，避免被小地图/准星挡住"));
        return button;
    }
    /** Slider plus a numeric field, so exact values can be typed instead of dragged. */
    private void addNumberSlider(int x, int y, int width, double min, double max, double step, double value,
                                 boolean decimals, String label,
                                 java.util.function.DoubleConsumer setter, String hint) {
        this.addHint(x, y, width, SETTING_ROW_H, hint);
        int fieldWidth = 40;
        int sliderWidth = width - fieldWidth - 4;
        SettingSlider slider = new SettingSlider(x, y, sliderWidth, SETTING_ROW_H, min, max, step, value);
        EditBox field = new EditBox(this.font, x + width - fieldWidth, y + 1, fieldWidth, SETTING_ROW_H - 2,
                Component.literal(label));
        int precision = decimals ? (step < 0.1 ? 2 : 1) : 0;
        field.setMaxLength(8);
        field.setValue(formatNumber(value, precision));
        NumberField numberField = new NumberField(field, slider, min, max, precision, setter);
        slider.formatter(v -> Component.literal(label)).onChanged(v -> {
            setter.accept(v);
            this.dirty = true;
            this.scheduleRescan();
            if (!field.isFocused()) {
                field.setValue(formatNumber(v, precision));
            }
        });
        this.numberFields.add(numberField);
        this.addRenderableWidget(slider);
        this.addRenderableWidget(field);
    }

    private static String formatNumber(double value, int precision) {
        if (precision <= 0) {
            return Long.toString(Math.round(value));
        }
        return String.format(java.util.Locale.ROOT, "%." + precision + "f", value);
    }

    /** Commits whichever number box currently has focus (used when the click hits the background). */
    /** Applies the previous number box as soon as focus moves to another one. */
    private void trackNumberFieldFocus() {
        NumberField current = null;
        for (NumberField field : this.numberFields) {
            if (field.box.isFocused()) {
                current = field;
                break;
            }
        }
        if (this.lastFocusedField != null && this.lastFocusedField != current) {
            this.applyField(this.lastFocusedField);
        }
        this.lastFocusedField = current;
    }
    private void applyFocusedField() {
        for (NumberField field : this.numberFields) {
            if (field.box.isFocused()) {
                this.applyField(field);
                field.box.setFocused(false);
            }
        }
    }
    private void applyField(NumberField field) {
        try {
            double parsed = Double.parseDouble(field.box.getValue().trim().replace(',', '.'));
            double clamped = Mth.clamp(parsed, field.min, field.max);
            field.slider.setRealValue(clamped);
            field.setter.accept(clamped);
            field.box.setValue(formatNumber(clamped, field.precision));
            this.dirty = true;
            this.refreshPending = true;
        } catch (NumberFormatException e) {
            field.box.setValue(formatNumber(field.slider.value(), field.precision));
        }
    }

    private void applyBlurredFields() {
        for (NumberField field : this.numberFields) {
            if (field.box.isFocused()) {
                continue;
            }
            String text = field.box.getValue().trim().replace(',', '.');
            if (!text.equals(formatNumber(field.slider.value(), field.precision))) {
                this.applyField(field);
            }
        }
    }

    private static final class NumberField {
        final EditBox box;
        final SettingSlider slider;
        final double min;
        final double max;
        final int precision;
        final java.util.function.DoubleConsumer setter;

        NumberField(EditBox box, SettingSlider slider, double min, double max, int precision,
                    java.util.function.DoubleConsumer setter) {
            this.box = box;
            this.slider = slider;
            this.min = min;
            this.max = max;
            this.precision = precision;
            this.setter = setter;
        }
    }
    private Button toggle(int x, int y, int width, String label, java.util.function.BooleanSupplier getter,
                          java.util.function.Consumer<Boolean> setter, String hint) {
        this.addHint(x, y, width, SETTING_ROW_H, hint);
        return Button.builder(toggleLabel(label, getter.getAsBoolean()), button -> {
            setter.accept(!getter.getAsBoolean());
            button.setMessage(toggleLabel(label, getter.getAsBoolean()));
            this.dirty = true;
            this.refreshPending = true;
        }).bounds(x, y, width, SETTING_ROW_H).build();
    }

    private static Component toggleLabel(String label, boolean on) {
        return Component.literal(label + " " + (on ? Tr.get("开") : Tr.get("关")));
    }

    private Component colorLabel(int rgb) {
        return Component.literal(Tr.get("颜色 ") + colorName(rgb));
    }


    private Component entityColorLabel() {
        return Component.literal(Tr.get("实体色 ") + colorName(this.config.entityColorRgb));
    }

    private static String colorName(int rgb) {
        for (int i = 0; i < COLORS.length; i++) {
            if (COLORS[i] == (rgb & 0xFFFFFF)) {
                return COLOR_NAMES[i];
            }
        }
        return Tr.get("自定义");
    }

    private static int nextColor(int rgb) {
        int current = rgb & 0xFFFFFF;
        for (int i = 0; i < COLORS.length; i++) {
            if (COLORS[i] == current) {
                return COLORS[(i + 1) % COLORS.length];
            }
        }
        return COLORS[0];
    }

    /** Sliders fire continuously while dragging; only restart the sweep once the value settles. */
    private void scheduleRescan() {
        this.rescanScheduled = true;
        this.rescanAt = System.currentTimeMillis() + 250L;
    }

    private void pickColor(int current, java.util.function.IntConsumer setter) {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new ColorPickerScreen(this, current & 0xFFFFFF, color -> {
                setter.accept(color);
                this.dirty = true;
                this.refreshPending = true;
            }));
        }
    }

    private void openAccessoryDisable() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new AccessoryDisableScreen(this));
        }
    }

    private void openAccessory() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new AccessoryScreen(this));
        }
    }

    private void openBlacklist() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new BlacklistScreen(this));
        }
    }

    private void openHudLayout() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(new HudLayoutScreen(this));
        }
    }

    private void resetSettings() {
        BlockFinderConfig defaults = new BlockFinderConfig();
        this.config.colorRgb = defaults.colorRgb;
        this.config.entityColorRgb = defaults.entityColorRgb;
        this.config.lineWidth = defaults.lineWidth;
        this.config.lineThroughWalls = defaults.lineThroughWalls;
        this.config.filled = defaults.filled;
        this.config.fillThroughWalls = defaults.fillThroughWalls;
        this.config.entityGlow = defaults.entityGlow;
        this.config.navMode = defaults.navMode;
        this.config.labelScale = defaults.labelScale;
        this.config.hudCorner = defaults.hudCorner;
        this.config.navWidth = defaults.navWidth;
        this.config.showRank = defaults.showRank;
        this.config.showDistance = defaults.showDistance;
        this.config.nearestOnly = defaults.nearestOnly;
        this.config.nearestCount = defaults.nearestCount;
        this.config.scanRadiusChunks = defaults.scanRadiusChunks;
        this.config.chunksPerTick = defaults.chunksPerTick;
        this.config.maxHighlights = defaults.maxHighlights;
        this.config.showHud = defaults.showHud;
        this.config.alertSound = defaults.alertSound;
        this.config.instanceRefreshTicks = defaults.instanceRefreshTicks;
        this.config.skipOpenedLootr = defaults.skipOpenedLootr;
        this.config.perTypeNearest = defaults.perTypeNearest;
        this.config.ringScan = defaults.ringScan;
        this.config.countCurrentArea = defaults.countCurrentArea;
        this.config.adaptiveScan = defaults.adaptiveScan;
        this.config.arrivalAlerts = defaults.arrivalAlerts;
        this.config.trackToggle = defaults.trackToggle;
        this.config.trackDefense = defaults.trackDefense;
        this.config.trackPlayers = defaults.trackPlayers;
        this.config.inventorySwapButtons = defaults.inventorySwapButtons;
        this.config.inventorySwapLeft = defaults.inventorySwapLeft;
        this.config.yFilter = defaults.yFilter;
        this.config.yMin = defaults.yMin;
        this.config.yMax = defaults.yMax;
        this.config.beams = defaults.beams;
        this.config.jumpHighlightMs = defaults.jumpHighlightMs;
        this.config.hudBackground = defaults.hudBackground;
        this.config.hudScale = defaults.hudScale;
        this.config.hudOffsetX = defaults.hudOffsetX;
        this.config.hudOffsetY = defaults.hudOffsetY;
        this.config.renderDistance = defaults.renderDistance;
        this.config.clearDarkness = defaults.clearDarkness;
        this.config.hideFireOverlay = defaults.hideFireOverlay;
        this.config.snapToTracked = defaults.snapToTracked;
        this.config.showTrades = defaults.showTrades;
        this.dirty = true;
        this.refreshPending = true;
        this.rebuildPending = true;
    }
    private static final class Hint {
        final int x;
        final int y;
        final int w;
        final int h;
        final String text;

        Hint(int x, int y, int w, int h, String text) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.text = text;
        }
    }
    /** Widgets created by buildSettings(), with their unscrolled Y, shifted on scroll. */
    private final java.util.List<Object[]> scrollWidgets = new java.util.ArrayList<>();

    private void captureScrollWidgets() {
        this.scrollWidgets.clear();
        for (net.minecraft.client.gui.components.events.GuiEventListener child : this.children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget widget) {
                this.scrollWidgets.add(new Object[]{widget, widget.getY()});
            }
        }
        this.applyWidgetScroll();
    }

    private void applyWidgetScroll() {
        for (Object[] entry : this.scrollWidgets) {
            net.minecraft.client.gui.components.AbstractWidget widget =
                    (net.minecraft.client.gui.components.AbstractWidget) entry[0];
            int y = (Integer) entry[1] - this.settingsScroll;
            widget.setY(y);
            // Widgets scrolled out of the panel must not draw or swallow clicks near the footer.
            widget.visible = y + SETTING_ROW_H > this.settingsTop() - 4 && y < this.panelBottom - 4;
        }
    }

    private void addHint(int x, int y, int w, int h, String text) {
        this.hints.add(new Hint(x, y, w, h, text));
    }

    private void renderHints(GuiGraphics graphics, int mouseX, int mouseY) {
        for (Hint hint : this.hints) {
            int hintY = hint.y - this.settingsScroll;
            if (mouseX >= hint.x && mouseX < hint.x + hint.w && mouseY >= hintY && mouseY < hintY + hint.h) {
                java.util.List<net.minecraft.util.FormattedCharSequence> lines =
                        this.font.split(Component.literal(hint.text), 170);
                graphics.renderTooltip(this.font, lines, mouseX, mouseY);
                return;
            }
        }
    }

    private static String wrapText(String text, int perLine) {
        StringBuilder builder = new StringBuilder(text.length() + 8);
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            builder.append(text.charAt(i));
            if (++count >= perLine) {
                builder.append('\n');
                count = 0;
            }
        }
        return builder.toString();
    }
    private void openKeybinds() {
        List<InfoProvider.Row> rows = new ArrayList<>();
        rows.add(new InfoProvider.Row(Tr.get("按键"), Tr.get("功能"), true));
        rows.add(new InfoProvider.Row(
                com.blockfinder.client.KeyBinds.OPEN_SCREEN.getTranslatedKeyMessage().getString(),
                Tr.get("打开方块搜索器"), false));
        rows.add(new InfoProvider.Row(
                com.blockfinder.client.KeyBinds.TOGGLE_HIGHLIGHTS.getTranslatedKeyMessage().getString(),
                Tr.get("隐藏 / 显示全部高亮"), false));
        rows.add(new InfoProvider.Row(
                com.blockfinder.client.KeyBinds.QUICK_ADD.getTranslatedKeyMessage().getString(),
                Tr.get("把准星目标加入列表"), false));
        rows.add(new InfoProvider.Row(
                com.blockfinder.client.KeyBinds.LOOK_AT_TRACKED.getTranslatedKeyMessage().getString(),
                Tr.get("长按：视角转向追踪目标"), false));
        rows.add(new InfoProvider.Row(
                com.blockfinder.client.KeyBinds.AUTO_LOOT.getTranslatedKeyMessage().getString(),
                Tr.get("打开容器时一键拾取"), false));
        rows.add(new InfoProvider.Row(
                com.blockfinder.client.KeyBinds.REFRESH_RENDER.getTranslatedKeyMessage().getString(),
                Tr.get("刷新渲染与扫描"), false));
        if (this.minecraft != null) {
            this.minecraft.setScreen(new InfoScreen(this, Tr.get("快捷键"), rows));
        }
    }
    public SettingsScreen(Screen parent) {
        super(Component.literal(Tr.get("设置")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.contentWidth = Math.min(420, this.width - 156);
        this.contentX = 132 + Math.max(0, (this.width - 132 - this.contentWidth) / 2);
        this.panelBottom = this.height - 40;
        this.numberFields.clear();
        this.hints.clear();
        this.buildSettings();
        int footerY = this.height - 26;
        boolean confirming = System.currentTimeMillis() < this.resetConfirmUntil;
        this.addRenderableWidget(Button.builder(Component.literal(confirming ? Tr.get("再点确认重置") : Tr.get("重置")), button -> {
            if (System.currentTimeMillis() < this.resetConfirmUntil) {
                this.resetConfirmUntil = 0L;
                this.resetSettings();
                this.settingsScroll = 0;
            } else {
                this.resetConfirmUntil = System.currentTimeMillis() + 3000L;
                this.rebuildPending = true;
            }
        }).bounds(this.contentX, footerY, 86, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("快捷键")), button -> this.openKeybinds())
                .bounds(this.contentX + 92, footerY, 60, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.contentX + this.contentWidth - 56, footerY, 56, 20).build());
    }

    @Override
    public void tick() {
        if (this.rescanScheduled && System.currentTimeMillis() >= this.rescanAt) {
            this.rescanScheduled = false;
            this.refreshPending = true;
        }
        if (this.rebuildPending) {
            this.rebuildPending = false;
            this.rebuildWidgets();
        }
        if (this.refreshPending) {
            this.refreshPending = false;
            ClientEvents.reloadTargets();
        }
        if (this.dirty) {
            this.dirty = false;
            this.config.save();
        }
        this.trackNumberFieldFocus();
    }

    private void renderRail(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(0, 0, 132, this.height, 0xFF0B0F14);
        graphics.fill(130, 0, 132, this.height, 0xFF1E2A36);
        graphics.fill(0, 0, 132, 2, UiTheme.ACCENT);
        graphics.drawString(this.font, Tr.get("设置"), 12, 14, UiTheme.TEXT, false);
        graphics.drawString(this.font, "SETTINGS", 12, 28, 0xFF3A4654, false);
        int y = 48;
        for (int i = 0; i < this.settingHeaderText.size(); i++) {
            boolean hovered = mouseX < 130 && mouseY >= y && mouseY < y + 22;
            if (hovered) {
                graphics.fill(4, y, 126, y + 22, 0xFF1A2430);
                graphics.fill(0, y, 3, y + 22, UiTheme.ACCENT);
            }
            graphics.drawString(this.font, this.font.plainSubstrByWidth(this.settingHeaderText.get(i), 110),
                    12, y + 7, hovered ? UiTheme.TEXT : 0xFFB9C4D0, false);
            y += 24;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        this.renderRail(graphics, mouseX, mouseY);
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, Tr.get("设置  方块搜索器"), this.width / 2, 14, 0xFFFFFFFF);
        graphics.enableScissor(this.contentX, this.settingsTop(), this.contentX + this.contentWidth, this.panelBottom);
        this.renderSettingsHeaders(graphics);
        graphics.disableScissor();
        this.renderHints(graphics, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (mouseX < 130 && mouseY >= 48) {
            int index = (int) ((mouseY - 48) / 24);
            if (index >= 0 && index < this.settingHeaderY.size()) {
                this.settingsScroll = Mth.clamp(this.settingHeaderY.get(index) * SETTING_PITCH, 0,
                        this.settingsMaxScroll());
                this.applyWidgetScroll();
                return true;
            }
            return false;
        }
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        if (!handled) {
            this.applyFocusedField();
            this.setFocused(null);
        }
        return handled;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int step = (int) Math.signum(delta);
        int max = this.settingsMaxScroll();
        int next = Mth.clamp(this.settingsScroll - step * 18, 0, max);
        if (next != this.settingsScroll) {
            this.settingsScroll = next;
            this.applyWidgetScroll();
        }
        return true;
    }

    @Override
    public void onClose() {
        this.applyFocusedField();
        this.config.save();
        ClientEvents.reloadTargets();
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
