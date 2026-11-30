package com.blockfinder.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ChunkStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Counts every non-air block inside the scan radius, for the block overview screen.
 *
 * <p>Unlike the highlight scanner this cannot skip sections by palette, so it is time-boxed to a
 * few milliseconds per tick and only runs while the overview screen is open.</p>
 */
public final class BlockCensus {

    public static final BlockCensus INSTANCE = new BlockCensus();

    private final Map<String, Integer> counts = new HashMap<>();
    private final Map<String, String> names = new HashMap<>();
    private final Map<String, List<String>> tags = new HashMap<>();
    private final Map<String, Integer> tagCounts = new LinkedHashMap<>();
    private long countVersion;
    private long tagCountVersion = -1L;
    private final List<ChunkPos> queue = new ArrayList<>();
    private int cursor;
    private boolean scanning;
    private boolean skipSoft;
    private long scannedBlocks;
    private final java.util.Set<Block> excluded = new java.util.HashSet<>();

    private BlockCensus() {
    }

    public void start(Minecraft minecraft, int radiusChunks, boolean skipSoft) {
        this.skipSoft = skipSoft;
        this.excluded.clear();
        for (String id : com.blockfinder.BlockFinder.CONFIG.blacklist) {
            net.minecraft.resources.ResourceLocation key = net.minecraft.resources.ResourceLocation.tryParse(id);
            if (key != null) {
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(key).ifPresent(this.excluded::add);
            }
        }
        this.counts.clear();
        this.names.clear();
        this.tags.clear();
        this.tagCounts.clear();
        this.countVersion++;
        this.tagCountVersion = -1L;
        this.queue.clear();
        this.cursor = 0;
        this.scannedBlocks = 0;
        this.scanning = false;
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        ChunkPos center = minecraft.player.chunkPosition();
        int radius = Math.max(1, radiusChunks);
        double limit = (radius + 0.5) * (radius + 0.5);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz <= limit) {
                    this.queue.add(new ChunkPos(center.x + dx, center.z + dz));
                }
            }
        }
        final int cx = center.x;
        final int cz = center.z;
        this.queue.sort(Comparator.comparingInt(pos -> {
            int dx = pos.x - cx;
            int dz = pos.z - cz;
            return dx * dx + dz * dz;
        }));
        this.scanning = !this.queue.isEmpty();
    }

    public void stop() {
        this.scanning = false;
    }

    /** Scans for at most a few milliseconds so the screen stays responsive. */
    public void tick(Minecraft minecraft) {
        if (!this.scanning || minecraft.level == null) {
            return;
        }
        long deadline = System.nanoTime() + 4_000_000L;
        while (this.cursor < this.queue.size() && System.nanoTime() < deadline) {
            this.scanChunk(minecraft, this.queue.get(this.cursor++));
        }
        if (this.cursor >= this.queue.size()) {
            this.scanning = false;
        }
    }

    private void scanChunk(Minecraft minecraft, ChunkPos pos) {
        LevelChunk chunk = minecraft.level.getChunkSource().getChunk(pos.x, pos.z, ChunkStatus.FULL, false);
        if (chunk == null) {
            return;
        }
        LevelChunkSection[] sections = chunk.getSections();
        int minSectionY = minecraft.level.getMinBuildHeight() >> 4;
        for (int index = 0; index < sections.length; index++) {
            LevelChunkSection section = sections[index];
            if (section == null || section.hasOnlyAir()
                    || !section.maybeHas(state -> !state.isAir() && !this.excluded.contains(state.getBlock()))) {
                continue;
            }
            int baseY = (minSectionY + index) * 16;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        if (state.isAir()) {
                            continue;
                        }
                        Block block = state.getBlock();
                        if (this.excluded.contains(block) || (this.skipSoft && isSoft(block, state))) {
                            continue;
                        }
                        this.scannedBlocks++;
                        String id = BuiltInRegistries.BLOCK.getKey(block).toString();
                        if (!this.names.containsKey(id)) {
                            this.names.put(id, block.getName().getString());
                            this.tags.put(id, tagsOf(block));
                        }
                        this.counts.merge(id, 1, Integer::sum);
                        this.countVersion++;
                    }
                }
            }
        }
    }

    /** Fluids and small plants/leaves, the blocks that bloat the overview list. */
    private static boolean isSoft(Block block, BlockState state) {
        if (block instanceof net.minecraft.world.level.block.LiquidBlock) {
            return true;
        }
        if (block instanceof net.minecraft.world.level.block.LeavesBlock
                || block instanceof net.minecraft.world.level.block.BushBlock) {
            return true;
        }
        return false;
    }

    /** All block tags of a block, cached for the lifetime of this census. */
    private static List<String> tagsOf(Block block) {
        try {
            return block.builtInRegistryHolder().tags()
                    .map(tag -> tag.location().toString())
                    .sorted()
                    .toList();
        } catch (RuntimeException ignored) {
            // Some modded holders are not tag-bound during a reload; fall back to testing the
            // registry's tag list directly. This runs once per distinct block id.
            try {
                List<String> out = new ArrayList<>();
                for (var tag : BuiltInRegistries.BLOCK.getTagNames().toList()) {
                    if (block.defaultBlockState().is(tag)) {
                        out.add(tag.location().toString());
                    }
                }
                out.sort(String::compareTo);
                return out;
            } catch (RuntimeException ignoredAgain) {
                return List.of();
            }
        }
    }

    public Map<String, Integer> counts() {
        return this.counts;
    }

    public String name(String id) {
        return this.names.getOrDefault(id, id);
    }

    /** Block tag ids for one block, e.g. {@code minecraft:logs}. */
    public List<String> tags(String id) {
        return this.tags.getOrDefault(id, List.of());
    }

    /** How many detected blocks carry each tag; recomputed lazily after the counts change. */
    public Map<String, Integer> tagCounts() {
        if (this.tagCountVersion != this.countVersion) {
            this.tagCounts.clear();
            for (Map.Entry<String, Integer> entry : this.counts.entrySet()) {
                for (String tag : this.tags.getOrDefault(entry.getKey(), List.of())) {
                    this.tagCounts.merge(tag, entry.getValue(), Integer::sum);
                }
            }
            this.tagCountVersion = this.countVersion;
        }
        return this.tagCounts;
    }

    public boolean isScanning() {
        return this.scanning;
    }

    public int progress() {
        return this.queue.isEmpty() ? 100 : Math.min(100, (int) (this.cursor * 100L / this.queue.size()));
    }

    public long scannedBlocks() {
        return this.scannedBlocks;
    }
}
