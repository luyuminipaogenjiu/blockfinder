package com.blockfinder.search;

import com.blockfinder.util.Tr;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Recognises "loot container" blocks by id, which works for vanilla and for mods that add
 * chest variants (Quark's per-wood chests, for example) without depending on their classes.
 */
public final class LootContainers {

    private LootContainers() {
    }

    public static boolean isLootContainer(BlockState state) {
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (key == null) {
            return false;
        }
        String namespace = key.getNamespace();
        String path = key.getPath();
        // Lootr keeps its own namespace and every container there is a loot container.
        if ("lootr".equals(namespace)) {
            return true;
        }
        // Ender chests are storage, not loot.
        if ("ender_chest".equals(path)) {
            return false;
        }
        return "chest".equals(path)
                || "trapped_chest".equals(path)
                || "barrel".equals(path)
                || "shulker_box".equals(path)
                || path.endsWith("_chest")
                || path.endsWith("_barrel")
                || path.endsWith("_shulker_box");
    }

    /** User-facing alias tokens accepted by the search box. */
    public static boolean isAlias(String token) {
        return "loot".equalsIgnoreCase(token)
                || "loot_container".equalsIgnoreCase(token)
                || "loot_containers".equalsIgnoreCase(token)
                || Tr.get("箱子").equals(token)
                || Tr.get("战利品箱子").equals(token);
    }
}
