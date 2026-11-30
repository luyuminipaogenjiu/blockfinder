package com.blockfinder.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Visited marks for structures, per save. Purely manual: structure positions are not synced. */
public final class StructureTracker {

    private static final String FILE_NAME = "blockfinder-structures.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type TYPE = new TypeToken<LinkedHashMap<String, LinkedHashSet<String>>>() {
    }.getType();
    private static final Map<String, Set<String>> DATA = new LinkedHashMap<>();
    private static boolean loaded;
    private static boolean dirty;
    private static long lastSave;

    private StructureTracker() {
    }

    private static Set<String> current() {
        load();
        return DATA.computeIfAbsent(BiomeTracker.worldKey(), key -> new LinkedHashSet<>());
    }

    public static boolean isVisited(String id) {
        return current().contains(id);
    }

    public static void setVisited(String id, boolean visited) {
        if (visited ? current().add(id) : current().remove(id)) {
            dirty = true;
        }
    }

    public static int visitedCount() {
        return current().size();
    }

    public static void tick() {
        if (!dirty) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastSave < 1500L) {
            return;
        }
        dirty = false;
        lastSave = now;
        save();
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path path = file();
        if (!Files.isRegularFile(path)) {
            return;
        }
        try {
            Map<String, Set<String>> parsed = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), TYPE);
            if (parsed != null) {
                DATA.putAll(parsed);
            }
        } catch (IOException | RuntimeException error) {
            com.blockfinder.BlockFinder.LOGGER.debug("[BlockFinder] data save failed", error);
        }
    }

    private static void save() {
        try {
            Path path = file();
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, GSON.toJson(DATA, TYPE), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException error) {
            com.blockfinder.BlockFinder.LOGGER.debug("[BlockFinder] data save failed", error);
        }
    }
}
