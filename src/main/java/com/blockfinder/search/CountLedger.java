package com.blockfinder.search;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-chunk match counts plus the running totals shown in the HUD and the target list.
 *
 * <p>Kept free of Minecraft types so the accounting can be unit tested: almost every "the count
 * keeps dropping" bug came from the subtract/add bookkeeping, not from scanning.</p>
 */
public final class CountLedger {

    /** Older chunks are folded into {@link #baseline} instead of growing without bound. */
    private static final int MAX_TRACKED_CHUNKS = 8192;

    private final Map<Long, Map<String, Integer>> chunks = new java.util.LinkedHashMap<>();
    private final Map<String, Integer> baseline = new HashMap<>();
    private final Map<String, Integer> counts = new HashMap<>();
    private int total;

    public void clear() {
        this.chunks.clear();
        this.baseline.clear();
        this.counts.clear();
        this.total = 0;
    }

    /** Drops chunk history but keeps the published totals (used while a full sweep is running). */
    public void clearChunks() {
        this.chunks.clear();
        this.baseline.clear();
    }

    /** Stores a chunk's counts without touching the running totals. */
    public void putChunk(long key, Map<String, Integer> fresh) {
        this.chunks.put(key, new HashMap<>(fresh));
        this.evictOldChunks();
    }

    /** Replaces a chunk's counts and applies the difference to the running totals. */
    public int updateChunk(long key, Map<String, Integer> fresh) {
        Map<String, Integer> old = this.chunks.put(key, new HashMap<>(fresh));
        int delta = -sum(old) + sum(fresh);
        for (Map.Entry<String, Integer> entry : fresh.entrySet()) {
            this.counts.merge(entry.getKey(), entry.getValue(), Integer::sum);
        }
        if (old != null) {
            for (Map.Entry<String, Integer> entry : old.entrySet()) {
                this.counts.merge(entry.getKey(), -entry.getValue(), (left, right) -> Math.max(0, left + right));
            }
        }
        this.total = Math.max(0, this.total + delta);
        this.evictOldChunks();
        return delta;
    }

    /** Removes a chunk; {@code subtract} also takes its counts out of the running totals. */
    public void dropChunk(long key, boolean subtract) {
        Map<String, Integer> old = this.chunks.remove(key);
        if (!subtract || old == null) {
            return;
        }
        this.total = Math.max(0, this.total - sum(old));
        for (Map.Entry<String, Integer> entry : old.entrySet()) {
            this.counts.merge(entry.getKey(), -entry.getValue(), (left, right) -> Math.max(0, left + right));
        }
    }

    /** Rebuilds the totals from the stored chunks (used after a full sweep). */
    public void recompute() {
        this.counts.clear();
        this.counts.putAll(this.baseline);
        this.total = 0;
        for (int value : this.baseline.values()) {
            this.total += value;
        }
        for (Map<String, Integer> perChunk : this.chunks.values()) {
            for (Map.Entry<String, Integer> entry : perChunk.entrySet()) {
                this.counts.merge(entry.getKey(), entry.getValue(), Integer::sum);
                this.total += entry.getValue();
            }
        }
    }

    public Map<String, Integer> counts() {
        return this.counts;
    }

    public int total() {
        return this.total;
    }

    public int chunkCount() {
        return this.chunks.size();
    }

    /** Moves the oldest chunk counts into the compact baseline so totals survive recompute. */
    private void evictOldChunks() {
        java.util.Iterator<Map.Entry<Long, Map<String, Integer>>> iterator = this.chunks.entrySet().iterator();
        while (this.chunks.size() > MAX_TRACKED_CHUNKS && iterator.hasNext()) {
            Map.Entry<Long, Map<String, Integer>> eldest = iterator.next();
            iterator.remove();
            for (Map.Entry<String, Integer> entry : eldest.getValue().entrySet()) {
                this.baseline.merge(entry.getKey(), entry.getValue(), Integer::sum);
            }
        }
    }

    private static int sum(Map<String, Integer> map) {
        int sum = 0;
        if (map != null) {
            for (int value : map.values()) {
                sum += value;
            }
        }
        return sum;
    }
}
