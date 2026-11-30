package com.blockfinder.search;

import com.blockfinder.util.Tr;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * A parsed block query (one row of the search list).
 *
 * <p>Supported syntax:</p>
 * <ul>
 *     <li>{@code minecraft:diamond_ore} – a single block, any block state</li>
 *     <li>{@code diamond_ore} – namespace defaults to {@code minecraft:}</li>
 *     <li>{@code #minecraft:logs} – every block in a tags</li>
 *     <li>{@code minecraft:oak_log[axis=y]} – only states with matching properties</li>
 *     <li>{@code a, b} – several entries OR-ed together</li>
 * </ul>
 */
public final class BlockFilter {

    private final String id;
    private final Predicate<BlockState> predicate;
    @Nullable
    private final String error;
    private final ItemStack icon;
    private final int stateCount;

    private BlockFilter(String id, Predicate<BlockState> predicate, @Nullable String error,
                        ItemStack icon, int stateCount) {
        this.id = id;
        this.predicate = predicate;
        this.error = error;
        this.icon = icon;
        this.stateCount = stateCount;
    }

    public boolean test(BlockState state) {
        return this.predicate.test(state);
    }

    public boolean isValid() {
        return this.error == null;
    }

    @Nullable
    public String getError() {
        return this.error;
    }

    public String getId() {
        return this.id;
    }

    /** Item used as the little picture in the GUI (may be empty for blocks without an item). */
    public ItemStack getIcon() {
        return this.icon;
    }

    public int getStateCount() {
        return this.stateCount;
    }

    private static final Set<String> JOBSITE_BLOCKS = Set.of(
            "minecraft:blast_furnace", "minecraft:smoker", "minecraft:cartography_table",
            "minecraft:brewing_stand", "minecraft:composter", "minecraft:barrel",
            "minecraft:fletching_table", "minecraft:cauldron", "minecraft:lectern",
            "minecraft:stonecutter", "minecraft:loom", "minecraft:smithing_table",
            "minecraft:grindstone");

    private static boolean isJobsite(BlockState state) {
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return key != null && JOBSITE_BLOCKS.contains(key.toString());
    }

    public static boolean isJobsiteAlias(String token) {
        return "jobsite".equalsIgnoreCase(token) || "job_site".equalsIgnoreCase(token)
                || "job_sites".equalsIgnoreCase(token) || Tr.get("工作站").equals(token) || Tr.get("工作方块").equals(token);
    }

    public static boolean isBedsAlias(String token) {
        return "beds".equalsIgnoreCase(token) || "bed".equalsIgnoreCase(token) || Tr.get("床").equals(token);
    }
    // ------------------------------------------------------------------ parsing

    public static BlockFilter parse(String input) {
        String trimmed = input == null ? "" : input.trim();
        if (trimmed.isEmpty()) {
            return invalid(trimmed, Tr.get("请输入方块 ID"));
        }

        List<Predicate<BlockState>> predicates = new ArrayList<>();
        List<String> names = new ArrayList<>();
        int stateCount = 0;
        ItemStack icon = ItemStack.EMPTY;

        for (String raw : trimmed.split("[,;\\s]+")) {
            String token = raw.trim();
            if (token.isEmpty()) {
                continue;
            }
            if (LootContainers.isAlias(token)) {
                predicates.add(LootContainers::isLootContainer);
                names.add("loot");
                if (icon.isEmpty()) {
                    icon = new ItemStack(Items.CHEST);
                }
                continue;
            }
            if (isJobsiteAlias(token)) {
                predicates.add(BlockFilter::isJobsite);
                names.add("jobsite");
                if (icon.isEmpty()) {
                    icon = new ItemStack(Items.COMPOSTER);
                }
                continue;
            }
            if (isBedsAlias(token)) {
                predicates.add(state -> state.is(BlockTags.BEDS));
                names.add("beds");
                if (icon.isEmpty()) {
                    icon = new ItemStack(Items.RED_BED);
                }
                continue;
            }
            if (token.startsWith("#")) {
                String id = normalize(token.substring(1));
                ResourceLocation location = ResourceLocation.tryParse(id);
                if (location == null) {
                    return invalid(trimmed, Tr.get("无效的标签: ") + token);
                }
                TagKey<Block> tag = TagKey.create(Registries.BLOCK, location);
                predicates.add(state -> state.is(tag));
                names.add("#" + id);
                if (icon.isEmpty()) {
                    icon = iconForTag(tag);
                }
                continue;
            }

            String idPart = token;
            String propsPart = null;
            int bracket = token.indexOf('[');
            if (bracket >= 0) {
                int end = token.endsWith("]") ? token.length() - 1 : token.length();
                if (end <= bracket + 1) {
                    return invalid(trimmed, Tr.get("属性写法不对: ") + token);
                }
                idPart = token.substring(0, bracket);
                propsPart = token.substring(bracket + 1, end);
            }

            ResourceLocation location = ResourceLocation.tryParse(normalize(idPart));
            if (location == null) {
                return invalid(trimmed, Tr.get("无效的方块 ID: ") + idPart);
            }
            Block block = BuiltInRegistries.BLOCK.getOptional(location).orElse(null);
            if (block == null) {
                return invalid(trimmed, Tr.get("找不到方块 ") + idPart + Tr.get("（模组没装或 ID 拼错）"));
            }
            if (icon.isEmpty()) {
                icon = iconFor(block);
            }

            if (propsPart == null) {
                predicates.add(state -> state.getBlock() == block);
                names.add(location.toString());
                stateCount += block.getStateDefinition().getPossibleStates().size();
                continue;
            }

            Map<String, String> wanted = new LinkedHashMap<>();
            for (String pair : propsPart.split(",")) {
                int eq = pair.indexOf('=');
                if (eq <= 0 || eq >= pair.length() - 1) {
                    return invalid(trimmed, Tr.get("属性写法不对: ") + pair);
                }
                wanted.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }

            Set<BlockState> matched = new HashSet<>();
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                if (matchesProperties(state, wanted)) {
                    matched.add(state);
                }
            }
            if (matched.isEmpty()) {
                return invalid(trimmed, Tr.get("属性对不上: ") + token);
            }
            predicates.add(matched::contains);
            names.add(location + propsPart);
            stateCount += matched.size();
        }

        if (predicates.isEmpty()) {
            return invalid(trimmed, Tr.get("无法识别输入"));
        }
        String description = String.join(" + ", names);
        if (predicates.size() == 1) {
            return new BlockFilter(description, predicates.get(0), null, icon, stateCount);
        }
        return new BlockFilter(description, state -> {
            for (Predicate<BlockState> predicate : predicates) {
                if (predicate.test(state)) {
                    return true;
                }
            }
            return false;
        }, null, icon, stateCount);
    }

    private static ItemStack iconFor(Block block) {
        Item item = block.asItem();
        return item == null || item == net.minecraft.world.item.Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    private static ItemStack iconForTag(TagKey<Block> tag) {
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block.defaultBlockState().is(tag)) {
                ItemStack icon = iconFor(block);
                if (!icon.isEmpty()) {
                    return icon;
                }
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean matchesProperties(BlockState state, Map<String, String> wanted) {
        for (Map.Entry<String, String> entry : wanted.entrySet()) {
            Property<?> property = state.getBlock().getStateDefinition().getProperty(entry.getKey());
            if (property == null || !propertyName(state, property).equalsIgnoreCase(entry.getValue())) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static String propertyName(BlockState state, Property<?> property) {
        Property raw = property;
        return raw.getName(state.getValue(raw));
    }

    private static String normalize(String id) {
        String trimmed = id.trim();
        return trimmed.indexOf(':') >= 0 ? trimmed : "minecraft:" + trimmed;
    }

    private static BlockFilter invalid(String id, String message) {
        return new BlockFilter(id, state -> false, message, ItemStack.EMPTY, 0);
    }

    // --------------------------------------------------------------- suggestions

    /** Fuzzy list of registry ids for the input box, shortest match first. */
    public static List<String> suggest(String raw, int limit) {
        String query = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty() || query.startsWith("#")) {
            return List.of();
        }
        boolean namespaced = query.indexOf(':') >= 0;
        List<String> prefix = new ArrayList<>();
        List<String> partial = new ArrayList<>();
        for (ResourceLocation location : BuiltInRegistries.BLOCK.keySet()) {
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

    /** Icon for an arbitrary id, used by the suggestion dropdown. */
    public static ItemStack iconOf(String id) {
        BlockFilter filter = parse(id);
        return filter.isValid() ? filter.getIcon() : ItemStack.EMPTY;
    }
}
