package com.blockfinder.client.accessory;

import com.blockfinder.BlockFinder;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Exports a machine-readable snapshot for the external loadout analyzer.
 *
 * <p>只做采集：槽位、基线、永久修饰符、每件饰品在真实槽位上下文里拿到的加成。
 * 计算和规划交给外部程序，这里不重复实现一遍求解器。</p>
 *
 * <p>输出：{@code config/blockfinder/loadout-snapshot.json}</p>
 */
public final class SnapshotExport {

    public static final String SCHEMA = "loadout-snapshot/1";
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    /** tooltip 每件最多抓多少行，防止某件物品刷爆文件。 */
    private static final int TOOLTIP_MAX = 48;

    private SnapshotExport() {
    }

    public static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("blockfinder").resolve("loadout-snapshot.json");
    }

    /** 采集并写盘，返回一句人话。 */
    public static String run(Player player) {
        if (player == null) {
            return "[BlockFinder] 没有玩家，先进入世界再导出";
        }
        long start = System.currentTimeMillis();
        try {
            JsonObject root = build(player);
            Path out = file();
            Files.createDirectories(out.getParent());
            String json = new GsonBuilder().disableHtmlEscaping().create().toJson(root);
            Files.writeString(out, json, StandardCharsets.UTF_8);

            JsonObject items = root.getAsJsonObject("items");
            long ms = System.currentTimeMillis() - start;
            return "[BlockFinder] 已导出 " + items.size() + " 件饰品 → " + out
                    + "（" + json.length() / 1024 + " KB，" + ms + "ms）";
        } catch (Throwable t) {
            BlockFinder.LOGGER.error("[BlockFinder] 导出失败", t);
            return "[BlockFinder] 导出失败: " + t;
        }
    }

    private static JsonObject build(Player player) {
        JsonObject root = new JsonObject();
        root.addProperty("schema", SCHEMA);
        root.addProperty("generatedAt", LocalDateTime.now().format(TS));
        root.addProperty("source", "blockfinder");

        JsonObject pack = new JsonObject();
        pack.addProperty("minecraft", SharedConstants.getCurrentVersion().getName());
        pack.addProperty("curios", modVersion("curios"));
        pack.addProperty("loadoutsolver", modVersion("loadoutx"));
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.gameDirectory != null) {
            pack.addProperty("gameDir", mc.gameDirectory.getAbsolutePath());
        }
        root.add("pack", pack);

        root.add("player", playerSection(player));
        root.add("items", itemsSection(player));
        return root;
    }

    // ---------------------------------------------------------------- 玩家

    private static JsonObject playerSection(Player player) {
        JsonObject out = new JsonObject();

        JsonObject base = new JsonObject();
        JsonObject values = new JsonObject();
        for (Attribute attribute : BuiltInRegistries.ATTRIBUTE) {
            ResourceLocation key = BuiltInRegistries.ATTRIBUTE.getKey(attribute);
            AttributeInstance instance = player.getAttribute(attribute);
            if (key == null || instance == null) {
                continue;
            }
            base.addProperty(key.toString(), round(instance.getBaseValue()));
            values.addProperty(key.toString(), round(instance.getValue()));
        }
        out.add("baseAttributes", base);
        out.add("currentValues", values);
        out.add("permanentModifiers", permanentModifiers(player));
        out.add("slotCounts", slotCounts(player));
        out.add("equipped", equipped(player));
        out.addProperty("name", player.getGameProfile().getName());
        return out;
    }

    /** 存档里持久化的修饰符（吃掉的永久属性、任务奖励之类），transient 的不会出现在这里。 */
    private static JsonArray permanentModifiers(Player player) {
        JsonArray out = new JsonArray();
        try {
            CompoundTag tag = player.saveWithoutId(new CompoundTag());
            ListTag attrs = tag.getList("Attributes", 10);
            for (int i = 0; i < attrs.size(); i++) {
                CompoundTag attr = attrs.getCompound(i);
                String name = attr.getString("Name");
                ListTag mods = attr.getList("Modifiers", 10);
                for (int j = 0; j < mods.size(); j++) {
                    CompoundTag mod = mods.getCompound(j);
                    JsonObject entry = new JsonObject();
                    entry.addProperty("attribute", name);
                    entry.addProperty("amount", round(mod.getDouble("Amount")));
                    entry.addProperty("operation", operationName(mod.getInt("Operation")));
                    entry.addProperty("modifierName", mod.getString("Name"));
                    out.add(entry);
                }
            }
        } catch (Throwable t) {
            BlockFinder.LOGGER.warn("[BlockFinder] 读永久修饰符失败: {}", t.toString());
        }
        return out;
    }

    private static String operationName(int operation) {
        return switch (operation) {
            case 0 -> "ADDITION";
            case 1 -> "MULTIPLY_BASE";
            default -> "MULTIPLY_TOTAL";
        };
    }

    /**
     * 当前穿戴：槽位实例 → 物品 id。
     *
     * <p>游戏里穿着的饰品，程序可以据此标「已穿戴」，不用再去翻存档。</p>
     */
    private static JsonObject equipped(Player player) {
        JsonObject out = new JsonObject();
        try {
            var handler = top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(player)
                    .resolve().orElse(null);
            if (handler == null) {
                return out;
            }
            for (Map.Entry<String, ? extends top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler> e
                    : handler.getCurios().entrySet()) {
                var stacks = e.getValue().getStacks();
                for (int i = 0; i < stacks.getSlots(); i++) {
                    ItemStack stack = stacks.getStackInSlot(i);
                    if (stack.isEmpty()) {
                        continue;
                    }
                    ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
                    if (id != null) {
                        out.addProperty(e.getKey() + "#" + (i + 1), id.toString());
                    }
                }
            }
        } catch (Throwable t) {
            BlockFinder.LOGGER.warn("[BlockFinder] 读当前穿戴失败: {}", t.toString());
        }
        return out;
    }

    /** 实时栏位容量：包括身上物品动态加的。 */
    private static JsonObject slotCounts(Player player) {
        JsonObject out = new JsonObject();
        try {
            var optional = top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(player);
            var handler = optional.resolve().orElse(null);
            if (handler == null) {
                return out;
            }
            for (Map.Entry<String, ? extends top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler> entry
                    : handler.getCurios().entrySet()) {
                out.addProperty(entry.getKey(), entry.getValue().getSlots());
            }
        } catch (Throwable t) {
            BlockFinder.LOGGER.warn("[BlockFinder] 读栏位失败: {}", t.toString());
        }
        return out;
    }

    // ---------------------------------------------------------------- 物品

    private static JsonObject itemsSection(Player player) {
        JsonObject out = new JsonObject();
        for (Item item : BuiltInRegistries.ITEM) {
            ItemStack stack = new ItemStack(item);
            if (stack.isEmpty()) {
                continue;
            }
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (id == null) {
                continue;
            }
            try {
                LinkedHashSet<String> slots = new LinkedHashSet<>(AccessoryOptimizer.eligibleSlots(stack, player));
                if (slots.isEmpty()) {
                    continue;
                }
                JsonObject entry = new JsonObject();
                entry.addProperty("name", stack.getHoverName().getString());
                JsonArray slotArr = new JsonArray();
                slots.forEach(slotArr::add);
                entry.add("slots", slotArr);
                entry.add("tooltip", tooltip(stack, player));

                JsonObject bySlot = new JsonObject();
                for (String slot : slots) {
                    JsonArray mods = modifiersFor(stack, slot, player);
                    if (mods.size() > 0) {
                        bySlot.add(slot, mods);
                    }
                }
                entry.add("slotModifiers", bySlot);
                out.add(id.toString(), entry);
            } catch (Throwable t) {
                BlockFinder.LOGGER.warn("[BlockFinder] 导出 {} 失败: {}", id, t.toString());
            }
        }
        return out;
    }

    /** 普通 + Shift 展开两套 tooltip 合并去重。 */
    private static JsonArray tooltip(ItemStack stack, Player player) {
        JsonArray out = new JsonArray();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (TooltipFlag flag : new TooltipFlag[]{TooltipFlag.Default.NORMAL, TooltipFlag.Default.ADVANCED}) {
            List<Component> lines;
            try {
                lines = stack.getTooltipLines(player, flag);
            } catch (Throwable t) {
                continue;
            }
            for (Component line : lines) {
                String text = line.getString().trim();
                if (text.isEmpty() || text.length() > 200) {
                    continue;
                }
                if (seen.add(text)) {
                    out.add(text);
                }
                if (out.size() >= TOOLTIP_MAX) {
                    return out;
                }
            }
        }
        return out;
    }

    /**
     * 一件物品在指定槽位里拿到的加成，拆成 (属性, 数值, 运算) 三条目。
     *
     * <p>AccessoryOptimizer.bonuses 把三种运算合成了 flat/basePercent/totalPercent，
     * 这里按原义拆回来，外部程序才算得准。</p>
     */
    private static JsonArray modifiersFor(ItemStack stack, String slotId, Player player) {
        JsonArray out = new JsonArray();
        Map<String, AccessoryOptimizer.Bonus> bonus;
        try {
            bonus = AccessoryOptimizer.bonuses(stack, slotId, 0, player);
        } catch (Throwable t) {
            return out;
        }
        for (Map.Entry<String, AccessoryOptimizer.Bonus> entry : bonus.entrySet()) {
            AccessoryOptimizer.Bonus value = entry.getValue();
            if (Math.abs(value.flat()) > 1e-9) {
                out.add(modifier(entry.getKey(), value.flat(), "ADDITION"));
            }
            if (Math.abs(value.basePercent()) > 1e-9) {
                out.add(modifier(entry.getKey(), value.basePercent() / 100.0, "MULTIPLY_BASE"));
            }
            if (Math.abs(value.totalPercent()) > 1e-9) {
                out.add(modifier(entry.getKey(), value.totalPercent() / 100.0, "MULTIPLY_TOTAL"));
            }
        }
        return out;
    }

    private static JsonObject modifier(String attribute, double amount, String operation) {
        JsonObject out = new JsonObject();
        out.addProperty("attribute", attribute);
        out.addProperty("amount", round(amount));
        out.addProperty("operation", operation);
        return out;
    }

    // ---------------------------------------------------------------- 杂项

    private static String modVersion(String modId) {
        return ModList.get().getModContainerById(modId)
                .map(container -> container.getModInfo().getVersion().toString())
                .orElse("");
    }

    private static double round(double value) {
        return Math.round(value * 1_000_000.0) / 1_000_000.0;
    }

    /** 给 GUI/命令用的摘要。 */
    public static String summary() {
        List<String> bits = new ArrayList<>();
        bits.add("schema=" + SCHEMA);
        bits.add("file=" + file());
        return String.join(" · ", bits);
    }
}
