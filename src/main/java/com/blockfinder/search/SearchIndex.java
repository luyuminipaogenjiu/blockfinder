package com.blockfinder.search;

import com.blockfinder.util.Tr;

import com.blockfinder.search.EntityFilter;
import com.blockfinder.util.TextMatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Searchable index of every block / entity type, with localized names.
 *
 * <p>Typing Tr.get("钻石") finds {@code minecraft:diamond_ore}, typing "diam" finds it too (prefix),
 * and "dore" still finds it through the fuzzy subsequence fallback.</p>
 */
public final class SearchIndex {

    public static final class Entry {
        public final String id;
        public final String name;
        public final String lowerId;
        public final String lowerName;
        /** Toneless full pinyin of the localized name, e.g. "zuanshikuangshi". */
        public final String pinyin;
        /** Pinyin initials, e.g. "zsks". */
        public final String initials;
        /** Pinyin per character, used for partial-pinyin matching. */
        public final java.util.List<String> syllables;
        /** Created on first use: building an ItemStack for every registry entry wasted memory. */
        private final java.util.function.Supplier<ItemStack> iconSupplier;
        private ItemStack icon;

        Entry(String id, String name, java.util.function.Supplier<ItemStack> iconSupplier) {
            this.id = id;
            this.name = name;
            this.lowerId = id.toLowerCase(Locale.ROOT);
            this.lowerName = name.toLowerCase(Locale.ROOT);
            this.pinyin = Pinyin.toPinyin(name);
            this.initials = Pinyin.initials(name);
            this.syllables = Pinyin.syllables(name);
            this.iconSupplier = iconSupplier;
        }

        public ItemStack icon() {
            if (this.icon == null) {
                this.icon = this.iconSupplier.get();
            }
            return this.icon;
        }
    }

    private static List<Entry> blocks;
    private static List<Entry> entities;

    private SearchIndex() {
    }

    public static List<Entry> blocks() {
        if (blocks == null) {
            List<Entry> list = new ArrayList<>();
            for (ResourceLocation key : BuiltInRegistries.BLOCK.keySet()) {
                Block block = BuiltInRegistries.BLOCK.get(key);
                String id = key.toString();
                list.add(new Entry(id, block.getName().getString(), () -> BlockFilter.iconOf(id)));
            }
            // Pseudo entry: one click adds every loot container (vanilla, Quark chests, Lootr…).
            list.add(new Entry("loot", Tr.get("战利品箱子"), () -> new ItemStack(Items.CHEST)));
            list.add(new Entry("jobsite", Tr.get("村民工作方块"), () -> new ItemStack(Items.COMPOSTER)));
            list.add(new Entry("beds", Tr.get("床"), () -> new ItemStack(Items.RED_BED)));
            list.sort(Comparator.comparing(entry -> entry.id));
            blocks = list;
        }
        return blocks;
    }

    public static List<Entry> entities() {
        if (entities == null) {
            List<Entry> list = new ArrayList<>();
            for (ResourceLocation key : BuiltInRegistries.ENTITY_TYPE.keySet()) {
                EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(key);
                String id = key.toString();
                list.add(new Entry(id, type.getDescription().getString(), () -> EntityFilter.iconOf(type)));
            }
            list.sort(Comparator.comparing(entry -> entry.id));
            entities = list;
        }
        return entities;
    }

    /** Best matches for the query, empty when the query is blank. */
    public static List<Entry> search(boolean blockTab, String query, int limit) {
        return search(blockTab, query, limit, null);
    }

    /** Same as above, but restricted to one namespace when {@code namespace} is non-null. */
    public static List<Entry> search(boolean blockTab, String query, int limit, String namespace) {
        String text = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) {
            return List.of();
        }
        List<Entry> source = blockTab ? blocks() : entities();

        List<Entry> scored = new ArrayList<>();
        List<Integer> scores = new ArrayList<>();
        for (Entry entry : source) {
            if (namespace != null && !entry.id.startsWith(namespace + ":")) {
                continue;
            }
            int score = score(entry, text);
            if (score >= 0) {
                scored.add(entry);
                scores.add(score);
            }
        }
        // Sort by score, then by the shortest (most specific) name.
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < scored.size(); i++) {
            order.add(i);
        }
        order.sort(Comparator.<Integer>comparingInt(scores::get)
                .thenComparingInt(i -> scored.get(i).name.length())
                .thenComparing(i -> scored.get(i).id));
        List<Entry> result = new ArrayList<>(Math.min(limit, scored.size()));
        for (int i = 0; i < order.size() && result.size() < limit; i++) {
            result.add(scored.get(order.get(i)));
        }
        return result;
    }

    /** Lower is better, -1 means no match. */
    private static int score(Entry entry, String query) {
        int score = TextMatch.score(query, entry.lowerId, entry.lowerName, entry.pinyin, entry.initials);
        if (score < 0 && TextMatch.isAsciiLetters(query)
                && TextMatch.partialPinyin(entry.syllables, query)) {
            return 4;
        }
        return score;
    }
    /** Total number of candidates matching the query, used for the "x-y / n" counter. */
    public static int count(boolean blockTab, String query) {
        return count(blockTab, query, null);
    }

    public static int count(boolean blockTab, String query, String namespace) {
        String text = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (Entry entry : blockTab ? blocks() : entities()) {
            if (namespace != null && !entry.id.startsWith(namespace + ":")) {
                continue;
            }
            if (score(entry, text) >= 0) {
                total++;
            }
        }
        return total;
    }
}
