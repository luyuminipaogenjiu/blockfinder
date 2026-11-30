package com.blockfinder.client.gui;

import com.blockfinder.util.Tr;

import com.blockfinder.client.BiomeNames;
import com.blockfinder.client.BiomeTracker;
import com.blockfinder.client.EntityTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Spawn table of one biome plus the positions the player visited it at. */
public class BiomeDetailScreen extends Screen {

    private static final int ROW = 16;

    private final Screen parent;
    private final String biomeId;
    private final Biome biome;
    private final List<Row> rows = new ArrayList<>();
    private int scroll;

    private static final class Row {
        final String text;
        final BiomeTracker.Pos position;

        Row(String text, BiomeTracker.Pos position) {
            this.text = text;
            this.position = position;
        }
    }

    public BiomeDetailScreen(Screen parent, String biomeId, Biome biome) {
        super(Component.literal(BiomeNames.name(biomeId)));
        this.parent = parent;
        this.biomeId = biomeId;
        this.biome = biome;
        this.build();
    }

    private void build() {
        MobSpawnSettings settings = this.biome.getMobSettings();
        for (MobCategory category : MobCategory.values()) {
            List<String> entries = new ArrayList<>();
            for (MobSpawnSettings.SpawnerData data : settings.getMobs(category).unwrap()) {
                String name = data.type.getDescription().getString();
                entries.add(name + " ×" + data.minCount + "-" + data.maxCount);
            }
            if (entries.isEmpty()) {
                continue;
            }
            this.rows.add(new Row("【" + categoryName(category) + "】 " + String.join("，", entries), null));
        }
        if (this.rows.isEmpty()) {
            this.rows.add(new Row(Tr.get("（该群系没有自然生成表）"), null));
        }
        this.rows.add(new Row("", null));
        List<BiomeTracker.Pos> positions = BiomeTracker.positions(this.biomeId);
        if (positions.isEmpty()) {
            this.rows.add(new Row(Tr.get("（还没去过这个群系）"), null));
        } else {
            for (BiomeTracker.Pos position : positions) {
                this.rows.add(new Row("", position));
            }
        }
    }

    private static String categoryName(MobCategory category) {
        return switch (category) {
            case MONSTER -> Tr.get("怪物");
            case CREATURE -> Tr.get("动物");
            case AMBIENT -> Tr.get("环境");
            case AXOLOTLS -> Tr.get("美西螈");
            case UNDERGROUND_WATER_CREATURE -> Tr.get("地下水生");
            case WATER_CREATURE -> Tr.get("水生");
            case WATER_AMBIENT -> Tr.get("水中环境");
            case MISC -> Tr.get("其他");
        };
    }

    @Override
    protected void init() {
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        int left = Math.max(12, this.width / 2 - 210);
        int width = Math.min(420, this.width - 24);
        int top = 40;
        int bottom = this.height - 36;

        graphics.drawCenteredString(this.font, BiomeNames.name(this.biomeId) + "（" + this.biomeId + "）",
                this.width / 2, 10, 0xFFFFFFFF);
        graphics.drawCenteredString(this.font, Tr.get("可生成生物与到过的位置"), this.width / 2, 24, 0xFFB9D9C4);
        graphics.fill(left - 2, top - 2, left + width + 2, bottom, 0x66000000);

        int visible = Math.max(1, (bottom - top) / ROW);
        int maxScroll = Math.max(0, this.rows.size() - visible);
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll);

        graphics.enableScissor(left, top, left + width, bottom);
        for (int i = 0; i < visible; i++) {
            int index = this.scroll + i;
            if (index >= this.rows.size()) {
                break;
            }
            Row row = this.rows.get(index);
            int y = top + i * ROW;
            if (row.position == null) {
                graphics.drawString(this.font, this.font.plainSubstrByWidth(row.text, width - 8),
                        left + 4, y + 4, 0xFFDDDDDD, false);
                continue;
            }
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            if (hovered) {
                graphics.fill(left, y, left + width, y + ROW - 1, 0x33FFFFFF);
            }
            String where = row.position.dimension + "  " + row.position.x + ", " + row.position.y + ", "
                    + row.position.z;
            graphics.drawString(this.font, this.font.plainSubstrByWidth(where, width - 60), left + 4, y + 4,
                    0xFFCCCCCC, false);
            int buttonX = left + width - 50;
            graphics.fill(buttonX, y + 2, buttonX + 42, y + 14, 0xFF2F4A6B);
            graphics.drawCenteredString(this.font, Tr.get("追踪"), buttonX + 21, y + 4, 0xFFE6F0FF);
        }
        graphics.disableScissor();

        graphics.drawString(this.font, Tr.get("点坐标右侧「追踪」可设为路点；到过坐标由本模组记录，仅当前存档有效"),
                left, this.height - 24, 0xFF777777, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int left = Math.max(12, this.width / 2 - 210);
            int width = Math.min(420, this.width - 24);
            int top = 40;
            int bottom = this.height - 36;
            int visible = Math.max(1, (bottom - top) / ROW);
            if (mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + visible * ROW) {
                int index = this.scroll + (int) ((mouseY - top) / ROW);
                if (index >= 0 && index < this.rows.size()) {
                    Row row = this.rows.get(index);
                    if (row.position != null && mouseX >= left + width - 54) {
                        com.blockfinder.client.WaypointStore.add(new com.blockfinder.client.WaypointStore.Waypoint(
                                BiomeNames.name(this.biomeId) + Tr.get(" 路点"), row.position.dimension,
                                row.position.x, row.position.y, row.position.z));
                        EntityTracker.INSTANCE.trackWaypoint(
                                new Vec3(row.position.x + 0.5, row.position.y, row.position.z + 0.5),
                                BiomeNames.name(this.biomeId) + Tr.get(" 路点"),
                                row.position.dimension);
                        this.onClose();
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int visible = Math.max(1, (this.height - 36 - 40) / ROW);
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0,
                Math.max(0, this.rows.size() - visible));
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
