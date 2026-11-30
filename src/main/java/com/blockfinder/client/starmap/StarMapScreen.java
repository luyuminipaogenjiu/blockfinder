package com.blockfinder.client.starmap;

import com.blockfinder.client.accessory.AccessoryOptimizer;
import com.blockfinder.client.gui.UiTheme;
import com.blockfinder.util.TextMatch;
import com.blockfinder.util.Tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * FTB-Quests-like layout, our own visual language: left attribute rail, card canvas, right detail
 * panel, bottom toolbar. Read-only except the local draft and disabled list.
 */
public class StarMapScreen extends Screen {

    private enum View {MAP, CONSUMABLES}

    private static final int RAIL = 150;
    private static final int DETAIL = 220;
    private static final int CARD_W = 168;
    private static final int CARD_H = 34;

    private final Screen parent;
    private StarGraph graph = new StarGraph();
    private StarGraph.Node selectedItem;
    private String selectedAttribute;
    private final Set<String> draft = new LinkedHashSet<>();
    private final Set<String> recommended = new LinkedHashSet<>();
    private View view = View.MAP;
    private int source;
    private String query = "";
    private EditBox search;
    private float panX;
    private float panY;
    private float velocityX;
    private float velocityY;
    private float zoom = 1.0F;
    private float zoomTarget = 1.0F;
    private boolean dragging;
    private double dragX;
    private double dragY;
    private double lastDragX;
    private double lastDragY;
    private int railScroll;
    private int consumableScroll;
    private List<ConsumableScanner.Entry> consumables = List.of();
    private boolean showSummary;
    private String status = "";
    private long statusUntil;
    private StarGraph.Node menuNode;
    private int menuX;
    private int menuY;

    public StarMapScreen(Screen parent) {
        super(Component.literal(Tr.get("配装星图")));
        this.parent = parent;
    }

    private int canvasLeft() {
        return RAIL;
    }

    private int canvasRight() {
        return this.width - DETAIL;
    }

    private int bottom() {
        return this.height - 26;
    }

    private void rebuild() {
        this.graph = StarGraph.build(this.minecraft, this.source, 200);
        this.selectedItem = null;
        this.selectedAttribute = this.graph.attributes.isEmpty() ? null
                : this.graph.attributes.keySet().iterator().next();
        this.railScroll = 0;
    }

    @Override
    protected void init() {
        this.rebuild();
        this.search = new EditBox(this.font, 8, 6, 132, 16, Component.literal(Tr.get("搜索")));
        this.search.setMaxLength(64);
        this.search.setHint(Component.literal(Tr.get("搜索")));
        this.search.setResponder(value -> this.query = value);
        this.addRenderableWidget(this.search);
        this.addRenderableWidget(Button.builder(Component.literal(this.sourceLabel()),
                        button -> {
                            this.source = (this.source + 1) % 3;
                            button.setMessage(Component.literal(this.sourceLabel()));
                            this.rebuild();
                        }).bounds(146, 5, 92, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(this.viewLabel()), button -> {
            this.view = this.view == View.MAP ? View.CONSUMABLES : View.MAP;
            button.setMessage(Component.literal(this.viewLabel()));
            if (this.view == View.CONSUMABLES && this.consumables.isEmpty()) {
                this.consumables = ConsumableScanner.scan(this.minecraft);
            }
        }).bounds(242, 5, 112, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("推荐")),
                        button -> this.markRecommended())
                .bounds(358, 5, 50, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("草稿汇总")), button -> {
            this.showSummary = !this.showSummary;
            button.setMessage(Component.literal(this.showSummary ? Tr.get("隐藏汇总") : Tr.get("草稿汇总")));
        }).bounds(412, 5, 64, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width - 58, 5, 52, 18).build());
    }

    private String sourceLabel() {
        return Tr.get("来源：") + switch (this.source) {
            case 1 -> Tr.get("快照");
            case 2 -> Tr.get("全部");
            default -> Tr.get("身上");
        };
    }

    private String viewLabel() {
        return this.view == View.MAP ? Tr.get("星图") : Tr.get("永久加成");
    }

    private void setStatus(String text) {
        this.status = text;
        this.statusUntil = System.currentTimeMillis() + 3000L;
    }

    private List<StarGraph.Node> visibleItems() {
        if (this.selectedAttribute == null) {
            return List.of();
        }
        List<String> ids = this.graph.grouped.getOrDefault(this.selectedAttribute, List.of());
        List<StarGraph.Node> out = new ArrayList<>();
        for (String id : ids) {
            StarGraph.Node node = this.graph.items.get(id);
            if (node == null) {
                continue;
            }
            if (!this.query.isBlank() && !TextMatch.matchesName(node.label, this.query)) {
                continue;
            }
            out.add(node);
        }
        return out;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.smooth();
        UiTheme.background(graphics, this.width, this.height);
        graphics.fill(0, 0, this.width, 26, 0xCC0B0D12);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.renderRail(graphics, mouseX, mouseY);
        if (this.view == View.MAP) {
            this.renderCanvas(graphics, mouseX, mouseY);
        } else {
            this.renderConsumables(graphics, mouseX, mouseY);
        }
        this.renderDetail(graphics);
        this.renderToolbar(graphics);
        if (this.menuNode != null) {
            this.renderMenu(graphics, mouseX, mouseY);
        }
        if (!this.status.isEmpty() && System.currentTimeMillis() < this.statusUntil) {
            graphics.drawString(this.font, this.status, 8, this.height - 18, 0xFF9BE0A0, false);
        }
    }

    private void smooth() {
        this.zoom += (this.zoomTarget - this.zoom) * 0.22F;
        if (!this.dragging) {
            this.panX += this.velocityX;
            this.panY += this.velocityY;
            this.velocityX *= 0.86F;
            this.velocityY *= 0.86F;
        }
    }

    private void renderRail(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(0, 26, RAIL, this.height, 0xCC10141B);
        graphics.drawString(this.font, Tr.get("属性"), 8, 32, 0xFF8FA0A8, false);
        List<StarGraph.Node> attrs = new ArrayList<>(this.graph.attributes.values());
        int rowHeight = 20;
        int visible = Math.max(1, (this.height - 60) / rowHeight);
        this.railScroll = Mth.clamp(this.railScroll, 0, Math.max(0, attrs.size() - visible));
        for (int i = 0; i < visible; i++) {
            int index = this.railScroll + i;
            if (index >= attrs.size()) {
                break;
            }
            StarGraph.Node attr = attrs.get(index);
            int y = 48 + i * rowHeight;
            boolean selected = attr.key.equals(this.selectedAttribute);
            boolean hovered = mouseX < RAIL && mouseY >= y && mouseY < y + rowHeight;
            if (selected) {
                graphics.fill(4, y - 2, RAIL - 4, y + rowHeight - 4, 0x5533FF99);
                graphics.fill(0, y - 2, 3, y + rowHeight - 4, 0xFF33FF99);
            } else if (hovered) {
                graphics.fill(4, y - 2, RAIL - 4, y + rowHeight - 4, 0x22FFFFFF);
            }
            graphics.drawString(this.font, this.font.plainSubstrByWidth(attr.label, 104),
                    10, y, selected ? 0xFFFFFFFF : 0xFFB9D9C4, false);
            int count = this.graph.grouped.getOrDefault(attr.key, List.of()).size();
            graphics.drawString(this.font, String.valueOf(count), RAIL - 24, y, 0xFF888888, false);
        }
    }

    private void renderCanvas(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = this.canvasLeft();
        int right = this.canvasRight();
        graphics.fill(left, 26, right, this.bottom(), 0xFF0D1117);
        int step = Math.max(24, (int) (56 * this.zoom));
        int offX = (int) (this.panX * this.zoom) % step;
        int offY = (int) (this.panY * this.zoom) % step;
        for (int x = left + offX; x < right; x += step) {
            for (int y = 28 + offY; y < this.bottom(); y += step) {
                graphics.fill(x, y, x + 1, y + 1, 0x1AFFFFFF);
            }
        }
        if (this.selectedAttribute == null) {
            graphics.drawString(this.font, Tr.get("左侧选择属性"), left + 12, 40, 0xFF777777, false);
            return;
        }
        List<StarGraph.Node> items = this.visibleItems();
        if (items.isEmpty()) {
            graphics.drawString(this.font, Tr.get("没有匹配饰品"), left + 12, 40, 0xFF777777, false);
            return;
        }
        int cols = Math.max(1, (right - left - 24) / (int) ((CARD_W + 10) * this.zoom));
        int spacingX = (int) ((CARD_W + 10) * this.zoom);
        int spacingY = (int) ((CARD_H + 8) * this.zoom);
        int originX = left + (right - left - cols * spacingX) / 2 + (int) (this.panX);
        int originY = 40 + (int) (this.panY);
        graphics.enableScissor(left, 26, right, this.bottom());
        for (int i = 0; i < items.size(); i++) {
            int col = i % cols;
            int row = i / cols;
            int x = originX + col * spacingX;
            int y = originY + row * spacingY;
            if (y > this.bottom() || y + CARD_H * this.zoom < 26) {
                continue;
            }
            this.drawCard(graphics, items.get(i), x, y, mouseX, mouseY);
        }
        graphics.disableScissor();
    }

    private void drawCard(GuiGraphics graphics, StarGraph.Node item, int x, int y, int mouseX, int mouseY) {
        int h = (int) (CARD_H * this.zoom);
        int w = (int) (CARD_W * this.zoom);
        boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        boolean disabled = AccessoryOptimizer.isDisabled(item.stack);
        int border = item == this.selectedItem ? 0xFFFFD166
                : this.recommended.contains(item.key) ? 0xFF33FF99
                : disabled ? 0xFF773333 : 0xFF2A3140;
        graphics.fill(x, y, x + w, y + h, hovered ? 0xFF1B2230 : 0xFF141A24);
        graphics.fill(x, y, x + w, y + 1, border);
        graphics.fill(x, y + h - 1, x + w, y + h, border);
        graphics.fill(x, y, x + 1, y + h, border);
        graphics.fill(x + w - 1, y, x + w, y + h, border);
        graphics.renderItem(item.stack, x + 4, y + (h - 16) / 2);
        int textColor = disabled ? 0xFF888888 : 0xFFFFFFFF;
        graphics.drawString(this.font, this.font.plainSubstrByWidth(item.label, 96),
                x + 24, y + 5, textColor, false);
        String bonus = this.attributeBonus(item);
        graphics.drawString(this.font, this.font.plainSubstrByWidth(bonus, 100),
                x + 24, y + 18, 0xFF9BE0A0, false);
        if (this.draft.contains(item.key)) {
            graphics.fill(x + w - 12, y + 3, x + w - 3, y + 12, 0xFF33FF99);
        }
    }

    private String attributeBonus(StarGraph.Node item) {
        if (this.selectedAttribute == null) {
            return "";
        }
        for (StarGraph.Edge edge : this.graph.edges) {
            if (edge.from() == item && edge.to().key.equals(this.selectedAttribute)) {
                return edge.label();
            }
        }
        return "";
    }

    private void renderConsumables(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = this.canvasLeft();
        int right = this.canvasRight();
        graphics.fill(left, 26, right, this.bottom(), 0xFF0D1117);
        if (this.consumables.isEmpty()) {
            graphics.drawString(this.font, Tr.get("未识别到带永久描述的消耗品"), left + 12, 40, 0xFF888888, false);
            return;
        }
        int rowHeight = 22;
        int visible = Math.max(1, (this.bottom() - 30) / rowHeight);
        this.consumableScroll = Mth.clamp(this.consumableScroll, 0,
                Math.max(0, this.consumables.size() - visible));
        graphics.enableScissor(left, 26, right, this.bottom());
        for (int i = 0; i < visible; i++) {
            int index = this.consumableScroll + i;
            if (index >= this.consumables.size()) {
                break;
            }
            ConsumableScanner.Entry entry = this.consumables.get(index);
            int y = 32 + i * rowHeight;
            boolean hovered = mouseX >= left && mouseX < right && mouseY >= y && mouseY < y + rowHeight;
            if (hovered) {
                graphics.fill(left + 4, y - 2, right - 4, y + rowHeight - 4, 0x22FFFFFF);
            }
            graphics.renderItem(entry.stack(), left + 8, y);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(entry.stack().getHoverName().getString(), 140),
                    left + 28, y + 4, 0xFFFFFFFF, false);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(entry.reason(), 200),
                    left + 176, y + 4, 0xFF9BE0A0, false);
        }
        graphics.disableScissor();
    }

    private void renderDetail(GuiGraphics graphics) {
        int x = this.canvasRight();
        graphics.fill(x, 26, this.width, this.height, 0xCC10141B);
        if (this.showSummary) {
            this.renderSummary(graphics, x + 8);
            return;
        }
        StarGraph.Node node = this.selectedItem;
        if (node == null) {
            graphics.drawString(this.font, Tr.get("选择饰品查看详情"), x + 8, 34, 0xFF888888, false);
            if (this.selectedAttribute != null) {
                int count = this.graph.grouped.getOrDefault(this.selectedAttribute, List.of()).size();
                graphics.drawString(this.font, Tr.get("当前属性：") + count + Tr.get(" 件"),
                        x + 8, 48, 0xFF777777, false);
            }
            return;
        }
        graphics.renderItem(node.stack, x + 8, 32);
        graphics.drawString(this.font, this.font.plainSubstrByWidth(node.label, 180),
                x + 28, 34, 0xFFFFFFFF, false);
        graphics.drawString(this.font, this.font.plainSubstrByWidth(node.key, 200),
                x + 8, 54, 0xFF8FA0A8, false);
        int y = 70;
        try {
            for (var line : node.stack.getTooltipLines(this.minecraft.player,
                    net.minecraft.world.item.TooltipFlag.NORMAL)) {
                for (var wrapped : this.font.split(line, DETAIL - 20)) {
                    graphics.drawString(this.font, wrapped, x + 8, y, 0xFFCCCCCC, false);
                    y += 10;
                    if (y > this.height - 40) {
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (AccessoryOptimizer.isDisabled(node.stack)) {
            graphics.drawString(this.font, Tr.get("已禁用"), x + 8, this.height - 34, 0xFFFF8888, false);
        }
    }

    private void renderSummary(GuiGraphics graphics, int x) {
        if (this.draft.isEmpty()) {
            graphics.drawString(this.font, Tr.get("左键饰品加入草稿"), x, 34, 0xFF888888, false);
            return;
        }
        StarDraft.Summary summary = StarDraft.summarize(this.minecraft, this.graph, this.draft);
        int color = summary.confidence() == StarDraft.Confidence.HIGH ? 0xFF9BE0A0
                : summary.confidence() == StarDraft.Confidence.MEDIUM ? 0xFFFFD166 : 0xFFFF8888;
        graphics.drawString(this.font, Tr.get("置信度：") + summary.confidence(), x, 34, color, false);
        int y = 50;
        for (StarDraft.AttributeLine line : summary.lines()) {
            String text = line.label() + " ≈ " + String.format(java.util.Locale.ROOT, "%.1f", line.estimated());
            graphics.drawString(this.font, this.font.plainSubstrByWidth(text, DETAIL - 16), x, y, 0xFFCCCCCC, false);
            y += 11;
            if (!line.note().isBlank()) {
                graphics.drawString(this.font, " * " + line.note(), x, y, 0xFF888888, false);
                y += 10;
            }
            if (y > this.height - 70) {
                break;
            }
        }
        if (!summary.conflicts().isEmpty()) {
            graphics.drawString(this.font, Tr.get("槽位冲突："), x, y, 0xFFFF8888, false);
            y += 11;
            for (String conflict : summary.conflicts()) {
                graphics.drawString(this.font, " " + conflict, x, y, 0xFFFF8888, false);
                y += 10;
            }
        }
        graphics.drawString(this.font, Tr.get("≈ 未计服务端事件"), x, this.height - 34, 0xFF777777, false);
    }

    private void renderToolbar(GuiGraphics graphics) {
        int y = this.bottom();
        graphics.fill(0, y, this.width, this.height, 0xDD0B0D12);
        int x = 8;
        for (String id : this.draft) {
            StarGraph.Node node = this.graph.items.get(id);
            if (node == null) {
                continue;
            }
            graphics.renderItem(node.stack, x, y + 4);
            x += 20;
            if (x > this.width - 180) {
                break;
            }
        }
        graphics.drawString(this.font, Tr.get("草稿 ") + this.draft.size(), x + 4, y + 6, 0xFFB9D9C4, false);
        graphics.drawString(this.font, "≈ " + Tr.get("仅客户端可见数据"),
                this.width - 150, y + 6, 0xFF666666, false);
    }

    private void renderMenu(GuiGraphics graphics, int mouseX, int mouseY) {
        String[] entries = {Tr.get("加入/移出草稿"), Tr.get("禁用/启用"), Tr.get("复制注册名")};
        int w = 120;
        int h = entries.length * 14 + 6;
        int x = Math.min(this.menuX, this.width - w - 4);
        int y = Math.min(this.menuY, this.height - h - 4);
        graphics.fill(x, y, x + w, y + h, 0xFF141A24);
        graphics.fill(x, y, x + w, y + 1, 0xFF33FF99);
        for (int i = 0; i < entries.length; i++) {
            int rowY = y + 4 + i * 14;
            boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= rowY && mouseY < rowY + 14;
            if (hovered) {
                graphics.fill(x + 1, rowY, x + w - 1, rowY + 14, 0x33FFFFFF);
            }
            graphics.drawString(this.font, entries[i], x + 4, rowY + 3, 0xFFCCCCCC, false);
        }
    }

    private void markRecommended() {
        try {
            java.util.Set<String> attributes = com.blockfinder.BlockFinder.CONFIG.accessoryAttributes.isEmpty()
                    ? AccessoryOptimizer.allAttributeIds()
                    : new java.util.LinkedHashSet<>(com.blockfinder.BlockFinder.CONFIG.accessoryAttributes);
            var plan = AccessoryOptimizer.plan(this.minecraft, this.source, attributes,
                    com.blockfinder.BlockFinder.CONFIG.accessoryPrimary,
                    !com.blockfinder.BlockFinder.CONFIG.accessoryPlanCleared);
            this.recommended.clear();
            for (var row : plan.rows()) {
                if (!row.best().isEmpty()) {
                    this.recommended.add(AccessoryOptimizer.itemId(row.best()));
                }
            }
            this.setStatus(Tr.get("已标记推荐：") + this.recommended.size());
        } catch (Throwable ignored) {
        }
    }

    private StarGraph.Node cardAt(double mouseX, double mouseY) {
        if (this.selectedAttribute == null || mouseX < this.canvasLeft() || mouseX > this.canvasRight()) {
            return null;
        }
        List<StarGraph.Node> items = this.visibleItems();
        int cols = Math.max(1, (this.canvasRight() - this.canvasLeft() - 24) / (int) ((CARD_W + 10) * this.zoom));
        int spacingX = (int) ((CARD_W + 10) * this.zoom);
        int spacingY = (int) ((CARD_H + 8) * this.zoom);
        int originX = this.canvasLeft() + (this.canvasRight() - this.canvasLeft() - cols * spacingX) / 2
                + (int) this.panX;
        int originY = 40 + (int) this.panY;
        for (int i = 0; i < items.size(); i++) {
            int x = originX + (i % cols) * spacingX;
            int y = originY + (i / cols) * spacingY;
            if (mouseX >= x && mouseX < x + CARD_W * this.zoom
                    && mouseY >= y && mouseY < y + CARD_H * this.zoom) {
                return items.get(i);
            }
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (this.menuNode != null) {
            int w = 120;
            int h = 48;
            int x = Math.min(this.menuX, this.width - w - 4);
            int y = Math.min(this.menuY, this.height - h - 4);
            if (mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h) {
                int index = (int) ((mouseY - y - 4) / 14);
                StarGraph.Node node = this.menuNode;
                if (index == 0) {
                    if (!this.draft.remove(node.key)) {
                        this.draft.add(node.key);
                    }
                    this.showSummary = true;
                } else if (index == 1) {
                    AccessoryOptimizer.toggleDisabled(node.stack);
                } else if (index == 2 && this.minecraft != null) {
                    this.minecraft.keyboardHandler.setClipboard(node.key);
                    this.setStatus(Tr.get("已复制 ") + node.key);
                }
                this.menuNode = null;
                return true;
            }
            this.menuNode = null;
        }
        if (this.view == View.MAP && mouseX < RAIL && mouseY > 26) {
            List<StarGraph.Node> attrs = new ArrayList<>(this.graph.attributes.values());
            int index = this.railScroll + (int) ((mouseY - 48) / 20);
            if (index >= 0 && index < attrs.size()) {
                this.selectedAttribute = attrs.get(index).key;
                this.railScroll = Math.max(0, Math.min(this.railScroll, index));
                this.panX = 0;
                this.panY = 0;
                return true;
            }
            return false;
        }
        StarGraph.Node card = this.cardAt(mouseX, mouseY);
        if (card != null) {
            this.selectedItem = card;
            if (button == 1) {
                this.menuNode = card;
                this.menuX = (int) mouseX;
                this.menuY = (int) mouseY;
            } else if (button == 0) {
                if (!this.draft.remove(card.key)) {
                    this.draft.add(card.key);
                }
                this.showSummary = false;
            }
            return true;
        }
        this.dragging = true;
        this.dragX = mouseX;
        this.dragY = mouseY;
        this.lastDragX = mouseX;
        this.lastDragY = mouseY;
        this.velocityX = 0;
        this.velocityY = 0;
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.dragging) {
            this.velocityX = (float) (mouseX - this.lastDragX) * 0.35F;
            this.velocityY = (float) (mouseY - this.lastDragY) * 0.35F;
        }
        this.dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (this.dragging) {
            this.panX += (float) (mouseX - this.dragX);
            this.panY += (float) (mouseY - this.dragY);
            this.lastDragX = mouseX;
            this.lastDragY = mouseY;
            this.dragX = mouseX;
            this.dragY = mouseY;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseX < RAIL) {
            this.railScroll = Math.max(0, this.railScroll - (int) Math.signum(delta));
            return true;
        }
        if (this.view == View.CONSUMABLES) {
            this.consumableScroll = Math.max(0, this.consumableScroll - (int) Math.signum(delta));
            return true;
        }
        this.zoomTarget = Mth.clamp(this.zoomTarget + (float) Math.signum(delta) * 0.12F, 0.6F, 1.8F);
        return true;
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
