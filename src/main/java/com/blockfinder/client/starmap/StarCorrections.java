package com.blockfinder.client.starmap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Optional local corrections: config/blockfinder-starmap-corrections.json.
 * Example: {"attributes":[{"attribute":"minecraft:generic.attack_damage","flat":2,"note":"模组公式修正"}]}
 */
public final class StarCorrections {

    public record Correction(double flat, String note) {
    }

    private static Map<String, Correction> cache;
    private static long loadedAt;

    private StarCorrections() {
    }

    public static void invalidate() {
        cache = null;
    }

    public static Correction get(String attributeId) {
        long now = System.currentTimeMillis();
        if (cache == null || now - loadedAt > 5000L) {
            cache = load();
            loadedAt = now;
        }
        return cache.get(attributeId);
    }

    private static Map<String, Correction> load() {
        Map<String, Correction> out = new HashMap<>();
        Path path = FMLPaths.CONFIGDIR.get().resolve("blockfinder-starmap-corrections.json");
        if (!Files.isRegularFile(path)) {
            return out;
        }
        try {
            String json = Files.readString(path, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("attributes") || !root.get("attributes").isJsonArray()) {
                return out;
            }
            for (JsonElement element : root.getAsJsonArray("attributes")) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject entry = element.getAsJsonObject();
                String attribute = entry.has("attribute") ? entry.get("attribute").getAsString() : "";
                if (attribute.isBlank()) {
                    continue;
                }
                double flat = entry.has("flat") ? entry.get("flat").getAsDouble() : 0.0;
                String note = entry.has("note") ? entry.get("note").getAsString() : "";
                out.put(attribute, new Correction(flat, note));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }
}
