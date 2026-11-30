package com.blockfinder.client.accessory;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.loading.FMLPaths;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Snapshot of accessory items seen in the player inventory or storage screens. Stacks are keyed by
 * registry id plus NBT so different rolls of the same item are all kept, and the whole snapshot is
 * persisted to config/blockfinder-snapshot.nbt.
 */
public final class SnapshotStore {

    /** added = new entries, total = snapshot size, slots = slots inspected. */
    public record Result(int added, int total, int slots) {
    }

    private static final Map<String, ItemStack> SNAPSHOT = new LinkedHashMap<>();
    private static final Map<String, Integer> COUNTS = new LinkedHashMap<>();
    private static final int LIMIT = 4096;
    private static boolean loaded;

    private SnapshotStore() {
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("blockfinder-snapshot.nbt");
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path path = file();
        if (!Files.isRegularFile(path)) {
            return;
        }
        try {
            CompoundTag root = NbtIo.readCompressed(path.toFile());
            ListTag list = root.getList("items", 10);
            for (int i = 0; i < list.size(); i++) {
                ItemStack stack = ItemStack.of(list.getCompound(i));
                if (stack.isEmpty()) {
                    continue;
                }
                String key = key(stack);
                if (key != null) {
                    SNAPSHOT.putIfAbsent(key, stack);
                }
            }
            CompoundTag counts = root.getCompound("counts");
            for (String id : counts.getAllKeys()) {
                COUNTS.put(id, Math.max(1, counts.getInt(id)));
            }
        } catch (Exception ignored) {
        }
    }

    private static void save() {
        try {
            CompoundTag root = new CompoundTag();
            ListTag list = new ListTag();
            for (ItemStack stack : SNAPSHOT.values()) {
                list.add(stack.save(new CompoundTag()));
            }
            root.put("items", list);
            NbtIo.writeCompressed(root, file().toFile());
        } catch (Exception ignored) {
        }
    }

    private static String key(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) {
            return null;
        }
        // One record per item id; different NBT rolls would otherwise pile up on repeated captures.
        return id.toString();
    }

    /** Capture the local player inventory and equipped Curios; works without any screen. */
    public static Result captureInventory(net.minecraft.world.entity.player.Player player) {
        ensureLoaded();
        int before = SNAPSHOT.size();
        if (player == null || !AccessoryOptimizer.available()) {
            return new Result(0, SNAPSHOT.size(), 0);
        }
        Map<String, Integer> seen = new java.util.HashMap<>();
        for (ItemStack stack : player.getInventory().items) {
            countInto(seen, stack, player);
            add(stack, player);
        }
        for (ItemStack stack : player.getInventory().offhand) {
            countInto(seen, stack, player);
            add(stack, player);
        }
        for (ItemStack stack : player.getInventory().armor) {
            countInto(seen, stack, player);
            add(stack, player);
        }
        for (AccessoryOptimizer.Equipped equipped : AccessoryOptimizer.equipped(player)) {
            countInto(seen, equipped.stack(), player);
            add(equipped.stack(), player);
        }
        boolean changed = SNAPSHOT.size() != before;
        for (Map.Entry<String, Integer> entry : seen.entrySet()) {
            int old = COUNTS.getOrDefault(entry.getKey(), 0);
            if (entry.getValue() > old) {
                COUNTS.put(entry.getKey(), entry.getValue());
                changed = true;
            }
        }
        if (changed) {
            save();
        }
        return new Result(SNAPSHOT.size() - before, SNAPSHOT.size(), 41);
    }

    public static Result capture(AbstractContainerScreen<?> screen) {
        ensureLoaded();
        int before = SNAPSHOT.size();
        int slots = 0;
        var player = Minecraft.getInstance().player;
        if (player == null || !AccessoryOptimizer.available()) {
            return new Result(0, SNAPSHOT.size(), 0);
        }
        for (Slot slot : screen.getMenu().slots) {
            slots++;
            add(slot.getItem(), player);
        }
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        int[] budget = {4000};
        scan(screen, 2, seen, budget, player);
        scan(screen.getMenu(), 2, seen, budget, player);
        if (SNAPSHOT.size() != before) {
            save();
        }
        return new Result(SNAPSHOT.size() - before, SNAPSHOT.size(), slots);
    }

    private static void scan(Object target, int depth, Set<Object> seen, int[] budget,
                             net.minecraft.world.entity.player.Player player) {
        if (target == null || depth < 0 || budget[0] <= 0) {
            return;
        }
        if (target instanceof ItemStack stack) {
            add(stack, player);
            return;
        }
        String name = target.getClass().getName();
        if (name.startsWith("java.") || name.startsWith("com.mojang")
                || name.startsWith("net.minecraft.client.Minecraft")
                || name.startsWith("net.minecraft.world.level.Level")
                || name.startsWith("net.minecraft.world.entity.player.Player")) {
            return;
        }
        if (!seen.add(target)) {
            return;
        }
        if (target instanceof Iterable<?> iterable) {
            for (Object value : iterable) {
                budget[0]--;
                scan(value, depth - 1, seen, budget, player);
                if (budget[0] <= 0) {
                    return;
                }
            }
            return;
        }
        if (target instanceof Map<?, ?> map) {
            for (Object value : map.values()) {
                budget[0]--;
                scan(value, depth - 1, seen, budget, player);
                if (budget[0] <= 0) {
                    return;
                }
            }
            return;
        }
        if (target.getClass().isArray()) {
            int length = java.lang.reflect.Array.getLength(target);
            for (int i = 0; i < length; i++) {
                budget[0]--;
                scan(java.lang.reflect.Array.get(target, i), depth - 1, seen, budget, player);
            }
            return;
        }
        Class<?> cursor = target.getClass();
        while (cursor != null && cursor != Object.class) {
            for (Field field : cursor.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                if (budget[0]-- <= 0) {
                    return;
                }
                try {
                    field.setAccessible(true);
                    scan(field.get(target), depth - 1, seen, budget, player);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                }
            }
            cursor = cursor.getSuperclass();
        }
    }

    private static void countInto(Map<String, Integer> seen, ItemStack stack,
                                  net.minecraft.world.entity.player.Player player) {
        if (stack == null || stack.isEmpty() || AccessoryOptimizer.eligibleSlots(stack, player).isEmpty()) {
            return;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id != null) {
            seen.merge(id.toString(), 1, Integer::sum);
        }
    }

    private static boolean add(ItemStack stack, net.minecraft.world.entity.player.Player player) {
        if (stack == null || stack.isEmpty() || SNAPSHOT.size() >= LIMIT) {
            return false;
        }
        if (AccessoryOptimizer.eligibleSlots(stack, player).isEmpty()) {
            return false;
        }
        String key = key(stack);
        if (key == null || SNAPSHOT.containsKey(key)) {
            return false;
        }
        SNAPSHOT.put(key, stack.copy());
        return true;
    }

    /** Manual add by registry id (for testing entries not currently carried). */
    public static boolean add(String id) {
        ensureLoaded();
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) {
            return false;
        }
        var item = BuiltInRegistries.ITEM.get(key);
        var player = Minecraft.getInstance().player;
        ItemStack stack = new ItemStack(item);
        if (player != null && AccessoryOptimizer.eligibleSlots(stack, player).isEmpty()) {
            return false;
        }
        String mapKey = key(stack);
        if (mapKey == null) {
            return false;
        }
        SNAPSHOT.putIfAbsent(mapKey, stack);
        save();
        return true;
    }

    /** Remove every entry whose registry id matches. */
    public static boolean remove(String id) {
        ensureLoaded();
        boolean removed = SNAPSHOT.remove(id) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    /** Replace all entries of one id with a fresh stack of another id. */
    public static boolean replace(String oldId, String newId) {
        ensureLoaded();
        ResourceLocation key = ResourceLocation.tryParse(newId);
        if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) {
            return false;
        }
        boolean existed = SNAPSHOT.remove(oldId) != null;
        if (!existed) {
            return false;
        }
        SNAPSHOT.put(key(new ItemStack(BuiltInRegistries.ITEM.get(key))), new ItemStack(BuiltInRegistries.ITEM.get(key)));
        save();
        return true;
    }

    public static void clear() {
        ensureLoaded();
        SNAPSHOT.clear();
        save();
    }

    public static int size() {
        ensureLoaded();
        return SNAPSHOT.size();
    }

    public static List<ItemStack> stacks() {
        ensureLoaded();
        List<ItemStack> list = new ArrayList<>();
        for (ItemStack stack : SNAPSHOT.values()) {
            list.add(stack.copy());
        }
        return list;
    }

    /** Distinct registry ids currently in the snapshot. */
    public static Set<String> ids() {
        ensureLoaded();
        return new java.util.LinkedHashSet<>(SNAPSHOT.keySet());
    }

    /** One record per id, so this is 1 when present and 0 otherwise. */
    public static int count(String id) {
        ensureLoaded();
        return SNAPSHOT.containsKey(id) ? 1 : 0;
    }
}
