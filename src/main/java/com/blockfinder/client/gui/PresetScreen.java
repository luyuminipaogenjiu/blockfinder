package com.blockfinder.client.gui;

import com.blockfinder.util.Tr;

import com.blockfinder.BlockFinder;
import com.blockfinder.BlockFinderConfig;
import com.blockfinder.client.ClientEvents;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Named bundles of targets, plus clipboard import/export so a setup can be moved between
 * worlds or shared with someone else.
 */
public class PresetScreen extends Screen {

    private static final int ROW_HEIGHT = 18;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final FinderScreen parent;
    private int selected = -1;
    private int scroll;
    private int listLeft = 16;
    private int listWidth;
    private int listTop = 54;
    private int listBottom;
    private int rightLeft;
    private int rightWidth;
    private String status = "";

    @Nullable
    private EditBox nameField;

    public PresetScreen(FinderScreen parent) {
        super(Component.literal(Tr.get("目标预设")));
        this.parent = parent;
    }

    private List<BlockFinderConfig.Preset> presets() {
        return BlockFinder.CONFIG.presets;
    }

    @Override
    protected void init() {
        this.listWidth = Math.max(120, this.width / 2 - 24);
        this.listLeft = 16;
        this.rightWidth = Math.max(110, Math.min(150, this.width - this.listLeft - this.listWidth - 32));
        this.rightLeft = this.listLeft + this.listWidth + 16;
        this.listBottom = this.height - 40;

        this.nameField = new EditBox(this.font, this.listLeft, 28, this.listWidth, 18, Component.literal(Tr.get("预设名称")));
        this.nameField.setMaxLength(40);
        this.nameField.setHint(Component.literal(Tr.get("新预设名称（留空自动命名）")));
        this.addRenderableWidget(this.nameField);

        String[] labels = {Tr.get("载入"), Tr.get("覆盖"), Tr.get("另存"), Tr.get("删除"),
                Tr.get("导出"), Tr.get("导入"), Tr.get("新建"), Tr.get("编辑")};
        int gap = 4;
        int buttonWidth = Math.max(42, (this.rightWidth - gap) / 2);
        for (int i = 0; i < labels.length; i++) {
            int index = i;
            int column = i % 2;
            int row = i / 2;
            this.addRenderableWidget(Button.builder(Component.literal(labels[i]), button -> this.onAction(index))
                    .bounds(this.rightLeft + column * (buttonWidth + gap), this.listTop + row * 24,
                            buttonWidth, 18).build());
        }
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("返回")), button -> this.onClose())
                .bounds(this.width / 2 - 40, this.height - 30, 80, 20).build());
    }

    private void onAction(int action) {
        switch (action) {
            case 0 -> this.loadSelected();
            case 1 -> this.overwriteSelected();
            case 2 -> this.saveAsNew();
            case 3 -> this.deleteSelected();
            case 4 -> this.exportToClipboard();
            case 5 -> this.importFromClipboard();
            case 6 -> this.createNewPreset();
            case 7 -> this.editSelected();
            default -> {
            }
        }
    }

    private void createNewPreset() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(PresetEditScreen.create(this));
        }
    }

    private void editSelected() {
        if (!this.hasSelection()) {
            this.status = Tr.get("先在左边选一个预设");
            return;
        }
        if (this.minecraft != null) {
            this.minecraft.setScreen(PresetEditScreen.edit(this, this.selected));
        }
    }

    private void loadSelected() {
        if (!this.hasSelection()) {
            this.status = Tr.get("先在左边选一个预设");
            return;
        }
        BlockFinderConfig.Preset preset = this.presets().get(this.selected);
        BlockFinderConfig config = BlockFinder.CONFIG;
        config.blocks.clear();
        for (String id : preset.blocks) {
            config.blocks.add(new BlockFinderConfig.TargetEntry(id));
        }
        config.entities.clear();
        for (String id : preset.entities) {
            config.entities.add(new BlockFinderConfig.TargetEntry(id));
        }
        config.save();
        ClientEvents.reloadTargets();
        this.status = Tr.get("已载入「") + preset.name + "」";
    }

    private void overwriteSelected() {
        if (!this.hasSelection()) {
            this.status = Tr.get("先在左边选一个预设");
            return;
        }
        BlockFinderConfig.Preset preset = this.presets().get(this.selected);
        preset.blocks = new ArrayList<>(this.collectIds(BlockFinder.CONFIG.blocks));
        preset.entities = new ArrayList<>(this.collectIds(BlockFinder.CONFIG.entities));
        BlockFinder.CONFIG.save();
        this.status = Tr.get("已用当前列表覆盖「") + preset.name + "」";
    }

    private void saveAsNew() {
        String name = this.nameField == null ? "" : this.nameField.getValue().trim();
        if (name.isEmpty()) {
            name = Tr.get("预设 ") + (this.presets().size() + 1);
        }
        String unique = name;
        int suffix = 2;
        while (this.hasName(unique)) {
            unique = name + " (" + suffix + ")";
            suffix++;
        }
        BlockFinderConfig.Preset preset = new BlockFinderConfig.Preset(unique);
        preset.blocks = new ArrayList<>(this.collectIds(BlockFinder.CONFIG.blocks));
        preset.entities = new ArrayList<>(this.collectIds(BlockFinder.CONFIG.entities));
        this.presets().add(preset);
        BlockFinder.CONFIG.save();
        this.selected = this.presets().size() - 1;
        this.scrollTo(this.selected);
        if (this.nameField != null) {
            this.nameField.setValue("");
        }
        this.status = Tr.get("已保存「") + unique + "」";
    }

    private void deleteSelected() {
        if (!this.hasSelection()) {
            this.status = Tr.get("先在左边选一个预设");
            return;
        }
        String name = this.presets().get(this.selected).name;
        this.presets().remove(this.selected);
        this.selected = Math.min(this.selected, this.presets().size() - 1);
        BlockFinder.CONFIG.save();
        this.status = Tr.get("已删除「") + name + "」";
    }

    private void exportToClipboard() {
        JsonObject root = new JsonObject();
        root.addProperty("name", "blockfinder");
        root.add("blocks", toJson(this.collectIds(BlockFinder.CONFIG.blocks)));
        root.add("entities", toJson(this.collectIds(BlockFinder.CONFIG.entities)));
        if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(GSON.toJson(root));
        }
        this.status = Tr.get("已复制到剪贴板（方块 ") + BlockFinder.CONFIG.blocks.size()
                + Tr.get(" / 生物 ") + BlockFinder.CONFIG.entities.size() + "）";
    }

    private void importFromClipboard() {
        if (this.minecraft == null) {
            return;
        }
        String text = this.minecraft.keyboardHandler.getClipboard();
        if (text == null || text.isBlank()) {
            this.status = Tr.get("剪贴板是空的");
            return;
        }
        int added = 0;
        try {
            JsonElement parsed = JsonParser.parseString(text);
            if (parsed.isJsonObject()) {
                JsonObject root = parsed.getAsJsonObject();
                added += this.appendIds(BlockFinder.CONFIG.blocks, root.get("blocks"));
                added += this.appendIds(BlockFinder.CONFIG.entities, root.get("entities"));
            } else if (parsed.isJsonArray()) {
                added += this.appendIds(BlockFinder.CONFIG.blocks, parsed.getAsJsonArray());
            } else {
                this.status = Tr.get("剪贴板内容不是预设 JSON");
                return;
            }
        } catch (RuntimeException error) {
            this.status = Tr.get("解析失败：") + error.getMessage();
            return;
        }
        BlockFinder.CONFIG.save();
        ClientEvents.reloadTargets();
        this.status = Tr.get("已导入 ") + added + Tr.get(" 个目标");
    }

    private int appendIds(List<BlockFinderConfig.TargetEntry> list, JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return 0;
        }
        int added = 0;
        for (JsonElement child : element.getAsJsonArray()) {
            if (!child.isJsonPrimitive()) {
                continue;
            }
            String id = child.getAsString().trim();
            if (id.isEmpty() || this.contains(list, id)) {
                continue;
            }
            list.add(new BlockFinderConfig.TargetEntry(id));
            added++;
        }
        return added;
    }

    private boolean contains(List<BlockFinderConfig.TargetEntry> list, String id) {
        for (BlockFinderConfig.TargetEntry entry : list) {
            if (entry.id.equalsIgnoreCase(id)) {
                return true;
            }
        }
        return false;
    }

    private JsonArray toJson(List<String> ids) {
        JsonArray array = new JsonArray();
        for (String id : ids) {
            array.add(id);
        }
        return array;
    }

    private List<String> collectIds(List<BlockFinderConfig.TargetEntry> list) {
        List<String> ids = new ArrayList<>();
        for (BlockFinderConfig.TargetEntry entry : list) {
            ids.add(entry.id);
        }
        return ids;
    }

    private boolean hasSelection() {
        return this.selected >= 0 && this.selected < this.presets().size();
    }

    private boolean hasName(String name) {
        for (BlockFinderConfig.Preset preset : this.presets()) {
            if (preset.name.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private void scrollTo(int index) {
        int rows = Math.max(1, (this.listBottom - this.listTop) / ROW_HEIGHT);
        if (index < this.scroll) {
            this.scroll = index;
        } else if (index >= this.scroll + rows) {
            this.scroll = index - rows + 1;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        graphics.drawCenteredString(this.font, Tr.get("目标预设"), this.width / 2, 10, 0xFFFFFFFF);
        if (this.selected >= this.presets().size()) {
            this.selected = this.presets().size() - 1;
        }
        graphics.fill(this.listLeft - 2, this.listTop - 2, this.listLeft + this.listWidth + 2,
                this.listBottom + 2, 0x66000000);

        int rows = Math.max(1, (this.listBottom - this.listTop) / ROW_HEIGHT);
        int maxScroll = Math.max(0, this.presets().size() - rows);
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll);
        if (this.presets().isEmpty()) {
            graphics.drawString(this.font, Tr.get("还没有预设，用右边「另存为新」保存当前列表"),
                    this.listLeft + 4, this.listTop + 6, 0xFF888888, false);
        }
        graphics.enableScissor(this.listLeft, this.listTop, this.listLeft + this.listWidth, this.listBottom);
        for (int i = 0; i < rows; i++) {
            int index = this.scroll + i;
            if (index >= this.presets().size()) {
                break;
            }
            BlockFinderConfig.Preset preset = this.presets().get(index);
            int y = this.listTop + i * ROW_HEIGHT;
            boolean hovered = mouseX >= this.listLeft && mouseX < this.listLeft + this.listWidth
                    && mouseY >= y && mouseY < y + ROW_HEIGHT;
            int background = index == this.selected ? 0xFF2E5E46 : (hovered ? 0x33FFFFFF : 0x22000000);
            graphics.fill(this.listLeft, y, this.listLeft + this.listWidth, y + ROW_HEIGHT - 1, background);
            String label = this.font.plainSubstrByWidth(preset.name, this.listWidth - 100);
            graphics.drawString(this.font, label, this.listLeft + 4, y + 5, 0xFFFFFFFF, false);
            String counts = preset.blocks.size() + " / " + preset.entities.size();
            graphics.drawString(this.font, counts, this.listLeft + this.listWidth - 8 - this.font.width(counts),
                    y + 5, 0xFF8FE3B0, false);
        }
        graphics.disableScissor();

        if (!this.status.isEmpty()) {
            graphics.drawString(this.font, this.status, this.listLeft, this.height - 24, 0xFFB9D9C4, false);
        }
        graphics.drawString(this.font, Tr.get("格式：方块数 / 生物数；导入导出走剪贴板 JSON"),
                this.rightLeft, this.listTop + 4 * 24 + 6, 0xFF777777, false);
        graphics.drawString(this.font, Tr.get("新建/编辑：手动输入方块/生物 ID"),
                this.rightLeft, this.listTop + 4 * 24 + 20, 0xFF777777, false);
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
        UiTheme.background(graphics, this.width, this.height);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseX >= this.listLeft && mouseX < this.listLeft + this.listWidth
                && mouseY >= this.listTop && mouseY < this.listBottom) {
            int row = (int) ((mouseY - this.listTop) / ROW_HEIGHT);
            int index = this.scroll + row;
            if (index >= 0 && index < this.presets().size()) {
                this.selected = index;
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int rows = Math.max(1, (this.listBottom - this.listTop) / ROW_HEIGHT);
        int maxScroll = Math.max(0, this.presets().size() - rows);
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0, maxScroll);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.nameField != null && this.nameField.isFocused()) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_DELETE) {
            this.deleteSelected();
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
    public boolean isPauseScreen() {
        return false;
    }
}
