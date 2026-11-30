package com.blockfinder.guide;

import com.blockfinder.BlockFinder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.ItemStack;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Lazily indexes the text of installed Patchouli / GuideME books and returns the single best
 * sentence mentioning an item, which the tooltip appends in small grey text.
 */
public final class GuideIndex {

    private static final String[] PREFIXES = {"patchouli_books", "guideme_guides", "guideme", "guide"};
    private static final int MAX_FILES = 800;
    private static final int MAX_FILE_BYTES = 512 * 1024;
    private static final int MAX_SENTENCES = 40000;

    private static volatile List<String> sentences = List.of();
    private static volatile boolean building;
    private static volatile boolean built;
    private static volatile long builtAt;
    private static final Map<String, Optional<String>> CACHE = new HashMap<>();

    private GuideIndex() {
    }

    public static void invalidate() {
        built = false;
        building = false;
        sentences = List.of();
        CACHE.clear();
    }

    /** Best guide sentence for this stack, or null when nothing relevant is indexed. */
    public static String snippet(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !BlockFinder.CONFIG.guideHoverTips) {
            return null;
        }
        if (!built) {
            buildAsync();
            return null;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) {
            return null;
        }
        String key = id + "|" + stack.getHoverName().getString();
        Optional<String> cached = CACHE.get(key);
        if (cached != null) {
            return cached.orElse(null);
        }
        String found = GuideText.best(sentences, id.toString(), stack.getHoverName().getString());
        String result = found == null ? null
                : GuideText.shorten(found, Math.max(40, BlockFinder.CONFIG.guideHoverMaxChars));
        if (CACHE.size() > 2048) {
            CACHE.clear();
        }
        CACHE.put(key, Optional.ofNullable(result));
        return result;
    }

    private static void buildAsync() {
        if (building || built) {
            return;
        }
        building = true;
        Thread thread = new Thread(() -> {
            try {
                List<String> index = build();
                sentences = index;
                built = true;
                builtAt = System.currentTimeMillis();
            } catch (Throwable ignored) {
                built = true;
            } finally {
                building = false;
            }
        }, "blockfinder-guide-index");
        thread.setDaemon(true);
        thread.start();
    }

    private static List<String> build() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getResourceManager() == null) {
            return List.of();
        }
        String language = minecraft.getLanguageManager().getSelected();
        Map<ResourceLocation, Resource> files = new HashMap<>();
        for (String prefix : PREFIXES) {
            try {
                files.putAll(minecraft.getResourceManager().listResources(prefix,
                        GuideIndex::isGuideFile));
            } catch (Throwable ignored) {
            }
        }
        List<String> preferred = new ArrayList<>();
        List<String> english = new ArrayList<>();
        List<String> fallback = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        int parsed = 0;
        for (Map.Entry<ResourceLocation, Resource> entry : files.entrySet()) {
            if (parsed++ >= MAX_FILES || preferred.size() >= MAX_SENTENCES) {
                break;
            }
            String path = entry.getKey().getPath().toLowerCase(java.util.Locale.ROOT);
            List<String> target = path.contains("/" + language.toLowerCase(java.util.Locale.ROOT) + "/")
                    ? preferred
                    : path.contains("/en_us/") ? english : fallback;
            try (InputStream stream = entry.getValue().open()) {
                byte[] bytes = stream.readNBytes(MAX_FILE_BYTES);
                String text = new String(bytes, StandardCharsets.UTF_8);
                if (path.endsWith(".json")) {
                    collect(JsonParser.parseString(text), target, seen);
                } else {
                    // GuideME / markdown guides: plain prose.
                    for (String sentence : GuideText.sentences(text)) {
                        if (seen.add(sentence)) {
                            target.add(sentence);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (!preferred.isEmpty()) {
            return preferred;
        }
        return !english.isEmpty() ? english : fallback;
    }

    private static boolean isGuideFile(ResourceLocation location) {
        String path = location.getPath().toLowerCase(java.util.Locale.ROOT);
        return path.endsWith(".json") || path.endsWith(".md") || path.endsWith(".txt");
    }

    private static void collect(JsonElement element, List<String> out, java.util.Set<String> seen) {
        if (element == null || out.size() >= MAX_SENTENCES) {
            return;
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            for (Map.Entry<String, JsonElement> field : object.entrySet()) {
                String key = field.getKey().toLowerCase(java.util.Locale.ROOT);
                JsonElement value = field.getValue();
                if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                        && isTextKey(key)) {
                    for (String sentence : GuideText.sentences(value.getAsString())) {
                        if (seen.add(sentence)) {
                            out.add(sentence);
                        }
                    }
                } else {
                    collect(value, out, seen);
                }
            }
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                collect(child, out, seen);
            }
        }
    }

    private static boolean isTextKey(String key) {
        return switch (key) {
            case "text", "name", "title", "description", "content", "subtitle" -> true;
            default -> false;
        };
    }
}
