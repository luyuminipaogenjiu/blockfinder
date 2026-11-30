package com.blockfinder.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.blockfinder.search.LootContainers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Small compatibility layer for the "Lootr" mod.
 *
 * <p>Lootr decides whether a container was already looted <b>per player</b> on the server, and that
 * flag is never synced to the client. What we can do is remember every Lootr container the player
 * right-clicks, which is exactly the moment it becomes "opened" for them. Those positions are then
 * skipped by the scanner/navigation so the mod only points at containers that still have loot.</p>
 */
public final class LootrCompat {

    private static final String NAMESPACE = "lootr";
    private static final String FILE_NAME = "blockfinder-lootr.json";
    private static final int PER_DIMENSION_CAP = 5000;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type TYPE = new TypeToken<LinkedHashMap<String, LinkedHashSet<Long>>>() {
    }.getType();

    private static final Map<String, Set<Long>> OPENED = new LinkedHashMap<>();
    private static boolean loaded;
    private static boolean dirty;
    private static long lastSave;

    private LootrCompat() {
    }

    /**
     * Namespace {@code lootr}, but also any block whose path mentions lootr: the Quark integration
     * registers its chests as {@code quark:lootr_<wood>_chest}, for example.
     */
    public static boolean isLootr(BlockState state) {
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (key == null) {
            return false;
        }
        return NAMESPACE.equals(key.getNamespace()) || key.getPath().contains(NAMESPACE);
    }

    /**
     * Last resort for integrations that hide the id completely: ask the block entity. Lootr classes
     * are not obfuscated, so a class-name check is safe and does not link against the mod.
     */
    public static boolean isLootr(Level level, BlockPos pos, BlockState state) {
        if (isLootr(state)) {
            return true;
        }
        if (!LootContainers.isLootContainer(state)) {
            return false;
        }
        BlockEntity blockEntity = level.getBlockEntity(pos);
        return blockEntity != null
                && blockEntity.getClass().getName().toLowerCase(Locale.ROOT).contains(NAMESPACE);
    }

    public static boolean isOpened(Level level, BlockPos pos) {
        load();
        Set<Long> positions = OPENED.get(dimension(level));
        return positions != null && positions.contains(pos.asLong());
    }

    /** Called when the player right-clicks a Lootr container: from now on it no longer navigates. */
    public static void markOpened(Level level, BlockPos pos) {
        load();
        Set<Long> positions = OPENED.computeIfAbsent(dimension(level), key -> new LinkedHashSet<>());
        if (!positions.add(pos.asLong())) {
            return;
        }
        while (positions.size() > PER_DIMENSION_CAP) {
            Iterator<Long> iterator = positions.iterator();
            if (!iterator.hasNext()) {
                break;
            }
            iterator.next();
            iterator.remove();
        }
        dirty = true;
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

    private static String dimension(Level level) {
        return level.dimension().location().toString();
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
            String text = Files.readString(path, StandardCharsets.UTF_8);
            Map<String, Set<Long>> parsed = GSON.fromJson(text, TYPE);
            if (parsed != null) {
                for (Map.Entry<String, Set<Long>> entry : parsed.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        OPENED.put(entry.getKey(), new LinkedHashSet<>(entry.getValue()));
                    }
                }
            }
        } catch (IOException | RuntimeException error) {
            // A corrupt cache only costs navigation accuracy, never a crash.
        }
    }

    private static void save() {
        try {
            Path path = file();
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, GSON.toJson(OPENED, TYPE), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ignored) {
            // Best effort: the cache is an optimisation, not required state.
        }
    }
}
