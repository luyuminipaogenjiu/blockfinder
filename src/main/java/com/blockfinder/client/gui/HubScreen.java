package com.blockfinder.client.gui;

import com.blockfinder.client.starmap.StarMapScreen;
import com.blockfinder.util.TextMatch;
import com.blockfinder.util.Tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Flat navigation: every function is a single row in the scrollable left rail. One click opens that
 * function's page; there are no nested category tabs.
 */
public class HubScreen extends Screen {

    private record Function(String group, String name, String detail, ItemStack icon, Supplier<Screen> open) {
    }

    private record Row(String group, Function function) {
    }

    private final Screen parent;
    private final List<Function> functions = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private String query = "";
    private EditBox search;
    private int scroll;
    private Function hovered;

    public HubScreen(Screen parent) {
        super(Component.literal(Tr.get("方块搜索器")));
        this.parent = parent;
        this.build();
    }

    private void build() {
        this.functions.clear();
        this.functions.add(new Function(Tr.get("方块"), Tr.get("方块搜索"), Tr.get("按名称 / ID / 拼音搜索方块"),
                new ItemStack(Items.SPYGLASS), () -> new FinderScreen(0, this)));
        this.functions.add(new Function(Tr.get("方块"), Tr.get("方块总览"), Tr.get("当前区域方块数量与种类"),
                new ItemStack(Items.MAP), () -> new BlockOverviewScreen(this)));
        this.functions.add(new Function(Tr.get("方块"), Tr.get("黑名单"), Tr.get("不扫描、不高亮的方块"),
                new ItemStack(Items.BARRIER), () -> new BlacklistScreen(this)));
        this.functions.add(new Function(Tr.get("方块"), Tr.get("追踪列表"), Tr.get("精确管理方块/实体的追踪目标"),
                new ItemStack(Items.WRITABLE_BOOK), () -> new FinderScreen(2, this)));

        this.functions.add(new Function(Tr.get("实体"), Tr.get("实体搜索"), Tr.get("按名称 / ID / 标签搜索实体"),
                new ItemStack(Items.ENDER_EYE), () -> new FinderScreen(1, this)));
        this.functions.add(new Function(Tr.get("实体"), Tr.get("实体实例"), Tr.get("加载范围内的实体列表"),
                new ItemStack(Items.ARMOR_STAND), () -> new InstanceListScreen(this)));

        this.functions.add(new Function(Tr.get("世界"), Tr.get("生物群系"), Tr.get("到过的群系与坐标"),
                new ItemStack(Items.OAK_SAPLING), () -> new BiomeScreen(this)));
        this.functions.add(new Function(Tr.get("世界"), Tr.get("结构列表"), Tr.get("客户端可见结构与数据"),
                new ItemStack(Items.STRUCTURE_BLOCK), () -> new StructureScreen(this)));
        this.functions.add(new Function(Tr.get("世界"), Tr.get("路点"), Tr.get("保存坐标、追踪与改名"),
                new ItemStack(Items.COMPASS), () -> new WaypointScreen(this)));

        this.functions.add(new Function(Tr.get("饰品"), Tr.get("饰品推荐"), Tr.get("逐槽最优方案与目标值"),
                new ItemStack(Items.GOLDEN_HELMET), () -> new AccessoryScreen(this)));
        this.functions.add(new Function(Tr.get("饰品"), Tr.get("配装星图"), Tr.get("属性栏 + 卡片 + 草稿"),
                new ItemStack(Items.NETHER_STAR), () -> new StarMapScreen(this)));
        this.functions.add(new Function(Tr.get("饰品"), Tr.get("饰品快照"), Tr.get("背包 / 容器抓取的饰品"),
                new ItemStack(Items.CHEST), () -> new SnapshotScreen(this)));
        this.functions.add(new Function(Tr.get("饰品"), Tr.get("饰品禁用"), Tr.get("推荐时忽略的饰品"),
                new ItemStack(Items.BARRIER), () -> new AccessoryDisableScreen(this)));

        this.functions.add(new Function(Tr.get("设置"), Tr.get("设置"), Tr.get("扫描、显示与饰品选项"),
                new ItemStack(Items.COMPARATOR), () -> new SettingsScreen(this)));
        this.functions.add(new Function(Tr.get("设置"), Tr.get("HUD 布局"), Tr.get("拖动与缩放 HUD"),
                new ItemStack(Items.ITEM_FRAME), () -> new HudLayoutScreen(this)));

        this.rebuildRows();
    }

    private void rebuildRows() {
        this.rows.clear();
        String last = "";
        for (Function function : this.functions) {
            if (!this.query.isBlank()
                    && !TextMatch.matchesName(function.name(), this.query)
                    && !TextMatch.matchesName(function.group(), this.query)
                    && !TextMatch.matchesName(function.detail(), this.query)) {
                continue;
            }
            if (!function.group().equals(last)) {
                last = function.group();
                this.rows.add(new Row(function.group(), null));
            }
            this.rows.add(new Row(function.group(), function));
        }
    }

    private int railWidth() {
        return 210;
    }

    private int contentLeft() {
        return this.railWidth() + 16;
    }

    @Override
    protected void init() {
        this.search = new EditBox(this.font, 10, 44, this.railWidth() - 20, 16, Component.literal(Tr.get("搜索")));
        this.search.setMaxLength(64);
        this.search.setHint(Component.literal(Tr.get("搜索功能")));
        this.search.setResponder(value -> {
            this.query = value;
            this.scroll = 0;
            this.rebuildRows();
        });
        this.addRenderableWidget(this.search);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        UiTheme.background(graphics, this.width, this.height);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.hovered = null;
        this.renderRail(graphics, mouseX, mouseY);
        this.renderPreview(graphics);
        graphics.drawString(this.font, Tr.get("Esc 返回 · H 主菜单"), this.contentLeft(), this.height - 18,
                UiTheme.TEXT_MUTED, false);
    }

    private void renderRail(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(0, 0, this.railWidth(), this.height, 0xFF0B0F14);
        graphics.fill(this.railWidth() - 1, 0, this.railWidth(), this.height, 0xFF1E2A36);
        graphics.fill(0, 0, this.railWidth(), 2, UiTheme.ACCENT);
        graphics.drawString(this.font, Tr.get("方块搜索器"), 12, 14, UiTheme.TEXT, false);
        graphics.drawString(this.font, "BLOCK FINDER", 12, 28, 0xFF3A4654, false);
        int top = 70;
        int bottom = this.height - 8;
        int y = top - this.scroll;
        int visible = Math.max(1, (bottom - top) / 24);
        int total = 0;
        for (Row row : this.rows) {
            total += row.function() == null ? 20 : 24;
        }
        this.scroll = Mth.clamp(this.scroll, 0, Math.max(0, total - (bottom - top)));
        y = top - this.scroll;
        for (Row row : this.rows) {
            if (row.function() == null) {
                if (y + 20 > top && y < bottom) {
                    graphics.drawString(this.font, row.group(), 12, y + 4, 0xFF5A6A7A, false);
                }
                y += 20;
                continue;
            }
            Function function = row.function();
            boolean hovered = mouseX >= 4 && mouseX < this.railWidth() - 4 && mouseY >= y && mouseY < y + 22;
            if (hovered) {
                this.hovered = function;
                graphics.fill(4, y, this.railWidth() - 4, y + 22, 0xFF1A2430);
                graphics.fill(0, y, 3, y + 22, UiTheme.ACCENT);
            }
            graphics.renderItem(function.icon(), 12, y + 3);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(function.name(), 140),
                    34, y + 7, hovered ? UiTheme.TEXT : 0xFFB9C4D0, false);
            y += 24;
        }
        if (this.rows.isEmpty()) {
            graphics.drawString(this.font, Tr.get("没有匹配的功能"), 12, top, UiTheme.TEXT_MUTED, false);
        }
    }

    private void renderPreview(GuiGraphics graphics) {
        int x = this.contentLeft();
        graphics.drawString(this.font, Tr.get("功能"), x, 14, UiTheme.TEXT, false);
        graphics.drawString(this.font, Tr.get("左侧选择一个功能，直接进入对应页面"), x, 28, UiTheme.TEXT_DIM, false);
        if (this.hovered == null) {
            graphics.drawString(this.font, Tr.get("悬停可预览功能说明"), x, 60, UiTheme.TEXT_MUTED, false);
            return;
        }
        int cardX = x;
        int cardY = 56;
        int cardW = Math.min(420, this.width - x - 20);
        graphics.fill(cardX, cardY, cardX + cardW, cardY + 92, UiTheme.CARD);
        graphics.fill(cardX, cardY, cardX + cardW, cardY + 1, UiTheme.ACCENT);
        graphics.fill(cardX, cardY + 91, cardX + cardW, cardY + 92, UiTheme.ACCENT);
        graphics.fill(cardX, cardY, cardX + 1, cardY + 92, UiTheme.ACCENT);
        graphics.fill(cardX + cardW - 1, cardY, cardX + cardW, cardY + 92, UiTheme.ACCENT);
        graphics.renderItem(this.hovered.icon(), cardX + 12, cardY + 34);
        graphics.drawString(this.font, this.hovered.group() + " · " + this.hovered.name(),
                cardX + 38, cardY + 16, UiTheme.TEXT, false);
        graphics.drawString(this.font, this.font.plainSubstrByWidth(this.hovered.detail(), cardW - 50),
                cardX + 38, cardY + 34, UiTheme.TEXT_DIM, false);
        graphics.drawString(this.font, Tr.get("点击左侧名称打开"), cardX + 38, cardY + 54, UiTheme.TEXT_MUTED, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (mouseX >= this.railWidth() || mouseY < 70) {
            return false;
        }
        int top = 70;
        int y = top - this.scroll;
        for (Row row : this.rows) {
            int height = row.function() == null ? 20 : 24;
            if (row.function() != null && mouseY >= y && mouseY < y + height) {
                if (this.minecraft != null) {
                    this.minecraft.setScreen(row.function().open().get());
                }
                return true;
            }
            y += height;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseX < this.railWidth()) {
            this.scroll = Math.max(0, this.scroll - (int) Math.signum(delta) * 24);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
