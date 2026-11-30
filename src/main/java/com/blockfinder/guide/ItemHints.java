package com.blockfinder.guide;

import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fallback hints for mods without a guide book: recipe, advancement, then the owning mod.
 * Each source has its own config switch.
 */
public final class ItemHints {

    /** kind = 获取 / 进度 / 模组; completed only matters for advancements. */
    public record Hint(String kind, String text, boolean completed) {
    }

    private static final Map<String, Hint> CACHE = new HashMap<>();
    private static Map<String, Boolean> doneCache = Map.of();
    private static long doneCacheAt;

    private ItemHints() {
    }

    public static void clearCache() {
        CACHE.clear();
        doneCache = Map.of();
        doneCacheAt = 0L;
    }

    public static Hint hint(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) {
            return null;
        }
        var config = com.blockfinder.BlockFinder.CONFIG;
        String mask = (config.guideHintRecipe ? "r" : "")
                + (config.guideHintAdvancement ? "a" : "")
                + (config.guideHintMod ? "m" : "");
        String key = id + "|" + mask;
        Hint cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        Hint hint = null;
        if (config.guideHintRecipe) {
            String recipe = recipeHint(stack, id);
            if (recipe != null) {
                hint = new Hint("获取", recipe, false);
            }
        }
        if (hint == null && config.guideHintAdvancement) {
            hint = advancementHint(stack);
        }
        if (hint == null && config.guideHintMod) {
            String mod = modName(id.getNamespace());
            if (mod != null) {
                hint = new Hint("模组", mod, false);
            }
        }
        if (CACHE.size() > 2048) {
            CACHE.clear();
        }
        CACHE.put(key, hint);
        return hint;
    }

    private static String modName(String namespace) {
        try {
            return ModList.get().getModContainerById(namespace)
                    .map(container -> container.getModInfo().getDisplayName())
                    .orElse(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String recipeHint(ItemStack stack, ResourceLocation id) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return null;
        }
        try {
            var registry = minecraft.level.registryAccess();
            for (Recipe<?> recipe : minecraft.level.getRecipeManager().getRecipes()) {
                ItemStack output = recipe.getResultItem(registry);
                if (output.isEmpty() || !ItemStack.isSameItem(output, stack)) {
                    continue;
                }
                String kind = kindOf(recipe);
                if (kind == null) {
                    continue;
                }
                List<String> parts = ingredients(recipe);
                if (parts.isEmpty()) {
                    continue;
                }
                String joined = String.join(" + ", parts);
                String suffix = output.getCount() > 1 ? " ×" + output.getCount() : "";
                return kind + "：" + joined + suffix;
            }
        } catch (Throwable ignored) {
            // Recipe manager not synced or modded recipe type; fall through.
        }
        return null;
    }

    private static String kindOf(Recipe<?> recipe) {
        String name = recipe.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
        if (name.contains("smithing")) {
            return "锻造";
        }
        if (name.contains("stonecut")) {
            return "切石";
        }
        if (name.contains("smelt") || name.contains("cook") || name.contains("blasting")
                || name.contains("smoking") || name.contains("campfire")) {
            return "烧炼";
        }
        if (name.contains("craft")) {
            return "合成";
        }
        return null;
    }

    private static List<String> ingredients(Recipe<?> recipe) {
        List<String> parts = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        try {
            for (var ingredient : recipe.getIngredients()) {
                ItemStack[] items = ingredient.getItems();
                if (items.length == 0) {
                    continue;
                }
                String name = items[0].getHoverName().getString();
                if (seen.add(name)) {
                    parts.add(name);
                }
                if (parts.size() >= 4) {
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        return parts;
    }

    private static Hint advancementHint(ItemStack stack) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() == null) {
            return null;
        }
        try {
            var advancements = allAdvancements();
            Hint unfinished = null;
            Hint completed = null;
            for (var advancement : advancements) {
                var display = advancement.getDisplay();
                if (display == null || display.getIcon() == null || display.getIcon().isEmpty()) {
                    continue;
                }
                if (!ItemStack.isSameItem(display.getIcon(), stack)) {
                    continue;
                }
                String title = display.getTitle().getString();
                String description = display.getDescription().getString();
                String text = description.isBlank() || description.equals(title)
                        ? title : title + " —— " + description;
                boolean done = isDone(advancement);
                Hint hint = new Hint("进度", text, done);
                if (done) {
                    if (completed == null) {
                        completed = hint;
                    }
                } else if (unfinished == null) {
                    unfinished = hint;
                }
            }
            // Once any matching advancement is earned, show the green one so the colour changes.
            return completed != null ? completed : unfinished;
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static List<net.minecraft.advancements.Advancement> allAdvancements() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() == null) {
            return List.of();
        }
        Object client = minecraft.getConnection().getAdvancements();
        for (String name : new String[]{"advancements", "f_104389_"}) {
            try {
                Field field = client.getClass().getDeclaredField(name);
                field.setAccessible(true);
                Object list = field.get(client);
                if (list == null) {
                    continue;
                }
                for (String mapName : new String[]{"advancements", "f_139326_"}) {
                    try {
                        Field mapField = list.getClass().getDeclaredField(mapName);
                        mapField.setAccessible(true);
                        Object value = mapField.get(list);
                        if (value instanceof Map<?, ?> map) {
                            List<net.minecraft.advancements.Advancement> out = new ArrayList<>();
                            for (Object item : map.values()) {
                                if (item instanceof net.minecraft.advancements.Advancement advancement) {
                                    out.add(advancement);
                                }
                            }
                            return out;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return List.of();
    }

    private static boolean isDone(net.minecraft.advancements.Advancement advancement) {
        long now = System.currentTimeMillis();
        if (now - doneCacheAt > 1000L || doneCache.isEmpty()) {
            doneCache = readProgress();
            doneCacheAt = now;
        }
        String id = advancement.getId().toString();
        Boolean cached = doneCache.get(id);
        if (Boolean.TRUE.equals(cached)) {
            return true;
        }
        // Integrated server keeps the authoritative progress; use it when the client map is
        // unavailable (reflection field mismatch) or the advancement has no client entry yet.
        try {
            var server = Minecraft.getInstance().getSingleplayerServer();
            if (server != null) {
                var player = server.getPlayerList().getPlayer(Minecraft.getInstance().player.getUUID());
                if (player != null) {
                    return player.getAdvancements().getOrStartProgress(advancement).isDone();
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static Map<String, Boolean> readProgress() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() == null) {
            return Map.of();
        }
        Object client = minecraft.getConnection().getAdvancements();
        for (String name : new String[]{"progress", "f_104390_"}) {
            try {
                Field field = client.getClass().getDeclaredField(name);
                field.setAccessible(true);
                Object value = field.get(client);
                if (value instanceof Map<?, ?> map) {
                    Map<String, Boolean> out = new HashMap<>();
                    for (Map.Entry<?, ?> entry : map.entrySet()) {
                        if (entry.getValue() instanceof AdvancementProgress progress
                                && entry.getKey() instanceof net.minecraft.advancements.Advancement advancement) {
                            out.put(advancement.getId().toString(), progress.isDone());
                        }
                    }
                    return out;
                }
            } catch (Throwable ignored) {
            }
        }
        return Map.of();
    }
}
