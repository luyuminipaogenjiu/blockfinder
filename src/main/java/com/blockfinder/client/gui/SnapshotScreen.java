package com.blockfinder.client.gui;

import com.blockfinder.client.accessory.AccessoryOptimizer;
import com.blockfinder.client.accessory.SnapshotStore;
import com.blockfinder.search.Pinyin;
import com.blockfinder.util.Tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Editable table of every accessory captured into the storage snapshot. */
public class SnapshotScreen extends Screen {

    private static final int ROW = 18;

    private final Screen parent;
    private final List<ItemStack> all = new ArrayList<>();
    private final List<ItemStack> filtered = new ArrayList<>();
    private int scroll;
    private int selected = -1;
    private int sortMode;
    private long lastFilterAt;
    private boolean filterPending;
    private String query = "";
    private String status = "";
    private long statusUntil;
    private EditBox searchField;
    private EditBox idField;

    public SnapshotScreen(Screen parent) {
        super(Component.literal(Tr.get("饰品快照")));
        this.parent = parent;
        this.reload();
    }

    private void reload() {
        this.all.clear();
        this.all.addAll(SnapshotStore.stacks());
        this.selected = -1;
        this.filter();
    }

    private void filter() {
        this.filtered.clear();
        String q = this.query.trim().toLowerCase();
        for (ItemStack stack : this.all) {
            String name = stack.getHoverName().getString();
            String id = AccessoryOptimizer.itemId(stack);
            if (q.isEmpty() || name.toLowerCase().contains(q) || id.toLowerCase().contains(q)
                    || Pinyin.toPinyin(name).contains(q)) {
                this.filtered.add(stack);
            }
        }
        this.scroll = Mth.clamp(this.scroll, 0, Math.max(0, this.filtered.size() - this.visible()));
    }

    private int visible() {
        return Math.max(1, (this.bottom() - this.top() - 4) / ROW);
    }

    private int left() {
        return Math.max(12, this.width / 2 - 230);
    }

    private int width() {
        return Math.min(460, this.width - 24);
    }

    private int top() {
        return 82;
    }

    private int bottom() {
        return this.height - 40;
    }

    @Override
    protected void init() {
        int left = this.left();
        int width = this.width();
        this.searchField = new EditBox(this.font, left, 26, width - 200, 18, Component.literal(Tr.get("搜索")));
        this.searchField.setMaxLength(64);
        this.searchField.setHint(Component.literal(Tr.get("名称 / ID / 拼音")));
        this.searchField.setResponder(value -> {
            this.query = value;
            this.filter();
        });
        this.addRenderableWidget(this.searchField);
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("复制全部")), button -> {
            StringBuilder text = new StringBuilder("id\tname\tslots\n");
            for (ItemStack stack : this.filtered) {
                text.append(AccessoryOptimizer.itemId(stack)).append('\t')
                        .append(stack.getHoverName().getString()).append('\t')
                        .append(slotsOf(stack)).append('\n');
            }
            if (this.minecraft != null) {
                this.minecraft.keyboardHandler.setClipboard(text.toString());
            }
            this.setStatus(Tr.get("已复制 ") + this.filtered.size() + Tr.get(" 条"));
        }).bounds(left + width - 194, 26, 64, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("清空")), button -> {
            SnapshotStore.clear();
            this.reload();
            this.setStatus(Tr.get("快照已清空"));
        }).bounds(left + width - 126, 26, 54, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(left + width - 68, 26, 62, 18).build());

        this.idField = new EditBox(this.font, left, 48, width - 234, 18, Component.literal(Tr.get("注册名")));
        this.idField.setMaxLength(128);
        this.idField.setHint(Component.literal(Tr.get("模组:物品 注册名")));
        this.addRenderableWidget(this.idField);
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("添加")), button -> {
            String id = this.idField.getValue().trim();
            if (id.isEmpty()) {
                return;
            }
            if (SnapshotStore.add(id)) {
                this.reload();
                this.setStatus(Tr.get("已添加 ") + id);
            } else {
                this.setStatus(Tr.get("添加失败（ID 无效或不是饰品）"));
            }
        }).bounds(left + width - 228, 48, 54, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("保存修改")), button -> {
            if (this.selected < 0 || this.selected >= this.filtered.size()) {
                return;
            }
            String newId = this.idField.getValue().trim();
            String oldId = AccessoryOptimizer.itemId(this.filtered.get(this.selected));
            if (newId.isEmpty()) {
                return;
            }
            if (SnapshotStore.replace(oldId, newId)) {
                this.reload();
                this.setStatus(Tr.get("已修改为 ") + newId);
            } else {
                this.setStatus(Tr.get("修改失败（ID 无效）"));
            }
        }).bounds(left + width - 168, 48, 54, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("删除")), button -> this.deleteSelected())
                .bounds(left + width - 110, 48, 46, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("复制 ID")), button -> this.copySelected())
                .bounds(left + width - 60, 48, 54, 18).build());
    }

    private void setStatus(String text) {
        this.status = text;
        this.statusUntil = System.currentTimeMillis() + 3000L;
    }

    private void deleteSelected() {
        if (this.selected < 0 || this.selected >= this.filtered.size()) {
            return;
        }
        String id = AccessoryOptimizer.itemId(this.filtered.get(this.selected));
        SnapshotStore.remove(id);
        this.reload();
        this.setStatus(Tr.get("已删除 ") + id);
    }

    private void copySelected() {
        if (this.selected < 0 || this.selected >= this.filtered.size()) {
            return;
        }
        String id = AccessoryOptimizer.itemId(this.filtered.get(this.selected));
        if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(id);
        }
        this.setStatus(Tr.get("已复制 ") + id);
    }

    private String slotsOf(ItemStack stack) {
        StringBuilder slots = new StringBuilder();
        AccessoryOptimizer.slotBonus(stack, this.minecraft == null ? null : this.minecraft.player)
                .forEach((slot, amount) -> {
                    if (slots.length() > 0) {
                        slots.append(' ');
                    }
                    slots.append('+').append(amount).append(' ').append(slot);
                });
        return slots.toString();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        int left = this.left();
        int width = this.width();
        graphics.drawString(this.font, Tr.get("饰品快照 ") + this.filtered.size() + " / " + this.all.size(),
                left, 10, 0xFFFFFFFF, false);
        graphics.drawString(this.font, Tr.get("名称"), left + 22, this.top() - 12, 0xFFB9D9C4, false);
        graphics.drawString(this.font, Tr.get("注册名"), left + 150, this.top() - 12, 0xFFB9D9C4, false);
        graphics.drawString(this.font, Tr.get("加槽位"), left + width - 92, this.top() - 12, 0xFFB9D9C4, false);
        graphics.fill(left - 2, this.top() - 2, left + width + 2, this.bottom(), 0x66000000);
        graphics.enableScissor(left, this.top(), left + width, this.bottom());
        int visible = this.visible();
        for (int i = 0; i < visible; i++) {
            int index = this.scroll + i;
            if (index >= this.filtered.size()) {
                break;
            }
            ItemStack stack = this.filtered.get(index);
            int y = this.top() + i * ROW;
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            UiTheme.row(graphics, left, left + width, y - 1, ROW, hovered, index == this.selected);
            graphics.renderItem(stack, left + 2, y);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(stack.getHoverName().getString(), 122),
                    left + 22, y + 4, 0xFFFFFFFF, false);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(AccessoryOptimizer.itemId(stack), 142),
                    left + 150, y + 4, 0xFF9BB8D9, false);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(this.slotsOf(stack), 86),
                    left + width - 92, y + 4, 0xFF9BE0A0, false);
        }
        graphics.disableScissor();
        if (!this.status.isEmpty() && System.currentTimeMillis() < this.statusUntil) {
            graphics.drawString(this.font, this.status, left, this.bottom() + 6, 0xFFB9D9C4, false);
        }
        graphics.drawString(this.font, Tr.get("左键选中 · 右键删除 · 双击/复制 ID"),
                left, this.bottom() + 18, 0xFF777777, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (mouseX >= this.left() && mouseX < this.left() + this.width()
                && mouseY >= this.top() && mouseY < this.bottom()) {
            int index = this.scroll + (int) ((mouseY - this.top()) / ROW);
            if (index >= 0 && index < this.filtered.size()) {
                this.selected = index;
                if (button == 1) {
                    this.deleteSelected();
                    return true;
                }
                this.idField.setValue(AccessoryOptimizer.itemId(this.filtered.get(index)));
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0,
                Math.max(0, this.filtered.size() - this.visible()));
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
