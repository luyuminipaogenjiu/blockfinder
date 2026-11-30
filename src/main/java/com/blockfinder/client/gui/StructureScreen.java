package com.blockfinder.client.gui;

import com.blockfinder.util.Tr;

import com.blockfinder.client.BiomeNames;
import com.blockfinder.client.StructureTracker;
import com.blockfinder.search.Pinyin;
import com.blockfinder.util.TextMatch;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Lists every structure the client can see, with a data sheet per structure. */
public class StructureScreen extends net.minecraft.client.gui.screens.Screen {

    private static final int ROW = 16;

    private final net.minecraft.client.gui.screens.Screen parent;
    private final List<ResourceKey<Structure>> structures = new ArrayList<>();
    private final List<Structure> values = new ArrayList<>();
    private String query = "";
    private int scroll;

    public StructureScreen(net.minecraft.client.gui.screens.Screen parent) {
        super(net.minecraft.network.chat.Component.literal(Tr.get("结构")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.structures.clear();
        this.values.clear();
        RegistryAccess access = null;
        if (this.minecraft != null) {
            access = this.minecraft.getSingleplayerServer() != null
                    ? this.minecraft.getSingleplayerServer().registryAccess()
                    : (this.minecraft.level == null ? null : this.minecraft.level.registryAccess());
        }
        if (access != null) {
            Registry<Structure> registry = access.registry(Registries.STRUCTURE).orElse(null);
            if (registry != null) {
                for (ResourceKey<Structure> key : registry.registryKeySet()) {
                    this.structures.add(key);
                    this.values.add(registry.get(key));
                }
            }
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < this.structures.size(); i++) {
            order.add(i);
        }
        order.sort(Comparator.comparing(i -> this.structures.get(i).location().toString()));
        List<ResourceKey<Structure>> sortedKeys = new ArrayList<>();
        List<Structure> sortedValues = new ArrayList<>();
        for (int index : order) {
            sortedKeys.add(this.structures.get(index));
            sortedValues.add(this.values.get(index));
        }
        this.structures.clear();
        this.values.clear();
        this.structures.addAll(sortedKeys);
        this.values.addAll(sortedValues);

        int width = Math.min(420, this.width - 24);
        int left = (this.width - width) / 2;
        net.minecraft.client.gui.components.EditBox field = new net.minecraft.client.gui.components.EditBox(
                this.font, left, 26, width, 18, net.minecraft.network.chat.Component.literal(Tr.get("搜索结构")));
        field.setMaxLength(64);
        field.setValue(this.query);
        field.setHint(net.minecraft.network.chat.Component.literal(Tr.get("搜索结构名称 / ID")));
        field.setResponder(text -> {
            this.query = text;
            this.scroll = 0;
        });
        this.addRenderableWidget(field);
        this.addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                        net.minecraft.network.chat.Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
    }

    private static String displayName(String id) {
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        return switch (path) {
            case "village_plains", "village_desert", "village_savanna", "village_snowy", "village_taiga" -> Tr.get("村庄");
            case "desert_pyramid" -> Tr.get("沙漠神殿");
            case "jungle_temple" -> Tr.get("丛林神庙");
            case "jungle_pyramid" -> Tr.get("丛林神庙");
            case "swamp_hut" -> Tr.get("沼泽小屋");
            case "igloo" -> Tr.get("雪屋");
            case "shipwreck", "shipwreck_beached" -> Tr.get("沉船");
            case "ocean_ruin_cold", "ocean_ruin_warm" -> Tr.get("海底废墟");
            case "monument" -> Tr.get("海底神殿");
            case "stronghold" -> Tr.get("要塞");
            case "mineshaft", "mineshaft_mesa" -> Tr.get("废弃矿井");
            case "pillager_outpost" -> Tr.get("掠夺者前哨站");
            case "ancient_city" -> Tr.get("远古城市");
            case "woodland_mansion" -> Tr.get("林地府邸");
            case "ruined_portal", "ruined_portal_desert", "ruined_portal_jungle", "ruined_portal_mountain",
                    "ruined_portal_nether", "ruined_portal_ocean", "ruined_portal_swamp" -> Tr.get("废弃传送门");
            case "bastion_remnant" -> Tr.get("堡垒遗迹");
            case "fortress" -> Tr.get("下界要塞");
            case "end_city" -> Tr.get("末地城");
            case "buried_treasure" -> Tr.get("埋藏的宝藏");
            case "trail_ruins" -> Tr.get("古迹废墟");
            default -> path.replace('_', ' ');
        };
    }

    private List<Integer> filtered() {
        List<Integer> out = new ArrayList<>();
        String needle = this.query.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < this.structures.size(); i++) {
            String id = this.structures.get(i).location().toString();
            String name = displayName(id);
            boolean match = needle.isEmpty() || id.contains(needle)
                    || name.toLowerCase(Locale.ROOT).contains(needle);
            if (!match && !needle.isEmpty() && TextMatch.isAsciiLetters(needle)) {
                match = TextMatch.partialPinyin(Pinyin.syllables(name), needle);
            }
            if (match) {
                out.add(i);
            }
        }
        return out;
    }

    @Override
    public void render(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        int width = Math.min(420, this.width - 24);
        int left = (this.width - width) / 2;
        int top = 50;
        int bottom = this.height - 36;
        List<Integer> list = filtered();

        graphics.drawCenteredString(this.font, Tr.get("结构  共 ") + this.structures.size() + Tr.get(" 种 · 已到过 ")
                + StructureTracker.visitedCount(), this.width / 2, 10, 0xFFFFFFFF);
        graphics.fill(left - 2, top - 2, left + width + 2, bottom, 0x66000000);

        int visible = Math.max(1, (bottom - top) / ROW);
        int maxScroll = Math.max(0, list.size() - visible);
        this.scroll = net.minecraft.util.Mth.clamp(this.scroll, 0, maxScroll);
        graphics.enableScissor(left, top, left + width, bottom);
        for (int i = 0; i < visible; i++) {
            int index = this.scroll + i;
            if (index >= list.size()) {
                break;
            }
            int dataIndex = list.get(index);
            ResourceKey<Structure> key = this.structures.get(dataIndex);
            String id = key.location().toString();
            int y = top + i * ROW;
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            if (hovered) {
                graphics.fill(left, y, left + width, y + ROW - 1, 0x33FFFFFF);
            }
            boolean visited = StructureTracker.isVisited(id);
            graphics.drawString(this.font, visited ? "✔" : "·", left + 4, y + 4,
                    visited ? 0xFF8FE3B0 : 0xFF666666, false);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(displayName(id), width - 160),
                    left + 18, y + 4, visited ? 0xFFFFFFFF : 0xFFBBBBBB, false);
            graphics.drawString(this.font, this.font.plainSubstrByWidth(id, width - 70),
                    left + width - 116, y + 4, 0xFF777777, false);
            int buttonX = left + width - 44;
            graphics.fill(buttonX, y + 2, buttonX + 40, y + 14, 0xFF2F4A6B);
            graphics.drawCenteredString(this.font, Tr.get("查看"), buttonX + 20, y + 4, 0xFFE6F0FF);
        }
        graphics.disableScissor();

        if (maxScroll > 0) {
            int x = left + width - 3;
            graphics.fill(x, top, x + 3, bottom, 0xFF242424);
            int thumbHeight = Math.max(14, (int) ((bottom - top) * (double) visible / list.size()));
            int thumbY = top + (int) ((bottom - top - thumbHeight) * (double) this.scroll / maxScroll);
            graphics.fill(x, thumbY, x + 3, thumbY + thumbHeight, 0xFF6FA88C);
        }
        if (list.isEmpty()) {
            graphics.drawCenteredString(this.font, Tr.get("没有可显示的结构（客户端未同步世界生成表）"),
                    left + width / 2, top + 10, 0xFF888888);
        }
        graphics.drawString(this.font, Tr.get("点行切换「到过」；点「查看」看详情。数据来自客户端注册表，多人服可能不同步"),
                left, this.height - 24, 0xFF777777, false);
    }

    private void openDetail(int index) {
        if (index < 0 || index >= this.structures.size()) {
            return;
        }
        ResourceKey<Structure> key = this.structures.get(index);
        Structure structure = this.values.get(index);
        String id = key.location().toString();
        List<InfoProvider.Row> rows = new ArrayList<>();
        rows.add(new InfoProvider.Row(Tr.get("基本信息"), "", true));
        rows.add(new InfoProvider.Row(Tr.get("名称"), displayName(id), false));
        rows.add(new InfoProvider.Row("ID", id, false));
        if (structure != null) {
            var typeKey = BuiltInRegistries.STRUCTURE_TYPE.getKey(structure.type());
            rows.add(new InfoProvider.Row(Tr.get("类型"), typeKey == null ? "?" : typeKey.toString(), false));
            rows.add(new InfoProvider.Row(Tr.get("生成阶段"), structure.step().name(), false));
            List<String> biomes = new ArrayList<>();
            structure.biomes().forEach(holder -> holder.unwrapKey()
                    .ifPresent(biomeKey -> biomes.add(BiomeNames.name(biomeKey.location().toString()))));
            rows.add(new InfoProvider.Row(Tr.get("生物群系"), biomes.isEmpty() ? Tr.get("未限制") : String.join("，", biomes), false));
        }
        if (this.minecraft != null) {
            this.minecraft.setScreen(new InfoScreen(this, displayName(id), rows, id));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int width = Math.min(420, this.width - 24);
            int left = (this.width - width) / 2;
            int top = 50;
            int bottom = this.height - 36;
            List<Integer> list = filtered();
            int visible = Math.max(1, (bottom - top) / ROW);
            if (mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + visible * ROW) {
                int index = this.scroll + (int) ((mouseY - top) / ROW);
                if (index >= 0 && index < list.size()) {
                    int dataIndex = list.get(index);
                    String id = this.structures.get(dataIndex).location().toString();
                    if (mouseX >= left + width - 48) {
                        this.openDetail(dataIndex);
                    } else {
                        StructureTracker.setVisited(id, !StructureTracker.isVisited(id));
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int visible = Math.max(1, (this.height - 36 - 50) / ROW);
        this.scroll = net.minecraft.util.Mth.clamp(this.scroll - (int) Math.signum(delta), 0,
                Math.max(0, filtered().size() - visible));
        return true;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics) {
        UiTheme.background(graphics, this.width, this.height);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
