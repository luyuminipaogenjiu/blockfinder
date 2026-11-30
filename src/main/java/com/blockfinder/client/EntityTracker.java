package com.blockfinder.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Keeps one entity "tracked": it stays highlighted through walls and shows up in the HUD.
 *
 * <p>Only the entity id is stored; the entity is resolved every tick so unloading a chunk
 * simply ends the tracking.</p>
 */
public final class EntityTracker {

    public static final EntityTracker INSTANCE = new EntityTracker();

    private int entityId = -1;
    private boolean manual;
    private String name = "";
    @Nullable
    private AABB box;
    @Nullable
    private Vec3 waypoint;
    private String waypointDimension = "";
    private String waypointKey = "";
    @Nullable
    private Vec3 position;
    private double distanceSq;
    private long lostAt;

    private EntityTracker() {
    }

    /** Tracked entity id, or -1 for waypoints/cleared. */
    public int entityId() {
        return this.entityId;
    }

    public boolean isActive() {
        return this.box != null;
    }

    public boolean isWaypoint() {
        return this.waypoint != null;
    }

    public String waypointDimension() {
        return this.waypointDimension;
    }

    /** Stable identity of the tracked waypoint ("" when tracking an entity). */
    public String waypointKey() {
        return this.waypointKey;
    }

    public static String waypointKey(String dimension, int x, int y, int z) {
        return dimension + "@" + x + "," + y + "," + z;
    }

    /** Tracks a fixed position (a visited biome sample, a marked spot, ...). */
    public void trackWaypoint(Vec3 position, String label, String dimension) {
        this.entityId = -1;
        this.name = label;
        this.position = position;
        this.waypoint = position;
        this.waypointDimension = dimension;
        this.manual = true;
        this.waypointKey = waypointKey(dimension, (int) Math.floor(position.x), (int) Math.floor(position.y),
                (int) Math.floor(position.z));
        this.box = new AABB(position.x - 0.4, position.y, position.z - 0.4,
                position.x + 0.4, position.y + 1.0, position.z + 0.4);
        this.lostAt = 0L;
        this.distanceSq = 0.0;
    }

    public boolean isTracking(int id) {
        return this.entityId == id;
    }

    public int getEntityId() {
        return this.entityId;
    }

    public String getName() {
        return this.name;
    }

    @Nullable
    public AABB getBox() {
        return this.box;
    }

    @Nullable
    public Vec3 getPosition() {
        return this.position;
    }

    public double getDistance() {
        return Math.sqrt(this.distanceSq);
    }

    /** True for a few seconds after the target disappeared, so the HUD can say so. */
    public boolean isRecentlyLost() {
        return this.lostAt > 0 && System.currentTimeMillis() - this.lostAt < 3000L;
    }

    /** Manual lock (instance list, trade screen): defense mode keeps this target until it is lost. */
    public void track(Entity entity) {
        this.setTarget(entity);
        this.manual = true;
    }

    /** Automatic lock (nearest mob acquire): defense mode may switch it to a closer enemy. */
    public void trackAuto(Entity entity) {
        this.setTarget(entity);
        this.manual = false;
    }

    public boolean isManual() {
        return this.manual;
    }

    private void setTarget(Entity entity) {
        this.entityId = entity.getId();
        this.name = entity.getName().getString();
        this.box = entity.getBoundingBox();
        this.position = entity.position();
        this.waypoint = null;
        this.waypointDimension = "";
        this.waypointKey = "";
        this.lostAt = 0L;
    }

    public void toggle(Entity entity) {
        if (isTracking(entity.getId())) {
            clear();
        } else {
            track(entity);
        }
    }

    public void clear() {
        this.entityId = -1;
        this.name = "";
        this.box = null;
        this.position = null;
        this.waypoint = null;
        this.waypointDimension = "";
        this.waypointKey = "";
        this.distanceSq = 0.0;
        this.manual = false;
    }

    private void lost() {
        this.lostAt = System.currentTimeMillis();
        clear();
    }

    public void tick(Minecraft minecraft) {
        if (this.waypoint != null) {
            if (minecraft.player == null) {
                return;
            }
            this.distanceSq = minecraft.player.distanceToSqr(this.waypoint);
            return;
        }
        if (this.entityId < 0) {
            return;
        }
        if (minecraft.level == null || minecraft.player == null) {
            clear();
            return;
        }
        Entity found = null;
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (entity.getId() == this.entityId && entity.isAlive()) {
                found = entity;
                break;
            }
        }
        if (found == null) {
            lost();
            return;
        }
        this.name = found.getName().getString();
        this.box = found.getBoundingBox();
        this.position = found.position();
        this.distanceSq = found.distanceToSqr(minecraft.player);
    }
}
