package com.blockfinder.client.gui;

import com.blockfinder.util.Tr;

import com.blockfinder.BlockFinder;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** Drag the HUD sample around to set a free offset, and scale it. */
public class HudLayoutScreen extends Screen {

    private final Screen parent;
    private boolean dragging;
    private double dragStartX;
    private double dragStartY;
    private int offsetStartX;
    private int offsetStartY;

    public HudLayoutScreen(Screen parent) {
        super(Component.literal(Tr.get("HUD 布局")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.clampOffsets();
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("重置位置")), button -> {
            BlockFinder.CONFIG.hudOffsetX = 0;
            BlockFinder.CONFIG.hudOffsetY = 0;
            BlockFinder.CONFIG.hudScale = 1.0F;
            this.clampOffsets();
            BlockFinder.CONFIG.save();
            this.rebuildWidgets();
        }).bounds(this.width / 2 - 150, this.height - 30, 80, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width / 2 + 30, this.height - 30, 80, 20).build());

        SettingSlider slider = new SettingSlider(this.width / 2 - 70, this.height - 56, 140, 18,
                0.5, 2.0, 0.05, BlockFinder.CONFIG.hudScale);
        slider.formatter(value -> Component.literal(Tr.get("缩放 ") + String.format(java.util.Locale.ROOT, "%.2f", value)));
        slider.onChanged(value -> {
            BlockFinder.CONFIG.hudScale = value.floatValue();
            this.clampOffsets();
            BlockFinder.CONFIG.save();
        });
        this.addRenderableWidget(slider);
    }

    /** Corner anchor and box size, without the free offset. */
    private int[] anchorAndSize() {
        float scale = Mth.clamp(BlockFinder.CONFIG.hudScale, 0.5F, 2.0F);
        int textWidth = com.blockfinder.client.ClientEvents.hudTextWidth();
        int textHeight = com.blockfinder.client.ClientEvents.hudTextHeight();
        int boxWidth = (int) ((textWidth > 0 ? textWidth : 150) * scale);
        int boxHeight = (int) ((textHeight > 0 ? textHeight : 36) * scale);
        int corner = BlockFinder.CONFIG.hudCorner;
        int x = (corner % 2 == 1) ? this.width - boxWidth - 6 : 6;
        int y = (corner >= 2) ? this.height - boxHeight - 8 : 6;
        return new int[]{x, y, boxWidth, boxHeight};
    }

    private int[] base() {
        int[] anchor = anchorAndSize();
        return new int[]{anchor[0] + BlockFinder.CONFIG.hudOffsetX, anchor[1] + BlockFinder.CONFIG.hudOffsetY,
                anchor[2], anchor[3]};
    }

    /** Keeps the HUD fully on screen: clamps the free offset to the usable area. */
    private void clampOffsets() {
        int[] anchor = anchorAndSize();
        int minX = -anchor[0] + 2;
        int maxX = this.width - anchor[2] - anchor[0] - 2;
        int minY = -anchor[1] + 2;
        int maxY = this.height - anchor[3] - anchor[1] - 2;
        BlockFinder.CONFIG.hudOffsetX = Mth.clamp(BlockFinder.CONFIG.hudOffsetX, Math.min(minX, maxX), Math.max(minX, maxX));
        BlockFinder.CONFIG.hudOffsetY = Mth.clamp(BlockFinder.CONFIG.hudOffsetY, Math.min(minY, maxY), Math.max(minY, maxY));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        int[] box = base();
        graphics.drawCenteredString(this.font, Tr.get("HUD 布局：拖动下面的示例框，滚轮/滑块可缩放"), this.width / 2, 12, 0xFFFFFFFF);
        graphics.fill(box[0], box[1], box[0] + box[2], box[1] + box[3], 0x66000000);
        graphics.fill(box[0], box[1], box[0] + 2, box[1] + box[3], 0xFF33FF99);

        float scale = Mth.clamp(BlockFinder.CONFIG.hudScale, 0.5F, 2.0F);
        graphics.pose().pushPose();
        graphics.pose().scale(scale, scale, 1.0F);
        int tx = (int) ((box[0] + 4) / scale);
        int ty = (int) ((box[1] + 4) / scale);
        graphics.drawString(this.font, Tr.get("方块搜索器  方块×12  实体×3"), tx, ty, 0xFFFFEE88, true);
        graphics.drawString(this.font, Tr.get("↗ 最近 钻石矿 12m"), tx, ty + 12, 0xFFFFC46B, true);
        graphics.drawString(this.font, Tr.get("◎ 追踪 僵尸 8m"), tx, ty + 24, 0xFF66E0FF, true);
        graphics.pose().popPose();

        graphics.drawString(this.font, Tr.get("拖动示例框即可调整位置；关闭后生效"),
                this.width / 2 - 150, this.height - 74, 0xFF777777, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int[] box = base();
        if (button == 0 && mouseX >= box[0] && mouseX <= box[0] + box[2]
                && mouseY >= box[1] && mouseY <= box[1] + box[3]) {
            this.dragging = true;
            this.dragStartX = mouseX;
            this.dragStartY = mouseY;
            this.offsetStartX = BlockFinder.CONFIG.hudOffsetX;
            this.offsetStartY = BlockFinder.CONFIG.hudOffsetY;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.dragging) {
            BlockFinder.CONFIG.hudOffsetX = this.offsetStartX + (int) Math.round(mouseX - this.dragStartX);
            BlockFinder.CONFIG.hudOffsetY = this.offsetStartY + (int) Math.round(mouseY - this.dragStartY);
            this.clampOffsets();
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.dragging) {
            this.dragging = false;
            BlockFinder.CONFIG.save();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public void onClose() {
        BlockFinder.CONFIG.save();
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
