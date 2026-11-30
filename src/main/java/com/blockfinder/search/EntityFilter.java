package com.blockfinder.search;

import com.blockfinder.util.Tr;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * A parsed entity query (one row of the entity search list).
 *
 * <p>Syntax: {@code minecraft:zombie}, {@code zombie}, {@code #minecraft:raiders}, or the
 * special {@code *} / {@code @living} which matches every living entity.</p>
 */
public final class EntityFilter {

    private final String id;
    private final Predicate<EntityType<?>> predicate;
    /** Also true for hits that are only "living entity" matches, kept for the label. */
    private final boolean livingOnly;
    @Nullable
    private final String error;

    private EntityFilter(String id, Predicate<EntityType<?>> predicate, boolean livingOnly, @Nullable String error) {
        this.id = id;
        this.predicate = predicate;
        this.livingOnly = livingOnly;
        this.error = error;
    }

    public boolean test(EntityType<?> type) {
        return this.predicate.test(type);
    }

    public boolean test(Entity entity) {
        if (this.livingOnly) {
            return entity instanceof LivingEntity;
        }
        return this.predicate.test(entity.getType());
    }

    public boolean isValid() {
        return this.error == null;
    }

    public boolean isLivingOnly() {
        return this.livingOnly;
    }

    @Nullable
    public String getError() {
        return this.error;
    }

    public String getId() {
        return this.id;
    }

    public static EntityFilter parse(String input) {
        String trimmed = input == null ? "" : input.trim();
        if (trimmed.isEmpty()) {
            return invalid(trimmed, Tr.get("请输入实体 ID"));
        }
        if (trimmed.equals("*") || trimmed.equalsIgnoreCase("@living") || trimmed.equalsIgnoreCase(Tr.get("@生物"))) {
            return new EntityFilter(Tr.get("全部生物"), type -> true, true, null);
        }
        if (trimmed.startsWith("#")) {
            String id = normalize(trimmed.substring(1));
            ResourceLocation location = ResourceLocation.tryParse(id);
            if (location == null) {
                return invalid(trimmed, Tr.get("无效的标签: ") + trimmed);
            }
            TagKey<EntityType<?>> tag = TagKey.create(Registries.ENTITY_TYPE, location);
            return new EntityFilter("#" + id, type -> type.is(tag), false, null);
        }
        ResourceLocation location = ResourceLocation.tryParse(normalize(trimmed));
        if (location == null) {
            return invalid(trimmed, Tr.get("无效的实体 ID: ") + trimmed);
        }
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(location).orElse(null);
        if (type == null) {
            return invalid(trimmed, Tr.get("找不到实体 ") + trimmed + Tr.get("（模组没装或 ID 拼错）"));
        }
        return new EntityFilter(location.toString(), candidate -> candidate == type, false, null);
    }

    /** Icon for an entity id (spawn egg when the type has one). */
    public static ItemStack iconOf(EntityType<?> type) {
        SpawnEggItem egg = SpawnEggItem.byId(type);
        return egg == null ? ItemStack.EMPTY : new ItemStack(egg);
    }

    public static List<String> suggest(String raw, int limit) {
        String query = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty() || query.startsWith("#") || query.startsWith("*")) {
            return List.of();
        }
        boolean namespaced = query.indexOf(':') >= 0;
        List<String> prefix = new ArrayList<>();
        List<String> partial = new ArrayList<>();
        for (ResourceLocation location : BuiltInRegistries.ENTITY_TYPE.keySet()) {
            String id = location.toString();
            String path = location.getPath();
            boolean hitPrefix = namespaced ? id.startsWith(query) : path.startsWith(query);
            if (hitPrefix) {
                prefix.add(id);
            } else if (id.contains(query)) {
                partial.add(id);
            }
        }
        Comparator<String> byLength = Comparator.comparingInt(String::length);
        prefix.sort(byLength);
        partial.sort(byLength);
        List<String> result = new ArrayList<>(limit);
        for (String id : prefix) {
            if (result.size() >= limit) {
                return result;
            }
            result.add(id);
        }
        for (String id : partial) {
            if (result.size() >= limit) {
                return result;
            }
            result.add(id);
        }
        return result;
    }

    private static String normalize(String id) {
        String trimmed = id.trim();
        return trimmed.indexOf(':') >= 0 ? trimmed : "minecraft:" + trimmed;
    }

    private static EntityFilter invalid(String id, String message) {
        return new EntityFilter(id, type -> false, false, message);
    }
}
