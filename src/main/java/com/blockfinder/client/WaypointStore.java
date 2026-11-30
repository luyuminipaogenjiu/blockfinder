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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Saved waypoints, per save, used by the waypoint screen and biome detail. */
public final class WaypointStore {

    public static final class Waypoint {
        public String name = "";
        public String dimension = "";
        public int x;
        public int y;
        public int z;

        public Waypoint() {
        }

        public Waypoint(String name, String dimension, int x, int y, int z) {
            this.name = name;
            this.dimension = dimension;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private static final String FILE_NAME = "blockfinder-waypoints.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type TYPE = new TypeToken<LinkedHashMap<String, ArrayList<Waypoint>>>() {
    }.getType();
    private static final Map<String, ArrayList<Waypoint>> DATA = new LinkedHashMap<>();
    private static boolean loaded;
    private static boolean dirty;
    private static long lastSave;

    private WaypointStore() {
    }

    public static List<Waypoint> list() {
        load();
        return DATA.computeIfAbsent(BiomeTracker.worldKey(), key -> new ArrayList<>());
    }

    public static void add(Waypoint waypoint) {
        list().add(waypoint);
        dirty = true;
    }

    public static void markDirty() {
        dirty = true;
    }

    public static void rename(int index, String name) {
        List<Waypoint> list = list();
        if (index >= 0 && index < list.size() && name != null && !name.isBlank()) {
            list.get(index).name = name.trim();
            dirty = true;
        }
    }

    public static void remove(int index) {
        List<Waypoint> list = list();
        if (index >= 0 && index < list.size()) {
            list.remove(index);
            dirty = true;
        }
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
            Map<String, ArrayList<Waypoint>> parsed =
                    GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), TYPE);
            if (parsed != null) {
                DATA.putAll(parsed);
            }
        } catch (IOException | RuntimeException error) {
            com.blockfinder.BlockFinder.LOGGER.debug("[BlockFinder] waypoint load failed", error);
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
            com.blockfinder.BlockFinder.LOGGER.debug("[BlockFinder] waypoint save failed", error);
        }
    }
}
