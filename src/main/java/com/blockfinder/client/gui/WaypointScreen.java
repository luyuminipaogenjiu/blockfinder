package com.blockfinder.client.gui;

import com.blockfinder.BlockFinder;
import com.blockfinder.client.EntityTracker;
import com.blockfinder.client.WaypointStore;
import com.blockfinder.util.Tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.List;

/** Saved waypoints: add, rename, track, delete, and stop tracking. */
public class WaypointScreen extends Screen {

    private static final int ROW = 20;

    private final Screen parent;
    private int scroll;
    private int selected = -1;
    private boolean draggingScroll;

    @Nullable
    private EditBox nameField;

    public WaypointScreen(Screen parent) {
        super(Component.literal(Tr.get("路点")));
        this.parent = parent;
    }

    private int listLeft() {
        return Math.max(12, this.width / 2 - 200);
    }

    private int listWidth() {
        return Math.min(400, this.width - 24);
    }

    @Override
    protected void init() {
        this.sortList();
        int left = this.listLeft();
        int width = this.listWidth();
        boolean compact = width < 380;
        this.nameField = new EditBox(this.font, left, 28, compact ? width : 110, 18,
                Component.literal(Tr.get("路点名称")));
        this.nameField.setMaxLength(32);
        this.nameField.setHint(Component.literal(Tr.get("路点名称")));
        this.addRenderableWidget(this.nameField);

        String addLabel = Tr.get("添加当前坐标");
        String renameLabel = Tr.get("重命名");
        String stopLabel = Tr.get("取消追踪");
        String sortLabel = BlockFinder.CONFIG.waypointSort == 1 ? Tr.get("排序：名称") : Tr.get("排序：距离");
        if (compact) {
            // Narrow window: second row of buttons instead of overflowing past the list.
            int buttonY = 52;
            int gap = 4;
            int buttonWidth = Math.max(48, (width - gap * 3) / 4);
            int x = left;
            this.addRenderableWidget(Button.builder(Component.literal(addLabel), b -> this.addCurrent())
                    .bounds(x, buttonY, buttonWidth, 18).build());
            x += buttonWidth + gap;
            this.addRenderableWidget(Button.builder(Component.literal(renameLabel), b -> this.renameSelected())
                    .bounds(x, buttonY, buttonWidth, 18).build());
            x += buttonWidth + gap;
            this.addRenderableWidget(Button.builder(Component.literal(stopLabel), b -> this.stopTracking())
                    .bounds(x, buttonY, buttonWidth, 18).build());
            x += buttonWidth + gap;
            this.addRenderableWidget(Button.builder(Component.literal(sortLabel), b -> {
                BlockFinder.CONFIG.waypointSort = (BlockFinder.CONFIG.waypointSort + 1) % 2;
                this.sortList();
                this.rebuildWidgets();
            }).bounds(x, buttonY, buttonWidth, 18).build());
        } else {
            this.addRenderableWidget(Button.builder(Component.literal(addLabel), b -> this.addCurrent())
                    .bounds(left + 114, 28, 66, 18).build());
            this.addRenderableWidget(Button.builder(Component.literal(renameLabel), b -> this.renameSelected())
                    .bounds(left + 184, 28, 56, 18).build());
            this.addRenderableWidget(Button.builder(Component.literal(stopLabel), b -> this.stopTracking())
                    .bounds(left + 244, 28, 68, 18).build());
            this.addRenderableWidget(Button.builder(Component.literal(sortLabel), b -> {
                BlockFinder.CONFIG.waypointSort = (BlockFinder.CONFIG.waypointSort + 1) % 2;
                this.sortList();
                this.rebuildWidgets();
            }).bounds(left + 316, 28, 60, 18).build());
        }

        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), b -> this.onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
    }

    private int listTop() {
        return this.listWidth() < 380 ? 76 : 54;
    }

    private int listBottom() {
        return this.height - 36;
    }

    private int visibleRows() {
        return Math.max(1, (this.listBottom() - this.listTop()) / ROW);
    }

    private int maxScroll() {
        return Math.max(0, WaypointStore.list().size() - this.visibleRows());
    }

    private void updateScrollFromMouse(double mouseY) {
        int trackH = this.listBottom() - this.listTop();
        int thumbH = Math.max(12, trackH * this.visibleRows() / Math.max(1, WaypointStore.list().size()));
        int usable = Math.max(1, trackH - thumbH);
        int y = (int) (mouseY - this.listTop() - thumbH / 2.0);
        this.scroll = Mth.clamp((int) Math.round(y * (double) this.maxScroll() / usable), 0, this.maxScroll());
    }

    private void renderScrollbar(GuiGraphics graphics, int left, int width, int top, int bottom) {
        int max = this.maxScroll();
        if (max <= 0) {
            return;
        }
        int x = left + width + 2;
        int trackH = bottom - top;
        int thumbH = Math.max(12, trackH * this.visibleRows() / Math.max(1, WaypointStore.list().size()));
        int thumbY = top + (int) ((trackH - thumbH) * (this.scroll / (double) max));
        graphics.fill(x, top, x + 4, bottom, 0x33FFFFFF);
        graphics.fill(x, thumbY, x + 4, thumbY + thumbH, 0xCCCCCCCC);
    }

    private void addCurrent() {
        if (this.minecraft == null || this.minecraft.player == null) {
            return;
        }
        String dimension = this.minecraft.level == null ? ""
                : this.minecraft.level.dimension().location().toString();
        var pos = this.minecraft.player.blockPosition();
        String typed = this.nameField == null ? "" : this.nameField.getValue().trim();
        String name = typed.isEmpty() ? Tr.get("路点") + " " + (WaypointStore.list().size() + 1) : typed;
        WaypointStore.add(new WaypointStore.Waypoint(name, dimension, pos.getX(), pos.getY(), pos.getZ()));
        if (this.nameField != null) {
            this.nameField.setValue("");
        }
    }

    private void renameSelected() {
        if (this.nameField == null) {
            return;
        }
        String typed = this.nameField.getValue().trim();
        if (typed.isEmpty() || this.selected < 0 || this.selected >= WaypointStore.list().size()) {
            return;
        }
        WaypointStore.rename(this.selected, typed);
        this.nameField.setValue("");
    }

    private void sortList() {
        List<WaypointStore.Waypoint> list = WaypointStore.list();
        if (BlockFinder.CONFIG.waypointSort == 1) {
            list.sort(Comparator.comparing(waypoint -> waypoint.name, String.CASE_INSENSITIVE_ORDER));
            WaypointStore.markDirty();
            return;
        }
        String dimension = this.currentDimension();
        var player = this.minecraft == null ? null : this.minecraft.player;
        list.sort(Comparator.<WaypointStore.Waypoint>comparingDouble(waypoint -> {
            if (player == null || !dimension.equals(waypoint.dimension)) {
                return Double.MAX_VALUE;
            }
            return player.distanceToSqr(waypoint.x + 0.5, waypoint.y, waypoint.z + 0.5);
        }).thenComparing(waypoint -> waypoint.name, String.CASE_INSENSITIVE_ORDER));
        WaypointStore.markDirty();
    }

    private String currentDimension() {
        return this.minecraft == null || this.minecraft.level == null
                ? "" : this.minecraft.level.dimension().location().toString();
    }

    private String distanceText(WaypointStore.Waypoint waypoint) {
        if (!this.currentDimension().equals(waypoint.dimension) || this.minecraft == null
                || this.minecraft.player == null) {
            return Tr.get("异界");
        }
        double distance = Math.sqrt(this.minecraft.player.distanceToSqr(
                waypoint.x + 0.5, waypoint.y, waypoint.z + 0.5));
        return Math.round(distance) + "m";
    }

    private void stopTracking() {
        EntityTracker.INSTANCE.clear();
    }

    private void delete(int index) {
        List<WaypointStore.Waypoint> list = WaypointStore.list();
        if (index < 0 || index >= list.size()) {
            return;
        }
        WaypointStore.Waypoint waypoint = list.get(index);
        String key = EntityTracker.waypointKey(waypoint.dimension, waypoint.x, waypoint.y, waypoint.z);
        WaypointStore.remove(index);
        // If this waypoint was the tracked one, stop tracking as well.
        if (EntityTracker.INSTANCE.isWaypoint() && key.equals(EntityTracker.INSTANCE.waypointKey())) {
            EntityTracker.INSTANCE.clear();
        }
        if (this.selected >= list.size()) {
            this.selected = list.size() - 1;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        int left = this.listLeft();
        int width = this.listWidth();
        int top = this.listTop();
        int bottom = this.height - 36;
        List<WaypointStore.Waypoint> list = WaypointStore.list();
        String trackedKey = EntityTracker.INSTANCE.isWaypoint() ? EntityTracker.INSTANCE.waypointKey() : "";

        graphics.drawCenteredString(this.font, Tr.get("路点") + "  " + list.size(), this.width / 2, 10, 0xFFFFFFFF);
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
            WaypointStore.Waypoint waypoint = list.get(index);
            int y = top + i * ROW;
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            boolean isTracked = EntityTracker.waypointKey(waypoint.dimension, waypoint.x, waypoint.y, waypoint.z)
                    .equals(trackedKey);
            int background = index == this.selected ? 0xFF37474F : (hovered ? 0x33FFFFFF : 0x22000000);
            graphics.fill(left, y, left + width, y + ROW - 1, background);

            String name = this.font.plainSubstrByWidth(waypoint.name, width - 260);
            graphics.drawString(this.font, (isTracked ? "◎ " : "") + name, left + 4, y + 6,
                    isTracked ? 0xFF66E0FF : 0xFFFFFFFF, false);
            String distance = this.distanceText(waypoint);
            graphics.drawString(this.font, distance, left + width - 252, y + 6,
                    Tr.get("异界").equals(distance) ? 0xFF8FA0A8 : 0xFF9BE0A0, false);
            String where = waypoint.x + ", " + waypoint.y + ", " + waypoint.z;
            graphics.drawString(this.font, this.font.plainSubstrByWidth(where, 92), left + width - 196, y + 6,
                    0xFFB9D9C4, false);

            int trackX = left + width - 96;
            graphics.fill(trackX, y + 2, trackX + 44, y + 16, 0xFF2F4A6B);
            graphics.drawCenteredString(this.font, Tr.get("追踪"), trackX + 22, y + 5, 0xFFE6F0FF);

            int deleteX = left + width - 44;
            graphics.fill(deleteX, y + 2, deleteX + 18, y + 16, 0xFF6B2F2F);
            graphics.drawCenteredString(this.font, "x", deleteX + 9, y + 5, 0xFFFFDADA);
        }
        graphics.disableScissor();

        this.renderScrollbar(graphics, left, width, top, bottom);

        if (list.isEmpty()) {
            graphics.drawCenteredString(this.font, Tr.get("还没有路点：点「添加当前坐标」，或在群系详情里追踪坐标"),
                    left + width / 2, top + 10, 0xFF888888);
        }
        graphics.drawString(this.font, Tr.get("点行选中后可重命名；点「追踪」设为当前路点；P 键取消追踪"),
                left, this.height - 24, 0xFF777777, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int left = this.listLeft();
            int width = this.listWidth();
            int top = this.listTop();
            int trackX = left + width + 2;
            if (this.maxScroll() > 0 && mouseX >= trackX - 1 && mouseX < trackX + 5
                    && mouseY >= top && mouseY <= this.listBottom()) {
                this.draggingScroll = true;
                this.updateScrollFromMouse(mouseY);
                return true;
            }
            List<WaypointStore.Waypoint> list = WaypointStore.list();
            int visible = this.visibleRows();
            if (mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + visible * ROW) {
                int index = this.scroll + (int) ((mouseY - top) / ROW);
                if (index >= 0 && index < list.size()) {
                    WaypointStore.Waypoint waypoint = list.get(index);
                    if (mouseX >= left + width - 44) {
                        this.delete(index);
                        return true;
                    }
                    if (mouseX >= left + width - 100) {
                        EntityTracker.INSTANCE.trackWaypoint(
                                new Vec3(waypoint.x + 0.5, waypoint.y, waypoint.z + 0.5),
                                waypoint.name, waypoint.dimension);
                        this.onClose();
                        return true;
                    }
                    this.selected = index;
                    if (this.nameField != null) {
                        this.nameField.setValue(waypoint.name);
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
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
        int visible = Math.max(1, (this.height - 36 - this.listTop()) / ROW);
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0,
                Math.max(0, WaypointStore.list().size() - visible));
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
