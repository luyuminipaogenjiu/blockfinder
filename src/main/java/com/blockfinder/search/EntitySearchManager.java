package com.blockfinder.search;

import com.blockfinder.util.Tr;

import com.blockfinder.BlockFinder;
import com.blockfinder.BlockFinderConfig;
import com.blockfinder.client.Alerts;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Entity search: cheap enough to just re-scan every tick, no chunk sweep needed.
 *
 * <p>When "entity glow" is on, matched entities also get the vanilla glowing tag, which draws
 * the game's own through-wall outline around them.</p>
 */
public final class EntitySearchManager {

    public static final EntitySearchManager INSTANCE = new EntitySearchManager();

    /** One matched entity, snapshot for this tick. */
    public static final class Hit {
        public final int entityId;
        public final String name;
        public final AABB box;
        public final double distanceSq;
        public final int color;

        Hit(int entityId, String name, AABB box, double distanceSq, int color) {
            this.entityId = entityId;
            this.name = name;
            this.box = box;
            this.distanceSq = distanceSq;
            this.color = color;
        }
    }

    private static final class Target {
        final String id;
        final EntityFilter filter;
        final int color;

        Target(String id, EntityFilter filter, int color) {
            this.id = id;
            this.filter = filter;
            this.color = color;
        }
    }

    private final BlockFinderConfig config = BlockFinder.CONFIG;

    private List<Target> targets = Collections.emptyList();
    private final List<Hit> hits = new ArrayList<>();
    private final Map<String, Integer> counts = new LinkedHashMap<>();
    private final java.util.Set<String> rareIds = new java.util.HashSet<>();
    private final Map<String, Integer> committedCounts = new LinkedHashMap<>();
    private int totalFound;

    /** Entity -> its original glowing flag, so we can put it back when it stops matching. */
    private final Map<Entity, Boolean> glowBackup = new HashMap<>();
    @Nullable
    private Level glowLevel;

    private EntitySearchManager() {
    }

    public void apply(List<BlockFinderConfig.TargetEntry> entries) {
        List<Target> parsed = new ArrayList<>();
        for (BlockFinderConfig.TargetEntry entry : entries) {
            if (entry == null || !entry.enabled || entry.id == null || entry.id.isBlank()) {
                continue;
            }
            EntityFilter filter = EntityFilter.parse(entry.id);
            if (filter.isValid()) {
                int color = entry.color != 0 ? (entry.color & 0xFFFFFF) : SearchManager.autoColor(parsed.size());
                parsed.add(new Target(entry.id, filter, color));
            }
        }
        this.rareIds.clear();
        this.committedCounts.clear();
        for (BlockFinderConfig.TargetEntry entry : entries) {
            if (entry != null && entry.enabled && entry.rare && entry.id != null) {
                this.rareIds.add(entry.id);
            }
        }
        this.targets = parsed;
        this.hits.clear();
        this.counts.clear();
        this.totalFound = 0;
    }

    public List<Hit> getHits() {
        return this.hits;
    }

    public int getTotalFound() {
        return this.totalFound;
    }

    public boolean hasTargets() {
        return !this.targets.isEmpty();
    }

    public Map<String, Integer> getCounts() {
        return this.counts;
    }

    private int scanTicker;

    public void tick(Minecraft minecraft) {
        if (minecraft.level == null || minecraft.player == null) {
            this.hits.clear();
            this.counts.clear();
            this.totalFound = 0;
            this.clearGlow();
            return;
        }
        if (this.glowLevel != minecraft.level) {
            this.clearGlow();
            this.glowLevel = minecraft.level;
        }
        if (this.targets.isEmpty()) {
            this.hits.clear();
            this.counts.clear();
            this.totalFound = 0;
            this.clearGlow();
            return;
        }

        // The search does not need per-tick freshness; halving the rate cuts the entity scan cost.
        if ((this.scanTicker++ & 1) == 1) {
            return;
        }

        double radius = Math.max(1, this.config.scanRadiusChunks) * 16.0;
        double radiusSq = radius * radius;

        this.hits.clear();
        this.counts.clear();
        for (Target target : this.targets) {
            this.counts.put(target.id, 0);
        }

        List<Entity> matchedEntities = new ArrayList<>();
        int matched = 0;
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (entity == null || entity == minecraft.player || !entity.isAlive()) {
                continue;
            }
            double distanceSq = entity.distanceToSqr(minecraft.player);
            if (distanceSq > radiusSq) {
                continue;
            }
            boolean hit = false;
            int color = 0xFFFFFF;
            for (Target target : this.targets) {
                if (target.filter.test(entity)) {
                    this.counts.merge(target.id, 1, Integer::sum);
                    if (!hit) {
                        color = target.color;
                    }
                    hit = true;
                }
            }
            if (!hit) {
                continue;
            }
            matched++;
            matchedEntities.add(entity);
            this.hits.add(new Hit(entity.getId(), entity.getName().getString(),
                    entity.getBoundingBox(), distanceSq, color));
        }

        this.hits.sort(Comparator.comparingDouble(hit -> hit.distanceSq));
        this.totalFound = matched;

        int limit = Math.max(1, this.config.maxHighlights);
        if (this.config.nearestOnly) {
            limit = Math.min(limit, Math.max(1, this.config.nearestCount));
        }
        if (this.hits.size() > limit) {
            this.hits.subList(limit, this.hits.size()).clear();
        }

        this.updateGlow(matchedEntities);
        this.checkRareAlerts();

        BlockFinder.LOGGER.debug("[BlockFinder] entity scan: {} hits", this.hits.size());
    }

    private void checkRareAlerts() {
        for (String id : this.rareIds) {
            int now = this.counts.getOrDefault(id, 0);
            int before = this.committedCounts.getOrDefault(id, 0);
            if (before == 0 && now > 0) {
                Alerts.push(Tr.get("★ 稀有目标出现：") + this.displayName(id) + " ×" + now);
            }
            this.committedCounts.put(id, now);
        }
    }

    private String displayName(String id) {
        var filter = EntityFilter.parse(id);
        if (filter.isValid()) {
            var location = net.minecraft.resources.ResourceLocation.tryParse(id);
            var type = location == null ? null
                    : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(location).orElse(null);
            if (type != null) {
                return type.getDescription().getString();
            }
        }
        return id;
    }

    private void updateGlow(List<Entity> matched) {
        if (!this.config.entityGlow) {
            this.clearGlow();
            return;
        }
        Set<Entity> current = new HashSet<>(matched);
        for (Entity entity : matched) {
            if (!this.glowBackup.containsKey(entity)) {
                this.glowBackup.put(entity, entity.hasGlowingTag());
            }
            if (!entity.hasGlowingTag()) {
                entity.setGlowingTag(true);
            }
        }
        Iterator<Map.Entry<Entity, Boolean>> iterator = this.glowBackup.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Entity, Boolean> entry = iterator.next();
            if (!current.contains(entry.getKey())) {
                if (entry.getValue()) {
                    entry.getKey().setGlowingTag(true);
                } else if (entry.getKey().hasGlowingTag()) {
                    entry.getKey().setGlowingTag(false);
                }
                iterator.remove();
            }
        }
    }

    private void clearGlow() {
        for (Map.Entry<Entity, Boolean> entry : this.glowBackup.entrySet()) {
            if (entry.getValue()) {
                entry.getKey().setGlowingTag(true);
            } else if (entry.getKey().hasGlowingTag()) {
                entry.getKey().setGlowingTag(false);
            }
        }
        this.glowBackup.clear();
    }
}
