package com.blockfinder.search;

import com.blockfinder.util.Tr;

import com.blockfinder.BlockFinder;
import com.blockfinder.BlockFinderConfig;
import com.blockfinder.client.Alerts;
import com.blockfinder.client.LootrCompat;
import com.blockfinder.util.NearestSelector;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Incremental chunk scan for every enabled block target.
 *
 * <p>A few chunks per tick are inspected and the new result set only replaces the old one
 * when the sweep is complete, so highlights keep their place (no flicker) while re-scanning.</p>
 */
public final class SearchManager {

    public static final SearchManager INSTANCE = new SearchManager();

    /** One enabled row of the list, already parsed, with the colour it draws in. */
    public static final class Target {
        public final String id;
        public final BlockFilter filter;
        public final int color;
        public final int index;

        Target(String id, BlockFilter filter, int color, int index) {
            this.id = id;
            this.filter = filter;
            this.color = color;
            this.index = index;
        }
    }

    /** Palette colour for the n-th auto-coloured target. */
    public static int autoColor(int index) {
        return PALETTE[Math.floorMod(index, PALETTE.length)];
    }

    /**
     * One highlighted block, carrying the colour/target it came from plus the bounding boxes the
     * renderer needs. The boxes are built once here so the render loops stop allocating them per frame.
     */
    public record BlockHit(BlockPos pos, int color, int targetIndex, net.minecraft.world.phys.AABB box,
                           net.minecraft.world.phys.AABB outline) {

        public static BlockHit of(BlockPos pos, int color, int targetIndex) {
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(pos);
            return new BlockHit(pos, color, targetIndex, box, box.inflate(0.002));
        }
    }

    /** Auto colours, used when the target has no explicit colour. */
    private static final int[] PALETTE = {
            0x33FF99, 0x4DA6FF, 0xFFD84D, 0xFF6B6B, 0xB86BFF, 0x4DFFFF, 0xFF9D4D, 0x9DFF4D
    };

    private final BlockFinderConfig config = BlockFinder.CONFIG;

    private List<Target> targets = Collections.emptyList();
    private List<BlockHit> highlights = new ArrayList<>();
    private final Map<String, Integer> counts = new LinkedHashMap<>();
    private final java.util.Set<String> rareIds = new java.util.HashSet<>();
    private final Map<String, Integer> committedCounts = new LinkedHashMap<>();
    private int skippedOpened;
    private final java.util.Set<Long> dirtyChunks = new java.util.HashSet<>();
    private long lastMiniScan;
    private final java.util.Set<Long> coveredChunks = new java.util.HashSet<>();
    private final CountLedger ledger = new CountLedger();
    private final java.util.Set<net.minecraft.world.level.block.Block> excluded = new java.util.HashSet<>();
    private java.util.List<ChunkPos> ringQueue = java.util.Collections.emptyList();
    private int ringCursor;
    private boolean ringScanning;
    private final java.util.List<BlockHit> ringFound = new ArrayList<>();
    private boolean scanning;
    private boolean highlightsDirty;
    private int adaptiveBudget;
    /** Throttles the "a chunk loaded after the last sweep" retry. */
    private long lastCoverageRetry;

    @Nullable
    private Level level;
    private List<ChunkPos> queue = Collections.emptyList();
    private int cursor;
    private NearestSelector<BlockHit> pending = new NearestSelector<>(1);
    private long lastSweepEnd = Long.MIN_VALUE;
    @Nullable
    private ChunkPos lastCenter;
    private int lastRadius = -1;

    private SearchManager() {
    }

    public List<BlockHit> getHighlights() {
        return this.highlights;
    }

    public int getTotalFound() {
        return this.ledger.total();
    }

    public boolean isScanning() {
        return this.scanning || this.ringScanning;
    }

    public boolean hasTargets() {
        return !this.targets.isEmpty();
    }

    /** How many blocks each list row matched during the current/last sweep. */
    public Map<String, Integer> getCounts() {
        return this.ledger.counts();
    }

    public int getProgressPercent() {
        if (this.ringScanning) {
            return this.ringQueue.isEmpty()
                    ? 100 : Math.min(100, (int) (this.ringCursor * 100L / this.ringQueue.size()));
        }
        if (this.queue.isEmpty()) {
            return 100;
        }
        return Math.min(100, (int) (this.cursor * 100L / this.queue.size()));
    }

    /** Rebuilds the active target list from the config entries and starts over. */
    public void apply(List<BlockFinderConfig.TargetEntry> entries) {
        List<Target> parsed = new ArrayList<>();
        for (BlockFinderConfig.TargetEntry entry : entries) {
            if (entry == null || !entry.enabled || entry.id == null || entry.id.isBlank()) {
                continue;
            }
            BlockFilter filter = BlockFilter.parse(entry.id);
            if (filter.isValid()) {
                int color = entry.color != 0 ? (entry.color & 0xFFFFFF) : PALETTE[parsed.size() % PALETTE.length];
                parsed.add(new Target(entry.id, filter, color, parsed.size()));
            }
        }
        this.rareIds.clear();
        this.committedCounts.clear();
        for (BlockFinderConfig.TargetEntry entry : entries) {
            if (entry != null && entry.enabled && entry.rare && entry.id != null) {
                this.rareIds.add(entry.id);
            }
        }
        this.excluded.clear();
        for (String id : this.config.blacklist) {
            net.minecraft.resources.ResourceLocation key = net.minecraft.resources.ResourceLocation.tryParse(id);
            if (key != null) {
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(key)
                        .ifPresent(this.excluded::add);
            }
        }
        // F9 (and quick-add) re-apply the same target list. Keep the current highlights visible
        // until the new sweep replaces them, otherwise every refresh makes all boxes disappear
        // for as long as the chunk scan takes.
        boolean keepHighlights = !parsed.isEmpty() && isPrefix(this.targets, parsed);
        this.targets = parsed;
        if (!keepHighlights) {
            this.highlights = new ArrayList<>();
        }
        this.highlightsDirty = false;
        this.dirtyChunks.clear();
        this.coveredChunks.clear();
        this.ledger.clear();
        this.ringScanning = false;
        this.ringQueue = java.util.Collections.emptyList();
        this.ringFound.clear();
        this.scanning = false;
        this.queue = Collections.emptyList();
        this.cursor = 0;
        this.pending = new NearestSelector<>(1);
        this.lastSweepEnd = Long.MIN_VALUE;
        this.lastCenter = null;
        this.lastRadius = -1;
        this.lastCoverageRetry = 0L;
    }

    /** True when the old target rows still occupy the same indices in the new list. */
    private static boolean isPrefix(List<Target> oldTargets, List<Target> newTargets) {
        if (oldTargets.size() > newTargets.size()) {
            return false;
        }
        for (int i = 0; i < oldTargets.size(); i++) {
            Target oldTarget = oldTargets.get(i);
            Target newTarget = newTargets.get(i);
            if (!oldTarget.id.equals(newTarget.id) || oldTarget.color != newTarget.color) {
                return false;
            }
        }
        return true;
    }

    public void clear() {
        apply(Collections.emptyList());
    }

    /** Called once per client tick. */
    public void tick(Minecraft minecraft) {
        ClientLevel currentLevel = minecraft.level;
        if (currentLevel == null || minecraft.player == null) {
            this.level = null;
            resetResults();
            return;
        }

        if (this.level != currentLevel) {
            this.level = currentLevel;
            resetResults();
        }

        if (this.targets.isEmpty()) {
            return;
        }

        ChunkPos center = minecraft.player.chunkPosition();
        long gameTime = currentLevel.getGameTime();

        if (!this.scanning && !this.ringScanning) {
            // Measure from the center of the last started sweep, not from last tick: normal
            // walking moves far less than one chunk per tick, so a per-tick comparison never
            // triggered the ring scan (highlights stopped updating until F9 forced a full scan).
            double movedX = this.lastCenter == null ? Double.MAX_VALUE : center.x - this.lastCenter.x;
            double movedZ = this.lastCenter == null ? Double.MAX_VALUE : center.z - this.lastCenter.z;
            boolean moved = movedX * movedX + movedZ * movedZ > 4.0;
            boolean stale = this.lastSweepEnd == Long.MIN_VALUE
                    || gameTime - this.lastSweepEnd >= this.config.rescanIntervalTicks;
            boolean radiusChanged = this.lastRadius != this.config.scanRadiusChunks;
            // If a full sweep found no loaded chunks at all (still joining the world), do not
            // restart it every tick; wait a second before trying again.
            boolean emptyCoverageRetry = this.coveredChunks.isEmpty()
                    && (this.lastSweepEnd == Long.MIN_VALUE || gameTime - this.lastSweepEnd >= 20L);
            boolean needsFull = this.queue.isEmpty() || radiusChanged
                    || (this.config.ringScan ? emptyCoverageRetry : (moved || stale));
            if (needsFull) {
                startSweep(minecraft, center);
            } else if (moved) {
                this.startRingSweep(minecraft, center);
            } else if (this.config.ringScan && gameTime - this.lastCoverageRetry >= 40L) {
                // Chunks can finish loading while the player stands still; retry the gaps a
                // couple of times per second so a late-loaded chunk is not ignored forever.
                this.lastCoverageRetry = gameTime;
                if (this.hasUncoveredChunks(center)) {
                    this.startRingSweep(minecraft, center);
                }
            }
        }

        this.processDirtyChunks(minecraft, gameTime);
        if (this.highlightsDirty && minecraft.player != null) {
            this.highlightsDirty = false;
            BlockPos origin = minecraft.player.blockPosition();
            double px = origin.getX() + 0.5;
            double py = origin.getY() + 0.5;
            double pz = origin.getZ() + 0.5;
            this.highlights.sort(Comparator.comparingDouble(hit ->
                    (hit.pos().getX() + 0.5 - px) * (hit.pos().getX() + 0.5 - px)
                            + (hit.pos().getY() + 0.5 - py) * (hit.pos().getY() + 0.5 - py)
                            + (hit.pos().getZ() + 0.5 - pz) * (hit.pos().getZ() + 0.5 - pz)));
            this.highlights = this.limitHits(this.highlights);
        }
        if (this.ringScanning) {
            this.tickRing(minecraft);
        }
        if (this.scanning) {
            int budget = Math.max(1, this.config.chunksPerTick);
            if (this.config.adaptiveScan) {
                if (this.adaptiveBudget <= 0 || this.adaptiveBudget > budget) {
                    this.adaptiveBudget = budget;
                }
                budget = this.adaptiveBudget;
            }
            long scanStart = System.nanoTime();
            int processed = 0;
            while (processed < budget && this.cursor < this.queue.size()) {
                scanChunk(minecraft, this.queue.get(this.cursor++));
                processed++;
            }
            if (this.config.adaptiveScan) {
                long elapsed = System.nanoTime() - scanStart;
                if (elapsed > 5_000_000L) {
                    this.adaptiveBudget = Math.max(4, budget - Math.max(1, budget / 4));
                } else if (elapsed < 1_500_000L) {
                    this.adaptiveBudget = Math.min(this.config.chunksPerTick, budget + 2);
                }
            }
            if (this.cursor >= this.queue.size()) {
                finishSweep(minecraft);
            }
        }
    }

    /** Clears every scan result and in-flight sweep when the world/level changes. */
    private void resetResults() {
        this.highlights = new ArrayList<>();
        this.ledger.clear();
        this.scanning = false;
        this.queue = Collections.emptyList();
        this.cursor = 0;
        this.pending = new NearestSelector<>(1);
        this.coveredChunks.clear();
        this.dirtyChunks.clear();
        this.highlightsDirty = false;
        this.ringScanning = false;
        this.ringQueue = java.util.Collections.emptyList();
        this.ringCursor = 0;
        this.ringFound.clear();
        this.lastSweepEnd = Long.MIN_VALUE;
        this.lastCenter = null;
        this.lastRadius = -1;
        this.lastCoverageRetry = 0L;
    }

    private void startSweep(Minecraft minecraft, ChunkPos center) {
        int radius = Math.max(1, this.config.scanRadiusChunks);
        List<ChunkPos> chunks = new ArrayList<>((radius * 2 + 1) * (radius * 2 + 1));
        double limit = (radius + 0.5) * (radius + 0.5);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > limit) {
                    continue;
                }
                chunks.add(new ChunkPos(center.x + dx, center.z + dz));
            }
        }
        final int centerX = center.x;
        final int centerZ = center.z;
        chunks.sort(Comparator.comparingInt(chunk -> {
            int dx = chunk.x - centerX;
            int dz = chunk.z - centerZ;
            return dx * dx + dz * dz;
        }));
        this.queue = chunks;
        this.cursor = 0;
        this.coveredChunks.clear();
        if (this.config.countCurrentArea) {
            this.ledger.clearChunks();
        }
        this.ringScanning = false;
        this.ringQueue = java.util.Collections.emptyList();
        this.ringFound.clear();
        this.pending = new NearestSelector<>(this.effectiveLimit());
        this.skippedOpened = 0;
        this.scanning = true;
        this.lastRadius = radius;
        this.lastCenter = center;
    }

    /** Re-scans a few dirty chunks per tick; also sweeps the 3x3 chunks around the player every second. */
    private void processDirtyChunks(Minecraft minecraft, long gameTime) {
        if (this.highlights == null) {
            return;
        }
        if (gameTime - this.lastMiniScan >= 20L && minecraft.player != null) {
            this.lastMiniScan = gameTime;
            ChunkPos center = minecraft.player.chunkPosition();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    this.dirtyChunks.add(new ChunkPos(center.x + dx, center.z + dz).toLong());
                }
            }
        }
        int processed = 0;
        java.util.Iterator<Long> iterator = this.dirtyChunks.iterator();
        while (iterator.hasNext() && processed < 3) {
            long packed = iterator.next();
            iterator.remove();
            this.rescanChunk(minecraft, new ChunkPos(packed));
            processed++;
        }
    }

    /** Recomputes the highlights of a single chunk and merges them back in. */
    private void rescanChunk(Minecraft minecraft, ChunkPos chunkPos) {
        ClientLevel level = minecraft.level;
        if (level == null) {
            return;
        }
        LevelChunk chunk = level.getChunkSource().getChunk(chunkPos.x, chunkPos.z, ChunkStatus.FULL, false);
        if (chunk == null) {
            return;
        }
        if (!(this.highlights instanceof ArrayList)) {
            this.highlights = new ArrayList<>(this.highlights);
        }
        this.highlights.removeIf(hit -> (hit.pos().getX() >> 4) == chunkPos.x
                && (hit.pos().getZ() >> 4) == chunkPos.z);
        List<BlockHit> found = new ArrayList<>();
        LevelChunkSection[] sections = chunk.getSections();
        int minSectionY = level.getMinBuildHeight() >> 4;
        int baseX = chunkPos.getMinBlockX();
        int baseZ = chunkPos.getMinBlockZ();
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
                        if (this.excluded.contains(state.getBlock()) || !this.matchesAny(state)) {
                            continue;
                        }
                        int worldX = baseX + x;
                        int worldY = baseY + y;
                        int worldZ = baseZ + z;
                        if (BlockFinder.CONFIG.yFilter
                                && (worldY < BlockFinder.CONFIG.yMin || worldY > BlockFinder.CONFIG.yMax)) {
                            continue;
                        }
                        if (BlockFinder.CONFIG.skipOpenedLootr) {
                            BlockPos check = new BlockPos(worldX, worldY, worldZ);
                            if (LootrCompat.isLootr(level, check, state) && LootrCompat.isOpened(level, check)) {
                                continue;
                            }
                        }
                        int targetIndex = this.targetIndexOf(state);
                        if (targetIndex < 0) {
                            continue;
                        }
                        found.add(BlockHit.of(new BlockPos(worldX, worldY, worldZ),
                                this.targets.get(targetIndex).color, targetIndex));
                    }
                }
            }
        }
        java.util.Map<String, Integer> newCounts = new java.util.HashMap<>();
        for (BlockHit hit : found) {
            newCounts.merge(this.targets.get(hit.targetIndex()).id, 1, Integer::sum);
        }
        this.ledger.updateChunk(chunkPos.toLong(), newCounts);
        this.highlights.addAll(found);
        // The chunk has now been fully scanned, so the next ring sweep must not scan it again
        // (that used to duplicate its hits and keep them alive after the chunk left the radius).
        this.coveredChunks.add(chunkPos.toLong());
        this.highlightsDirty = true;
    }
    /** The set of chunk keys inside the configured radius. */
    private java.util.Set<Long> chunkSet(ChunkPos center) {
        int radius = Math.max(1, this.config.scanRadiusChunks);
        java.util.Set<Long> set = new java.util.HashSet<>();
        double limit = (radius + 0.5) * (radius + 0.5);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz <= limit) {
                    set.add(new ChunkPos(center.x + dx, center.z + dz).toLong());
                }
            }
        }
        return set;
    }

    /** True when some chunk inside the scan circle has never been successfully scanned. */
    private boolean hasUncoveredChunks(ChunkPos center) {
        for (long key : this.chunkSet(center)) {
            if (!this.coveredChunks.contains(key)) {
                return true;
            }
        }
        return false;
    }

    /** Walking: only scan chunks that just entered the radius, and drop the ones left behind. */
    private void startRingSweep(Minecraft minecraft, ChunkPos center) {
        java.util.Set<Long> target = this.chunkSet(center);
        for (long key : new java.util.ArrayList<>(this.coveredChunks)) {
            if (!target.contains(key)) {
                ChunkPos gone = new ChunkPos(key);
                this.highlights.removeIf(hit -> (hit.pos().getX() >> 4) == gone.x
                        && (hit.pos().getZ() >> 4) == gone.z);
                this.ledger.dropChunk(key, this.config.countCurrentArea);
                this.coveredChunks.remove(key);
            }
        }
        java.util.List<ChunkPos> fresh = new ArrayList<>();
        for (long key : target) {
            if (!this.coveredChunks.contains(key)) {
                fresh.add(new ChunkPos(key));
            }
        }
        final int cx = center.x;
        final int cz = center.z;
        fresh.sort(Comparator.comparingInt(pos -> {
            int dx = pos.x - cx;
            int dz = pos.z - cz;
            return dx * dx + dz * dz;
        }));
        this.ringQueue = fresh;
        this.ringCursor = 0;
        this.ringFound.clear();
        this.ringScanning = !fresh.isEmpty();
        if (!this.ringScanning) {
            this.highlights = this.limitHits(this.highlights);
        }
        this.lastCenter = center;
    }

    /** Scans a few of the new chunks per tick. */
    private void tickRing(Minecraft minecraft) {
        int budget = Math.max(1, this.config.chunksPerTick);
        int processed = 0;
        while (processed < budget && this.ringCursor < this.ringQueue.size()) {
            ChunkPos pos = this.ringQueue.get(this.ringCursor++);
            java.util.Map<String, Integer> chunkMap = new java.util.HashMap<>();
            // Only a chunk that is actually loaded counts as covered. Marking not-yet-loaded
            // chunks as covered made them invisible to every later scan, so targets in the newly
            // loaded area stayed missing until F9 wiped the coverage set.
            if (this.collectChunk(minecraft, pos, this.ringFound, chunkMap)) {
                this.ledger.updateChunk(pos.toLong(), chunkMap);
                this.coveredChunks.add(pos.toLong());
            }
            processed++;
        }
        if (this.ringCursor >= this.ringQueue.size()) {
            this.finishRing(minecraft);
        }
    }

    private void finishRing(Minecraft minecraft) {
        this.ringScanning = false;
        this.ringQueue = java.util.Collections.emptyList();
        this.ringCursor = 0;
        if (!this.ringFound.isEmpty()) {
            this.highlights.addAll(this.ringFound);
            this.ringFound.clear();
            if (minecraft.player != null) {
                BlockPos origin = minecraft.player.blockPosition();
                double px = origin.getX() + 0.5;
                double py = origin.getY() + 0.5;
                double pz = origin.getZ() + 0.5;
                this.highlights.sort(Comparator.comparingDouble(hit ->
                        (hit.pos().getX() + 0.5 - px) * (hit.pos().getX() + 0.5 - px)
                                + (hit.pos().getY() + 0.5 - py) * (hit.pos().getY() + 0.5 - py)
                                + (hit.pos().getZ() + 0.5 - pz) * (hit.pos().getZ() + 0.5 - pz)));
            }
            this.highlights = this.limitHits(this.highlights);
        }
    }
    /** Full-sweep scan of one chunk: offers the hits to the nearest selector. */
    private void scanChunk(Minecraft minecraft, ChunkPos chunkPos) {
        List<BlockHit> found = new ArrayList<>();
        java.util.Map<String, Integer> chunkMap = new java.util.HashMap<>();
        if (!this.collectChunk(minecraft, chunkPos, found, chunkMap)) {
            // Not loaded yet: leave the chunk out of coveredChunks so the next sweep retries it.
            return;
        }
        this.ledger.putChunk(chunkPos.toLong(), chunkMap);
        BlockPos origin = minecraft.player == null ? BlockPos.ZERO : minecraft.player.blockPosition();
        double px = origin.getX() + 0.5;
        double py = origin.getY() + 0.5;
        double pz = origin.getZ() + 0.5;
        for (BlockHit hit : found) {
            double dx = hit.pos().getX() + 0.5 - px;
            double dy = hit.pos().getY() + 0.5 - py;
            double dz = hit.pos().getZ() + 0.5 - pz;
            this.pending.offer(hit, dx * dx + dy * dy + dz * dz);
        }
        this.coveredChunks.add(chunkPos.toLong());
    }
    private boolean collectChunk(Minecraft minecraft, ChunkPos chunkPos, List<BlockHit> out,
                                 java.util.Map<String, Integer> chunkCounts) {
        ClientLevel level = minecraft.level;
        if (level == null) {
            return false;
        }
        LevelChunk chunk = level.getChunkSource().getChunk(chunkPos.x, chunkPos.z, ChunkStatus.FULL, false);
        if (chunk == null) {
            return false;
        }

        LevelChunkSection[] sections = chunk.getSections();
        int minSectionY = level.getMinBuildHeight() >> 4;
        BlockPos origin = minecraft.player == null ? BlockPos.ZERO : minecraft.player.blockPosition();
        double originX = origin.getX() + 0.5;
        double originY = origin.getY() + 0.5;
        double originZ = origin.getZ() + 0.5;
        int baseX = chunkPos.getMinBlockX();
        int baseZ = chunkPos.getMinBlockZ();

        for (int index = 0; index < sections.length; index++) {
            LevelChunkSection section = sections[index];
            if (section == null || section.hasOnlyAir()) {
                continue;
            }
            // Palette-level check: skips the 4096 block loop for most sections.
            if (!section.maybeHas(state -> !state.isAir() && !this.excluded.contains(state.getBlock())
                    && matchesAny(state))) {
                continue;
            }
            int baseY = (minSectionY + index) * 16;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        if (this.excluded.contains(state.getBlock()) || !matchesAny(state)) {
                            continue;
                        }
                        int worldX = baseX + x;
                        int worldY = baseY + y;
                        int worldZ = baseZ + z;
                        if (BlockFinder.CONFIG.yFilter
                                && (worldY < BlockFinder.CONFIG.yMin || worldY > BlockFinder.CONFIG.yMax)) {
                            continue;
                        }
                        if (BlockFinder.CONFIG.skipOpenedLootr) {
                            BlockPos checkPos = new BlockPos(worldX, worldY, worldZ);
                            if (LootrCompat.isLootr(level, checkPos, state) && LootrCompat.isOpened(level, checkPos)) {
                                this.skippedOpened++;
                                continue;
                            }
                        }
                        int targetIndex = this.targetIndexOf(state);
                        if (targetIndex < 0) {
                            continue;
                        }
                        chunkCounts.merge(this.targets.get(targetIndex).id, 1, Integer::sum);
                        out.add(BlockHit.of(new BlockPos(worldX, worldY, worldZ),
                                this.targets.get(targetIndex).color, targetIndex));
                    }
                }
            }
        }
        return true;
    }

    private boolean matchesAny(BlockState state) {
        for (Target target : this.targets) {
            if (target.filter.test(state)) {
                return true;
            }
        }
        return false;
    }


    /** Lootr containers skipped because this player already opened them. */
    /** Highlight cap: maxHighlights, further limited by "nearest N" (global mode only). */
    private int effectiveLimit() {
        int limit = Math.max(1, this.config.maxHighlights);
        if (this.config.nearestOnly && !this.config.perTypeNearest) {
            limit = Math.min(limit, Math.max(1, this.config.nearestCount));
        }
        return limit;
    }

    /** Index of the first target matching this state, or -1. */
    private int targetIndexOf(BlockState state) {
        for (int i = 0; i < this.targets.size(); i++) {
            if (this.targets.get(i).filter.test(state)) {
                return i;
            }
        }
        return -1;
    }

    /** Applies the global or per-type "nearest N" rule and the hard cap. */
    private List<BlockHit> limitHits(List<BlockHit> hits) {
        // effectiveLimit() folds in the global "nearest N" rule; ring/dirty merges used to ignore it
        // and let extra blocks through.
        int cap = Math.max(1, this.effectiveLimit());
        if (!this.config.perTypeNearest) {
            return hits.size() > cap ? new ArrayList<>(hits.subList(0, cap)) : hits;
        }
        int perType = Math.max(1, this.config.nearestCount);
        java.util.Map<Integer, Integer> seen = new java.util.HashMap<>();
        List<BlockHit> out = new ArrayList<>();
        for (BlockHit hit : hits) {
            int count = seen.getOrDefault(hit.targetIndex(), 0);
            if (count >= perType) {
                continue;
            }
            seen.put(hit.targetIndex(), count + 1);
            out.add(hit);
            if (out.size() >= cap) {
                break;
            }
        }
        return out;
    }
    /** Marks one chunk for a targeted rescan (own block edits, nearby changes). */
    public void markChunkDirty(ChunkPos pos) {
        this.dirtyChunks.add(pos.toLong());
    }

    public int getSkippedOpened() {
        return this.skippedOpened;
    }
    /** Fires the HUD alert when a rare target goes from zero to visible. */
    private void checkRareAlerts() {
        for (String id : this.rareIds) {
            int now = this.ledger.counts().getOrDefault(id, 0);
            int before = this.committedCounts.getOrDefault(id, 0);
            if (before == 0 && now > 0) {
                Alerts.push(Tr.get("稀有目标出现：") + displayName(id) + " ×" + now);
            }
            this.committedCounts.put(id, now);
        }
    }

    private String displayName(String id) {
        BlockFilter filter = BlockFilter.parse(id);
        if (filter.isValid() && !filter.getIcon().isEmpty()) {
            return filter.getIcon().getHoverName().getString();
        }
        return id;
    }
    private void finishSweep(Minecraft minecraft) {
        this.checkRareAlerts();
        // The selector already kept only the nearest ones and sorted them, so no big sort here.
        this.highlights = this.limitHits(this.pending.toSortedList());
        this.ledger.recompute();
        this.pending = new NearestSelector<>(1);
        this.scanning = false;
        this.lastSweepEnd = minecraft.level == null ? Long.MIN_VALUE : minecraft.level.getGameTime();
        BlockFinder.LOGGER.debug("[BlockFinder] block sweep: {} hits, {} drawn", this.ledger.total(), this.highlights.size());
    }
}
