package com.blockfinder.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tracks visited biomes and a few visited positions per biome, stored per save (singleplayer level
 * name or multiplayer server address) so different worlds do not share progress.
 */
public final class BiomeTracker {

    private static final String FILE_NAME = "blockfinder-biomes-v2.json";
    private static final int POSITIONS_PER_BIOME = 8;
    private static final int POSITION_GRID = 128;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type TYPE =
            new TypeToken<LinkedHashMap<String, LinkedHashMap<String, Entry>>>() {
            }.getType();

    public static final class Pos {
        public String dimension = "";
        public int x;
        public int y;
        public int z;
        public long at;
    }

    public static final class Entry {
        public List<Pos> positions = new ArrayList<>();
    }

    private static final Map<String, LinkedHashMap<String, Entry>> DATA = new LinkedHashMap<>();
    private static boolean loaded;
    private static boolean dirty;
    private static long lastSave;
    private static String worldKey = "";

    private BiomeTracker() {
    }

    public static String worldKey() {
        if (!worldKey.isEmpty()) {
            return worldKey;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getSingleplayerServer() != null) {
            worldKey = "sp:" + minecraft.getSingleplayerServer().getWorldData().getLevelName();
        } else if (minecraft.getCurrentServer() != null) {
            worldKey = "mp:" + minecraft.getCurrentServer().ip;
        } else {
            worldKey = "unknown";
        }
        return worldKey;
    }

    private static Map<String, Entry> current() {
        load();
        return DATA.computeIfAbsent(worldKey(), key -> new LinkedHashMap<>());
    }

    public static boolean isVisited(String id) {
        return current().containsKey(id);
    }

    public static void setVisited(String id, boolean visited) {
        Map<String, Entry> entries = current();
        if (visited) {
            entries.computeIfAbsent(id, key -> new Entry());
        } else {
            entries.remove(id);
        }
        dirty = true;
    }

    public static int visitedCount() {
        return current().size();
    }

    public static List<Pos> positions(String id) {
        Entry entry = current().get(id);
        return entry == null ? List.of() : entry.positions;
    }

    /** Records the biome the player is standing in, plus a coarse position sample. */
    public static void track(Level level, BlockPos pos) {
        String id = level.getBiome(pos).unwrapKey().map(key -> key.location().toString()).orElse(null);
        if (id == null) {
            return;
        }
        Entry entry = current().computeIfAbsent(id, key -> new Entry());
        dirty = true;
        String dimension = level.dimension().location().toString();
        for (Pos existing : entry.positions) {
            if (existing.dimension.equals(dimension)
                    && Math.abs(existing.x - pos.getX()) < POSITION_GRID
                    && Math.abs(existing.z - pos.getZ()) < POSITION_GRID) {
                return;
            }
        }
        Pos sample = new Pos();
        sample.dimension = dimension;
        sample.x = pos.getX();
        sample.y = pos.getY();
        sample.z = pos.getZ();
        sample.at = System.currentTimeMillis();
        entry.positions.add(sample);
        while (entry.positions.size() > POSITIONS_PER_BIOME) {
            entry.positions.remove(0);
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

    @SuppressWarnings("unchecked")
    public static Set<ResourceKey<Biome>> allBiomes(Level level) {
        Set<ResourceKey<Biome>> keys = new LinkedHashSet<>();
        level.registryAccess().registry(Registries.BIOME).ifPresent(registry ->
                registry.keySet().forEach(key -> keys.add(ResourceKey.create(Registries.BIOME, key))));
        return keys;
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
            Map<String, LinkedHashMap<String, Entry>> parsed =
                    GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), TYPE);
            if (parsed != null) {
                DATA.putAll(parsed);
            }
        } catch (IOException | RuntimeException error) {
            com.blockfinder.BlockFinder.LOGGER.debug("[BlockFinder] biome data load failed", error);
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
