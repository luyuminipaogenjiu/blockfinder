package com.blockfinder.client.gui;

import com.blockfinder.util.Tr;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.blockfinder.client.BiomeNames;
import com.mojang.serialization.JsonOps;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the data sheet shown by {@link InfoScreen}.
 *
 * <p>Everything is read from the client: block state values, item names, tags, the synced
 * recipe manager, biome spawn lists and (when available) the world-gen registries. In
 * singleplayer the integrated server's registries are used so modded ore heights resolve;
 * in multiplayer the client only sees what the server synced, and the sheet says so.</p>
 */
public final class InfoProvider {

    /** One table row: a section header when {@code header} is true. */
    public record Row(String label, String value, boolean header) {
    }

    private static final Map<String, String> ORE_RANGES = Map.ofEntries(
            Map.entry("minecraft:coal_ore", Tr.get("0 ~ 320（峰值 96 / 136）")),
            Map.entry("minecraft:deepslate_coal_ore", Tr.get("0 ~ 320（峰值 96 / 136）")),
            Map.entry("minecraft:iron_ore", Tr.get("-64 ~ 320（峰值 16 / 232）")),
            Map.entry("minecraft:deepslate_iron_ore", Tr.get("-64 ~ 0（峰值 -16）")),
            Map.entry("minecraft:copper_ore", Tr.get("-16 ~ 112（峰值 48）")),
            Map.entry("minecraft:deepslate_copper_ore", "-16 ~ 0"),
            Map.entry("minecraft:gold_ore", Tr.get("-64 ~ 32（峰值 -16）；恶地 32 ~ 256")),
            Map.entry("minecraft:deepslate_gold_ore", "-64 ~ 0"),
            Map.entry("minecraft:redstone_ore", Tr.get("-64 ~ 15（峰值 -59）")),
            Map.entry("minecraft:deepslate_redstone_ore", Tr.get("-64 ~ 0（峰值 -59）")),
            Map.entry("minecraft:lapis_ore", Tr.get("-64 ~ 64（峰值 0）")),
            Map.entry("minecraft:deepslate_lapis_ore", "-64 ~ 0"),
            Map.entry("minecraft:diamond_ore", Tr.get("-64 ~ 16（峰值 -59）")),
            Map.entry("minecraft:deepslate_diamond_ore", Tr.get("-64 ~ 0（峰值 -59）")),
            Map.entry("minecraft:emerald_ore", Tr.get("-16 ~ 320（仅山地生物群系）")),
            Map.entry("minecraft:deepslate_emerald_ore", Tr.get("-16 ~ 320（仅山地）")),
            Map.entry("minecraft:nether_gold_ore", Tr.get("10 ~ 117（下界）")),
            Map.entry("minecraft:nether_quartz_ore", Tr.get("10 ~ 117（下界）")),
            Map.entry("minecraft:ancient_debris", Tr.get("8 ~ 22（下界）")));

    private InfoProvider() {
    }

    public static String blockTitle(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        Block block = location == null ? null : BuiltInRegistries.BLOCK.getOptional(location).orElse(null);
        return block == null ? id : block.getName().getString();
    }

    public static String entityTitle(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        EntityType<?> type = location == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(location).orElse(null);
        return type == null ? id : type.getDescription().getString();
    }

    // ------------------------------------------------------------------- blocks

    public static List<Row> block(String id) {
        List<Row> rows = new ArrayList<>();
        if ("loot".equalsIgnoreCase(id)) {
            rows.add(new Row(Tr.get("别名"), Tr.get("loot（也可搜「箱子」「战利品箱子」）"), false));
            rows.add(new Row(Tr.get("匹配"), Tr.get("原版箱子 / 陷阱箱 / 木桶 / 潜影盒"), false));
            rows.add(new Row(Tr.get("模组"), Tr.get("Quark 的各种木箱、Lootr 容器、其它以 _chest / _barrel / _shulker_box 结尾的方块"), false));
            rows.add(new Row(Tr.get("说明"), Tr.get("按方块 ID 判断，不依赖具体模组类；搜这个词等于一次添加全部容器"), false));
            return rows;
        }
        ResourceLocation location = ResourceLocation.tryParse(id);
        Block block = location == null ? null : BuiltInRegistries.BLOCK.getOptional(location).orElse(null);
        if (block == null) {
            rows.add(new Row(Tr.get("错误"), Tr.get("找不到这个方块（模组没装或 ID 拼错）"), false));
            rows.add(new Row(Tr.get("输入"), id, false));
            return rows;
        }
        BlockState state = block.defaultBlockState();

        rows.add(new Row(Tr.get("基本信息"), "", true));
        rows.add(new Row(Tr.get("名称"), block.getName().getString(), false));
        rows.add(new Row("ID", location.toString(), false));

        rows.add(new Row(Tr.get("属性"), "", true));
        rows.add(new Row(Tr.get("硬度"), number(destroySpeed(state)), false));
        rows.add(new Row(Tr.get("爆炸抗性"), number(block.getExplosionResistance()), false));
        rows.add(new Row(Tr.get("亮度"), Integer.toString(state.getLightEmission()), false));
        rows.add(new Row(Tr.get("需要正确工具"), state.requiresCorrectToolForDrops() ? Tr.get("是") : Tr.get("否"), false));
        rows.add(new Row(Tr.get("采集等级"), tier(state), false));
        rows.add(new Row(Tr.get("掉落物品"), dropName(block), false));

        rows.add(new Row(Tr.get("生成"), "", true));
        appendOreInfo(rows, block, location.toString());

        rows.add(new Row(Tr.get("标签"), "", true));
        List<String> tags = blockTags(block);
        if (tags.isEmpty()) {
            rows.add(new Row(Tr.get("（无）"), "", false));
        } else {
            for (int i = 0; i < Math.min(tags.size(), 14); i++) {
                rows.add(new Row("", tags.get(i), false));
            }
            if (tags.size() > 14) {
                rows.add(new Row("", Tr.get("… 还有 ") + (tags.size() - 14) + Tr.get(" 个标签"), false));
            }
        }

        rows.add(new Row(Tr.get("配方（客户端配方表）"), "", true));
        appendRecipes(rows, block.asItem());
        return rows;
    }

    /** Vanilla table first, then whatever the world-gen registries can tell us about modded ores. */
    private static void appendOreInfo(List<Row> rows, Block block, String id) {
        String vanilla = ORE_RANGES.get(id);
        if (vanilla != null) {
            rows.add(new Row(Tr.get("矿石层数"), vanilla, false));
        }

        RegistryAccess access = registryAccess();
        Registry<PlacedFeature> placed = access == null ? null
                : access.registry(Registries.PLACED_FEATURE).orElse(null);
        if (placed == null) {
            if (vanilla == null) {
                rows.add(new Row(Tr.get("矿石层数"), Tr.get("未知（客户端没有世界生成表）"), false));
            }
            rows.add(new Row(Tr.get("生成特征"), Tr.get("单人游戏可读到；多人服由服务端同步情况决定"), false));
            return;
        }

        List<String> features = new ArrayList<>();
        LinkedHashSet<String> ranges = new LinkedHashSet<>();
        for (Map.Entry<net.minecraft.resources.ResourceKey<PlacedFeature>, PlacedFeature> entry : placed.entrySet()) {
            PlacedFeature feature = entry.getValue();
            if (!placesBlock(feature, block)) {
                continue;
            }
            features.add(entry.getKey().location().toString());
            ranges.addAll(heightRanges(feature));
        }

        if (vanilla == null) {
            if (ranges.isEmpty()) {
                rows.add(new Row(Tr.get("矿石层数"), Tr.get("未知（没有可解析的高度范围）"), false));
            } else {
                rows.add(new Row(Tr.get("矿石层数"), String.join("  /  ", ranges), false));
            }
        }
        if (features.isEmpty()) {
            rows.add(new Row(Tr.get("生成特征"), Tr.get("无（该方块不是由矿物特征放置的）"), false));
        } else {
            rows.add(new Row(Tr.get("生成特征"), String.join(", ", features.subList(0, Math.min(features.size(), 6))), false));
        }
    }

    private static boolean placesBlock(PlacedFeature feature, Block block) {
        for (ConfiguredFeature<?, ?> configured : feature.getFeatures().toList()) {
            if (configured.config() instanceof OreConfiguration ore) {
                for (OreConfiguration.TargetBlockState target : ore.targetStates) {
                    if (target.state.getBlock() == block) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Encodes the placed feature and picks the min/max anchors out of its JSON (codec based, no reflection). */
    private static List<String> heightRanges(PlacedFeature feature) {
        List<String> ranges = new ArrayList<>();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return ranges;
        }
        int minY = minecraft.level.getMinBuildHeight();
        int topY = minY + minecraft.level.getHeight();
        JsonElement json = PlacedFeature.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, feature).result().orElse(null);
        if (json != null) {
            collectRanges(json, ranges, minY, topY);
        }
        return ranges;
    }

    private static void collectRanges(JsonElement element, List<String> out, int minY, int topY) {
        if (element == null) {
            return;
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.has("min_inclusive") && object.has("max_inclusive")) {
                Integer min = anchor(object.get("min_inclusive"), minY, topY);
                Integer max = anchor(object.get("max_inclusive"), minY, topY);
                if (min != null && max != null) {
                    out.add(min + " ~ " + max);
                }
            }
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                collectRanges(entry.getValue(), out, minY, topY);
            }
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                collectRanges(child, out, minY, topY);
            }
        }
    }

    private static Integer anchor(JsonElement element, int minY, int topY) {
        if (element == null || !element.isJsonObject()) {
            return null;
        }
        JsonObject object = element.getAsJsonObject();
        if (object.has("absolute")) {
            return object.get("absolute").getAsInt();
        }
        if (object.has("above_bottom")) {
            return minY + object.get("above_bottom").getAsInt();
        }
        if (object.has("below_top")) {
            return topY - object.get("below_top").getAsInt();
        }
        return null;
    }

    private static String dropName(Block block) {
        Item item = block.asItem();
        return item == Items.AIR ? Tr.get("无（不掉落物品）") : new ItemStack(item).getHoverName().getString();
    }

    private static String tier(BlockState state) {
        if (state.is(BlockTags.NEEDS_DIAMOND_TOOL)) {
            return Tr.get("钻石镐及以上");
        }
        if (state.is(BlockTags.NEEDS_IRON_TOOL)) {
            return Tr.get("铁镐及以上");
        }
        if (state.is(BlockTags.NEEDS_STONE_TOOL)) {
            return Tr.get("石镐及以上");
        }
        return Tr.get("任意工具");
    }

    private static List<String> blockTags(Block block) {
        List<String> tags = new ArrayList<>();
        BuiltInRegistries.BLOCK.getTags().forEach(pair -> {
            if (pair.getSecond().contains(block.builtInRegistryHolder())) {
                tags.add("#" + pair.getFirst().location());
            }
        });
        tags.sort(String::compareTo);
        return tags;
    }

    private static void appendRecipes(List<Row> rows, Item item) {
        if (item == Items.AIR) {
            rows.add(new Row(Tr.get("（无）"), Tr.get("该方块没有对应物品"), false));
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            rows.add(new Row(Tr.get("（不可用）"), Tr.get("尚未进入世界"), false));
            return;
        }
        RegistryAccess registry = minecraft.level.registryAccess();
        List<Recipe<?>> matches = new ArrayList<>();
        for (Recipe<?> recipe : minecraft.level.getRecipeManager().getRecipes()) {
            ItemStack result = recipe.getResultItem(registry);
            if (!result.isEmpty() && result.getItem() == item) {
                matches.add(recipe);
            }
        }
        if (matches.isEmpty()) {
            rows.add(new Row(Tr.get("（无）"), Tr.get("客户端配方表里没有产出该物品的配方"), false));
            return;
        }
        int shown = Math.min(matches.size(), 10);
        for (int i = 0; i < shown; i++) {
            rows.add(new Row("", describeRecipe(matches.get(i), registry), false));
        }
        if (matches.size() > shown) {
            rows.add(new Row("", Tr.get("… 还有 ") + (matches.size() - shown) + Tr.get(" 条配方"), false));
        }
    }

    private static String describeRecipe(Recipe<?> recipe, RegistryAccess registry) {
        StringBuilder builder = new StringBuilder();
        List<Ingredient> ingredients = recipe.getIngredients();
        for (int i = 0; i < ingredients.size(); i++) {
            if (i > 0) {
                builder.append(" + ");
            }
            ItemStack[] items = ingredients.get(i).getItems();
            builder.append(items.length == 0 ? "?" : items[0].getHoverName().getString());
        }
        ItemStack result = recipe.getResultItem(registry);
        builder.append("  →  ").append(result.getCount()).append("× ").append(result.getHoverName().getString());
        ResourceLocation type = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
        if (type != null) {
            builder.append("  [").append(type.getPath()).append(']');
        }
        return builder.toString();
    }

    // ----------------------------------------------------------------- entities

    public static List<Row> entity(String id) {
        List<Row> rows = new ArrayList<>();
        ResourceLocation location = ResourceLocation.tryParse(id);
        EntityType<?> type = location == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(location).orElse(null);
        if (type == null) {
            rows.add(new Row(Tr.get("错误"), Tr.get("找不到这个实体（模组没装或 ID 拼错）"), false));
            rows.add(new Row(Tr.get("输入"), id, false));
            return rows;
        }

        rows.add(new Row(Tr.get("基本信息"), "", true));
        rows.add(new Row(Tr.get("名称"), type.getDescription().getString(), false));
        rows.add(new Row("ID", location.toString(), false));

        rows.add(new Row(Tr.get("默认属性"), "", true));
        Entity entity = createEntity(type);
        if (entity instanceof net.minecraft.world.entity.player.Player player) {
            rows.add(new Row(Tr.get("玩家"), player.getGameProfile().getName(), false));
            rows.add(new Row("UUID", player.getUUID().toString(), false));
        }
        if (entity instanceof LivingEntity living) {
            rows.add(new Row(Tr.get("血量"), number(living.getMaxHealth()), false));
            rows.add(new Row(Tr.get("护甲"), Integer.toString(living.getArmorValue()), false));
            rows.add(new Row(Tr.get("攻击力"), number(attribute(living, Attributes.ATTACK_DAMAGE)), false));
            rows.add(new Row(Tr.get("护甲韧性"), number(attribute(living, Attributes.ARMOR_TOUGHNESS)), false));
            rows.add(new Row(Tr.get("击退抗性"), number(attribute(living, Attributes.KNOCKBACK_RESISTANCE)), false));
        } else {
            rows.add(new Row(Tr.get("（非生物实体）"), Tr.get("没有血量 / 护甲属性"), false));
        }

        EntityDimensions dimensions = type.getDimensions();
        rows.add(new Row(Tr.get("类别"), categoryName(type.getCategory()), false));
        rows.add(new Row(Tr.get("碰撞箱"), number(dimensions.width) + " × " + number(dimensions.height), false));
        rows.add(new Row(Tr.get("战利品表"), type.getDefaultLootTable().toString(), false));

        rows.add(new Row(Tr.get("生成"), "", true));
        SpawnPlacements.Type placement = SpawnPlacements.getPlacementType(type);
        var heightmap = SpawnPlacements.getHeightmapType(type);
        rows.add(new Row(Tr.get("位置"), placementName(placement)
                + (heightmap == null ? "" : Tr.get("（高度图 ") + heightmap.name().toLowerCase() + "）"), false));
        appendBiomeSpawns(rows, type);

        ItemStack egg = EntityPreview.eggOf(type);
        rows.add(new Row(Tr.get("刷怪蛋"), egg.isEmpty() ? Tr.get("无") : egg.getHoverName().getString(), false));

        rows.add(new Row(Tr.get("标签"), "", true));
        List<String> tags = entityTags(type);
        if (tags.isEmpty()) {
            rows.add(new Row(Tr.get("（无）"), "", false));
        } else {
            for (int i = 0; i < Math.min(tags.size(), 12); i++) {
                rows.add(new Row("", tags.get(i), false));
            }
            if (tags.size() > 12) {
                rows.add(new Row("", Tr.get("… 还有 ") + (tags.size() - 12) + Tr.get(" 个标签"), false));
            }
        }

        rows.add(new Row(Tr.get("掉落物"), "", true));
        rows.add(new Row("", Tr.get("由服务端战利品表决定，客户端拿不到具体物品"), false));
        return rows;
    }

    /** Which biomes list this mob in their natural spawn table (client biome registry). */
    private static void appendBiomeSpawns(List<Row> rows, EntityType<?> type) {
        RegistryAccess access = registryAccess();
        Registry<net.minecraft.world.level.biome.Biome> biomes = access == null ? null
                : access.registry(Registries.BIOME).orElse(null);
        if (biomes == null) {
            rows.add(new Row(Tr.get("生成群系"), Tr.get("未进入世界"), false));
            return;
        }
        List<String> found = spawnRows(biomes, type);
        if (found.isEmpty()) {
            rows.add(new Row(Tr.get("生成群系"), Tr.get("不在任何群系的自然生成表里（召唤 / 结构 / 刷怪笼）"), false));
            return;
        }
        for (int i = 0; i < found.size(); i++) {
            rows.add(new Row(i == 0 ? Tr.get("生成群系") : "", found.get(i), false));
        }
    }

    private record CachedSpawns(long at, List<String> rows) {
    }

    private static final Map<EntityType<?>, CachedSpawns> SPAWN_CACHE = new java.util.HashMap<>();

    /** The scan walks every biome, so cache the result per entity type for a minute. */
    private static List<String> spawnRows(Registry<net.minecraft.world.level.biome.Biome> biomes,
                                          EntityType<?> type) {
        long now = System.currentTimeMillis();
        CachedSpawns cached = SPAWN_CACHE.get(type);
        if (cached != null && now - cached.at() < 60_000L) {
            return cached.rows();
        }
        List<String> found = new ArrayList<>();
        for (Map.Entry<net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome>,
                net.minecraft.world.level.biome.Biome> entry : biomes.entrySet()) {
            MobSpawnSettings settings = entry.getValue().getMobSettings();
            for (MobCategory category : MobCategory.values()) {
                for (MobSpawnSettings.SpawnerData data : settings.getMobs(category).unwrap()) {
                    if (data.type == type) {
                        found.add(BiomeNames.name(entry.getKey().location().toString())
                                + "（" + entry.getKey().location() + "）  "
                                + categoryName(category) + "  " + data.minCount + "-" + data.maxCount + Tr.get(" 只"));
                        break;
                    }
                }
            }
        }
        SPAWN_CACHE.put(type, new CachedSpawns(now, found));
        return found;
    }
    // --------------------------------------------------------------- live entity

    /** A specific entity in the world: real health/armour including runtime attribute modifiers. */
    public static List<Row> liveEntity(Entity entity) {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(Tr.get("实例信息"), "", true));
        rows.add(new Row(Tr.get("名称"), entity.getName().getString(), false));
        rows.add(new Row(Tr.get("类型"), BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString(), false));

        if (entity instanceof net.minecraft.world.entity.player.Player player) {
            rows.add(new Row(Tr.get("玩家"), player.getGameProfile().getName(), false));
            rows.add(new Row("UUID", player.getUUID().toString(), false));
        }
        if (entity instanceof LivingEntity living) {
            rows.add(new Row(Tr.get("血量"), number(living.getHealth()) + " / " + number(living.getMaxHealth()), false));
            rows.add(new Row(Tr.get("护甲"), Integer.toString(living.getArmorValue()), false));
            rows.add(new Row(Tr.get("攻击力"), number(attribute(living, Attributes.ATTACK_DAMAGE)), false));
            rows.add(new Row(Tr.get("移动速度"), number(attribute(living, Attributes.MOVEMENT_SPEED)), false));
        } else {
            rows.add(new Row(Tr.get("（非生物实体）"), Tr.get("没有血量 / 护甲属性"), false));
        }
        var position = entity.position();
        rows.add(new Row(Tr.get("坐标"), String.format(Locale.ROOT, "%.1f, %.1f, %.1f",
                position.x, position.y, position.z), false));

        rows.add(new Row(Tr.get("属性修饰符（运行时）"), "", true));
        int modifiers = 0;
        if (entity instanceof LivingEntity living) {
            modifiers += appendModifiers(rows, living, Attributes.MAX_HEALTH, Tr.get("生命上限"));
            modifiers += appendModifiers(rows, living, Attributes.ARMOR, Tr.get("护甲"));
            modifiers += appendModifiers(rows, living, Attributes.ATTACK_DAMAGE, Tr.get("攻击"));
            modifiers += appendModifiers(rows, living, Attributes.MOVEMENT_SPEED, Tr.get("移速"));
        }
        if (modifiers == 0) {
            rows.add(new Row(Tr.get("（无）"), Tr.get("该实例没有额外的属性修饰符"), false));
        }
        return rows;
    }

    private static int appendModifiers(List<Row> rows, LivingEntity living, Attribute attribute, String label) {
        AttributeInstance instance = living.getAttribute(attribute);
        if (instance == null) {
            return 0;
        }
        int count = 0;
        for (AttributeModifier modifier : instance.getModifiers()) {
            String operation = switch (modifier.getOperation()) {
                case ADDITION -> "+";
                case MULTIPLY_BASE -> Tr.get("×基础");
                case MULTIPLY_TOTAL -> Tr.get("×总");
            };
            rows.add(new Row(label, modifier.getName() + "  " + operation + number(modifier.getAmount()), false));
            count++;
        }
        return count;
    }

    // -------------------------------------------------------------------- utils

    /** Singleplayer uses the integrated server (full world-gen); multiplayer only has synced data. */
    private static RegistryAccess registryAccess() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getSingleplayerServer() != null) {
            return minecraft.getSingleplayerServer().registryAccess();
        }
        return minecraft.level == null ? null : minecraft.level.registryAccess();
    }

    private static List<String> entityTags(EntityType<?> type) {
        List<String> tags = new ArrayList<>();
        BuiltInRegistries.ENTITY_TYPE.getTags().forEach(pair -> {
            if (pair.getSecond().contains(type.builtInRegistryHolder())) {
                tags.add("#" + pair.getFirst().location());
            }
        });
        tags.sort(String::compareTo);
        return tags;
    }

    private static Entity createEntity(EntityType<?> type) {
        try {
            var level = Minecraft.getInstance().level;
            return level == null ? null : type.create(level);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static double attribute(LivingEntity living, Attribute attribute) {
        return living.getAttribute(attribute) == null ? 0.0 : living.getAttributeValue(attribute);
    }

    private static double destroySpeed(BlockState state) {
        try {
            return state.getDestroySpeed(null, null);
        } catch (Throwable ignored) {
            return -1.0;
        }
    }

    public static String number(double value) {
        if (value == Math.floor(value) && !Double.isInfinite(value)) {
            return Long.toString((long) value);
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String categoryName(MobCategory category) {
        return switch (category) {
            case MONSTER -> Tr.get("怪物");
            case CREATURE -> Tr.get("动物");
            case AMBIENT -> Tr.get("环境生物");
            case AXOLOTLS -> Tr.get("美西螈");
            case UNDERGROUND_WATER_CREATURE -> Tr.get("地下水生");
            case WATER_CREATURE -> Tr.get("水生");
            case WATER_AMBIENT -> Tr.get("水中环境");
            case MISC -> Tr.get("其他");
        };
    }

    private static String placementName(SpawnPlacements.Type placement) {
        if (placement == null) {
            return Tr.get("无限制");
        }
        return switch (placement) {
            case ON_GROUND -> Tr.get("地面");
            case IN_WATER -> Tr.get("水中");
            case NO_RESTRICTIONS -> Tr.get("不限制");
            case IN_LAVA -> Tr.get("岩浆中");
        };
    }
}
