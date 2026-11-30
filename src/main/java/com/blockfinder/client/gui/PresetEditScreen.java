package com.blockfinder.client.gui;

import com.blockfinder.BlockFinder;
import com.blockfinder.BlockFinderConfig;
import com.blockfinder.search.BlockFilter;
import com.blockfinder.search.EntityFilter;
import com.blockfinder.util.Tr;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Editor for one named target preset. Unlike the old "save the current list" flow this lets the
 * player build a preset by hand: type any block/entity id (tags and properties included), switch
 * between blocks and entities, import the current tracking lists, and remove single rows.
 */
public class PresetEditScreen extends Screen {

    private static final int ROW = 18;

    private final Screen parent;
    private final int editIndex;
    private final BlockFinderConfig.Preset preset;
    private final Map<String, ItemStack> iconCache = new HashMap<>();
    private final List<Row> rows = new ArrayList<>();

    private EditBox nameField;
    private EditBox idField;
    private boolean blockMode = true;
    private int scroll;
    private int left;
    private int panelWidth;
    private int listTop;
    private int listBottom;
    private String status = "";
    private long statusUntil;

    private record Row(boolean block, String id) {
    }

    private PresetEditScreen(Screen parent, int editIndex, BlockFinderConfig.Preset preset) {
        super(Component.literal(Tr.get(editIndex >= 0 ? "编辑预设" : "新建预设")));
        this.parent = parent;
        this.editIndex = editIndex;
        this.preset = preset;
    }

    public static PresetEditScreen create(Screen parent) {
        return new PresetEditScreen(parent, -1, new BlockFinderConfig.Preset(""));
    }

    public static PresetEditScreen create(Screen parent, List<String> blocks, List<String> entities) {
        BlockFinderConfig.Preset preset = new BlockFinderConfig.Preset("");
        preset.blocks = new ArrayList<>(blocks);
        preset.entities = new ArrayList<>(entities);
        return new PresetEditScreen(parent, -1, preset);
    }

    public static PresetEditScreen edit(Screen parent, int index) {
        List<BlockFinderConfig.Preset> presets = BlockFinder.CONFIG.presets;
        if (index < 0 || index >= presets.size()) {
            return create(parent);
        }
        BlockFinderConfig.Preset source = presets.get(index);
        BlockFinderConfig.Preset copy = new BlockFinderConfig.Preset(source.name);
        copy.blocks = new ArrayList<>(source.blocks);
        copy.entities = new ArrayList<>(source.entities);
        return new PresetEditScreen(parent, index, copy);
    }

    @Override
    protected void init() {
        int screenWidth = this.width;
        this.panelWidth = Math.min(screenWidth - 24, 440);
        this.left = (screenWidth - this.panelWidth) / 2;
        this.listTop = 84;
        this.listBottom = Math.max(this.listTop + ROW * 2, this.height - 58);

        this.nameField = new EditBox(this.font, this.left, 28, this.panelWidth, 18,
                Component.literal(Tr.get("预设名称")));
        this.nameField.setMaxLength(40);
        this.nameField.setValue(this.preset.name);
        this.nameField.setHint(Component.literal(Tr.get("预设名称（留空自动命名）")));
        this.addRenderableWidget(this.nameField);

        int typeWidth = 48;
        int addWidth = 52;
        int gap = 4;
        int idWidth = this.panelWidth - typeWidth - addWidth - gap * 2;
        this.idField = new EditBox(this.font, this.left, 52, idWidth, 18,
                Component.literal(Tr.get("目标 ID")));
        this.idField.setMaxLength(120);
        this.idField.setHint(Component.literal(Tr.get("方块/生物 ID，例如 minecraft:stone")));
        this.addRenderableWidget(this.idField);
        this.addRenderableWidget(Button.builder(typeLabel(), button -> {
            this.blockMode = !this.blockMode;
            button.setMessage(typeLabel());
        }).bounds(this.left + idWidth + gap, 52, typeWidth, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("添加")), button -> this.addId())
                .bounds(this.left + idWidth + gap + typeWidth + gap, 52, addWidth, 18).build());

        int footerY = this.height - 30;
        int footerGap = 6;
        int footerWidth = (this.panelWidth - footerGap * 3) / 4;
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("导入当前列表")),
                        button -> this.importCurrentLists())
                .bounds(this.left, footerY, footerWidth, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("清空")), button -> this.clearAll())
                .bounds(this.left + footerWidth + footerGap, footerY, footerWidth, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("保存")), button -> this.save())
                .bounds(this.left + (footerWidth + footerGap) * 2, footerY, footerWidth, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("取消")), button -> this.onClose())
                .bounds(this.left + (footerWidth + footerGap) * 3, footerY, footerWidth, 20).build());
    }

    private Component typeLabel() {
        return Component.literal(this.blockMode ? Tr.get("方块") : Tr.get("生物"));
    }

    private List<String> activeList() {
        return this.blockMode ? this.preset.blocks : this.preset.entities;
    }

    private void addId() {
        String typed = this.idField == null ? "" : this.idField.getValue().trim();
        if (typed.isEmpty()) {
            return;
        }
        if (this.blockMode) {
            BlockFilter filter = BlockFilter.parse(typed);
            if (!filter.isValid()) {
                this.showStatus(filter.getError());
                return;
            }
        } else {
            EntityFilter filter = EntityFilter.parse(typed);
            if (!filter.isValid()) {
                this.showStatus(filter.getError());
                return;
            }
        }
        if (contains(this.activeList(), typed)) {
            this.showStatus(Tr.get("已在预设：") + typed);
            return;
        }
        this.activeList().add(typed);
        this.idField.setValue("");
        this.scroll = Math.max(0, this.rowCount() - this.visibleRows());
        this.showStatus(Tr.get("已添加：") + typed);
    }

    private void importCurrentLists() {
        int added = 0;
        for (BlockFinderConfig.TargetEntry entry : BlockFinder.CONFIG.blocks) {
            if (addUnique(this.preset.blocks, entry.id)) {
                added++;
            }
        }
        for (BlockFinderConfig.TargetEntry entry : BlockFinder.CONFIG.entities) {
            if (addUnique(this.preset.entities, entry.id)) {
                added++;
            }
        }
        this.showStatus(Tr.get("已导入当前列表：") + added + Tr.get(" 个"));
    }

    private void clearAll() {
        this.preset.blocks.clear();
        this.preset.entities.clear();
        this.scroll = 0;
        this.showStatus(Tr.get("已清空预设内容"));
    }

    private void save() {
        String name = this.nameField == null ? "" : this.nameField.getValue().trim();
        if (name.isEmpty()) {
            name = Tr.get("预设 ") + (BlockFinder.CONFIG.presets.size() + 1);
        }
        String unique = name;
        int suffix = 2;
        while (this.nameTaken(unique)) {
            unique = name + " (" + suffix + ")";
            suffix++;
        }
        this.preset.name = unique;
        if (this.editIndex >= 0 && this.editIndex < BlockFinder.CONFIG.presets.size()) {
            BlockFinder.CONFIG.presets.set(this.editIndex, this.preset);
        } else {
            BlockFinder.CONFIG.presets.add(this.preset);
        }
        BlockFinder.CONFIG.save();
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    private boolean nameTaken(String name) {
        List<BlockFinderConfig.Preset> presets = BlockFinder.CONFIG.presets;
        for (int i = 0; i < presets.size(); i++) {
            if (i != this.editIndex && presets.get(i).name.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(List<String> list, String id) {
        for (String existing : list) {
            if (existing.equalsIgnoreCase(id)) {
                return true;
            }
        }
        return false;
    }

    private static boolean addUnique(List<String> list, String id) {
        if (id == null || id.isBlank() || contains(list, id)) {
            return false;
        }
        list.add(id);
        return true;
    }

    private void showStatus(String text) {
        this.status = text == null ? "" : text;
        this.statusUntil = System.currentTimeMillis() + 2500L;
    }

    private void rebuildRows() {
        this.rows.clear();
        for (String id : this.preset.blocks) {
            this.rows.add(new Row(true, id));
        }
        for (String id : this.preset.entities) {
            this.rows.add(new Row(false, id));
        }
    }

    private int rowCount() {
        return this.preset.blocks.size() + this.preset.entities.size();
    }

    private int visibleRows() {
        return Math.max(1, (this.listBottom - this.listTop) / ROW);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        String title = Tr.get(this.editIndex >= 0 ? "编辑预设" : "新建预设");
        graphics.drawCenteredString(this.font, title, this.left + this.panelWidth / 2, 10, 0xFFFFFFFF);
        if (System.currentTimeMillis() < this.statusUntil && !this.status.isEmpty()) {
            graphics.drawString(this.font, this.status, this.left, 10, 0xFF9BE0A0, false);
        }
        graphics.drawString(this.font,
                Tr.get("方块 ") + this.preset.blocks.size() + Tr.get(" / 生物 ") + this.preset.entities.size()
                        + Tr.get("（点右侧 x 删除）"),
                this.left, this.listTop - 12, 0xFFB9D9C4, false);
        graphics.fill(this.left - 2, this.listTop - 2, this.left + this.panelWidth + 2, this.listBottom, 0x66000000);

        this.rebuildRows();
        int visible = this.visibleRows();
        this.scroll = Mth.clamp(this.scroll, 0, Math.max(0, this.rows.size() - visible));
        graphics.enableScissor(this.left, this.listTop, this.left + this.panelWidth, this.listBottom);
        for (int i = 0; i < visible; i++) {
            int index = this.scroll + i;
            if (index >= this.rows.size()) {
                break;
            }
            Row row = this.rows.get(index);
            int y = this.listTop + i * ROW;
            boolean hovered = mouseX >= this.left && mouseX < this.left + this.panelWidth
                    && mouseY >= y && mouseY < y + ROW;
            UiTheme.row(graphics, this.left, this.left + this.panelWidth, y, ROW - 1, hovered, false);
            if (row.block()) {
                ItemStack icon = this.iconCache.computeIfAbsent(row.id(), BlockFilter::iconOf);
                if (!icon.isEmpty()) {
                    graphics.renderItem(icon, this.left + 3, y + 1);
                } else {
                    graphics.fill(this.left + 4, y + 2, this.left + 18, y + 16,
                            0xFF000000 | (Math.abs(row.id().hashCode()) & 0x5F5F5F));
                }
            } else {
                graphics.fill(this.left + 4, y + 2, this.left + 18, y + 16, 0xFF2F4A6B);
                graphics.drawCenteredString(this.font, "E", this.left + 11, y + 5, 0xFFE6F0FF);
            }
            graphics.drawString(this.font, row.block() ? Tr.get("方块") : Tr.get("生物"),
                    this.left + 22, y + 5, 0xFF8FE3B0, false);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(row.id(), this.panelWidth - 120),
                    this.left + 52, y + 5, 0xFFFFFFFF, false);
            int x = this.left + this.panelWidth - 22;
            graphics.fill(x, y + 2, x + 16, y + 15, 0xFF6B2F2F);
            graphics.drawCenteredString(this.font, "x", x + 8, y + 4, 0xFFFFDADA);
        }
        graphics.disableScissor();

        if (this.rows.isEmpty()) {
            graphics.drawString(this.font, Tr.get("预设内容为空：在上面输入 ID 后点「添加」"),
                    this.left + 4, this.listTop + 4, 0xFF888888, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseX >= this.left && mouseX < this.left + this.panelWidth
                && mouseY >= this.listTop && mouseY < this.listBottom) {
            int index = this.scroll + (int) ((mouseY - this.listTop) / ROW);
            if (index >= 0 && index < this.rows.size()) {
                Row row = this.rows.get(index);
                if (mouseX >= this.left + this.panelWidth - 24) {
                    if (row.block()) {
                        this.preset.blocks.remove(row.id());
                    } else {
                        this.preset.entities.remove(row.id());
                    }
                    this.showStatus(Tr.get("已移除：") + row.id());
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0,
                Math.max(0, this.rowCount() - this.visibleRows()));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.idField != null && this.idField.isFocused()
                && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            this.addId();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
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
