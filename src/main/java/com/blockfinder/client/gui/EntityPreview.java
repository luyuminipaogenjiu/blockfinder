package com.blockfinder.client.gui;

import com.blockfinder.search.EntityFilter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import org.joml.Quaternionf;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Draws a real entity model as a GUI icon (the spawn egg is only the fallback).
 *
 * <p>Entities are created once per type and kept around only for rendering; they are never
 * added to the level, so they do not tick.</p>
 */
public final class EntityPreview {

    private static final Map<EntityType<?>, Entity> CACHE = new HashMap<>();
    private static final Set<EntityType<?>> FAILED = new HashSet<>();

    private EntityPreview() {
    }

    /** Spawn egg item for an entity type, empty when the type has none. */
    public static ItemStack eggOf(EntityType<?> type) {
        SpawnEggItem egg = SpawnEggItem.byId(type);
        return egg == null ? ItemStack.EMPTY : new ItemStack(egg);
    }

    /** Draws either a model (living entities) or the spawn egg, inside {@code size} pixels. */
    public static void render(GuiGraphics graphics, String entityId, int x, int y, int size) {
        EntityType<?> type = typeOf(entityId);
        if (type != null) {
            Entity entity = entityFor(type);
            if (entity instanceof LivingEntity living) {
                try {
                    // Scale so the whole model fits the box: the inventory renderer uses
                    // "pixels per block", so divide the target height by the entity height.
                    double height = Math.max(0.5, living.getBbHeight());
                    double width = Math.max(0.5, Math.max(living.getBbWidth(), height * 0.55));
                    double extent = Math.max(height, width * 0.9);
                    int scale = Math.max(4, (int) Math.round(size * 0.78 / extent));
                    InventoryScreen.renderEntityInInventoryFollowsAngle(graphics,
                            x + size / 2, y + size - 2, scale, 0.0F, 18.0F, living);
                    return;
                } catch (Throwable ignored) {
                    // Some entity renderers dislike being pulled into a GUI; fall through to the egg.
                }
            }
            ItemStack egg = EntityFilter.iconOf(type);
            if (!egg.isEmpty()) {
                graphics.renderItem(egg, x + (size - 16) / 2, y + (size - 16) / 2);
                return;
            }
        }
        placeholder(graphics, entityId, x, y, size);
    }

    /** Large preview that slowly spins, so every side can be checked without leaving the GUI. */
    public static void renderRotating(GuiGraphics graphics, String entityId, int x, int y, int size, float spinDegrees) {
        EntityType<?> type = typeOf(entityId);
        if (type != null) {
            Entity entity = entityFor(type);
            if (entity instanceof LivingEntity living) {
                try {
                    double height = Math.max(0.5, living.getBbHeight());
                    double width = Math.max(0.5, Math.max(living.getBbWidth(), height * 0.55));
                    double extent = Math.max(height, width * 0.9);
                    int scale = Math.max(4, (int) Math.round(size * 0.9 / extent));
                    Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI);
                    pose.mul(new Quaternionf().rotateY((float) Math.toRadians(spinDegrees)));
                    InventoryScreen.renderEntityInInventory(graphics, x + size / 2, y + size - 2, scale,
                            pose, new Quaternionf(), living);
                    return;
                } catch (Throwable ignored) {
                    // Fall back to the egg below.
                }
            }
        }
        renderEgg(graphics, entityId, x, y, size);
    }

    /** Draws a spawn egg for an entity type id (no model), used where a model is not wanted. */
    public static void renderEgg(GuiGraphics graphics, String entityId, int x, int y, int size) {
        EntityType<?> type = typeOf(entityId);
        ItemStack egg = type == null ? ItemStack.EMPTY : EntityFilter.iconOf(type);
        if (egg.isEmpty()) {
            placeholder(graphics, entityId, x, y, size);
        } else {
            graphics.renderItem(egg, x + (size - 16) / 2, y + (size - 16) / 2);
        }
    }

    private static void placeholder(GuiGraphics graphics, String id, int x, int y, int size) {
        int tint = 0xFF000000 | (Math.abs(id.hashCode()) & 0x5F5F5F);
        graphics.fill(x + 2, y + 2, x + size - 2, y + size - 2, tint);
    }

    @Nullable
    private static EntityType<?> typeOf(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) {
            return null;
        }
        return BuiltInRegistries.ENTITY_TYPE.getOptional(location).orElse(null);
    }

    @Nullable
    private static Entity entityFor(EntityType<?> type) {
        if (FAILED.contains(type)) {
            return null;
        }
        Entity cached = CACHE.get(type);
        if (cached != null) {
            return cached;
        }
        Entity created = null;
        try {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.level != null) {
                created = type.create(minecraft.level);
            }
        } catch (Throwable ignored) {
            created = null;
        }
        if (created == null) {
            FAILED.add(type);
        } else {
            CACHE.put(type, created);
        }
        return created;
    }
}
