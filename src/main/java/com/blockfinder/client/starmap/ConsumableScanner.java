package com.blockfinder.client.starmap;

import com.blockfinder.client.accessory.AccessoryOptimizer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Heuristic scanner for food / consumables whose tooltip advertises a permanent effect (extra
 * slot, permanent attribute, permanent max health, ...). Client-side tooltips are the only source,
 * so results are explicitly advisory.
 */
public final class ConsumableScanner {

    public record Entry(String id, ItemStack stack, String reason) {
    }

    private static List<Entry> cache = List.of();
    private static long cachedAt;

    private ConsumableScanner() {
    }

    public static List<Entry> scan(Minecraft minecraft) {
        long now = System.currentTimeMillis();
        if (!cache.isEmpty() && now - cachedAt < 10_000L) {
            return cache;
        }
        List<Entry> out = new ArrayList<>();
        if (minecraft.player == null) {
            return out;
        }
        int inspected = 0;
        for (Item item : BuiltInRegistries.ITEM) {
            if (inspected++ > 6000 || out.size() >= 400) {
                break;
            }
            ItemStack stack = new ItemStack(item);
            String reason = permanentLine(stack, minecraft);
            if (reason == null) {
                continue;
            }
            String className = item.getClass().getSimpleName().toLowerCase(Locale.ROOT);
            String lowerReason = reason.toLowerCase(Locale.ROOT);
            boolean consumable = stack.isEdible() || className.contains("food") || className.contains("drink")
                    || className.contains("consumable") || className.contains("candy") || className.contains("syrup")
                    || reason.contains("食用") || lowerReason.contains("eat") || lowerReason.contains("consum");
            if (!consumable) {
                continue;
            }
            var id = BuiltInRegistries.ITEM.getKey(item);
            out.add(new Entry(id == null ? "?" : id.toString(), stack, reason));
        }
        cache = out;
        cachedAt = now;
        return out;
    }

    private static String permanentLine(ItemStack stack, Minecraft minecraft) {
        try {
            for (var line : stack.getTooltipLines(minecraft.player,
                    net.minecraft.world.item.TooltipFlag.NORMAL)) {
                String text = line.getString();
                String lower = text.toLowerCase(Locale.ROOT);
                if (text.contains("永久") || text.contains("上限") || text.contains("栏位")
                        || text.contains("槽位") || text.contains("饰品") || text.contains("食用后")
                        || lower.contains("permanent") || lower.contains("permanently")
                        || lower.contains("max health") || lower.contains("slot")) {
                    return text;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static void invalidate() {
        cache = List.of();
        cachedAt = 0L;
    }
}
