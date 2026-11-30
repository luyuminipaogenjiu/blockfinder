package com.blockfinder.client.starmap;

import com.blockfinder.client.accessory.AccessoryOptimizer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Client-only graph of visible accessory data: attribute hubs and the items that modify them.
 * Items are grouped under one primary attribute so the map can start collapsed.
 */
public final class StarGraph {

    public enum Kind {ITEM, ATTRIBUTE}

    public static final class Node {
        public final Kind kind;
        public final String key;
        public final String label;
        public final ItemStack stack;
        public float x;
        public float y;

        Node(Kind kind, String key, String label, ItemStack stack) {
            this.kind = kind;
            this.key = key;
            this.label = label;
            this.stack = stack;
        }
    }

    public record Edge(Node from, Node to, String label) {
    }

    public final List<Node> nodes = new ArrayList<>();
    public final List<Edge> edges = new ArrayList<>();
    public final Map<String, Node> items = new LinkedHashMap<>();
    public final Map<String, Node> attributes = new LinkedHashMap<>();
    /** attribute key -> item keys that primarily belong to it */
    public final Map<String, List<String>> grouped = new LinkedHashMap<>();
    /** item key -> all attribute keys it touches */
    public final Map<String, List<String>> itemAttributes = new LinkedHashMap<>();

    public StarGraph() {
    }

    public static StarGraph build(Minecraft minecraft, int source, int maxItems) {
        StarGraph graph = new StarGraph();
        if (!AccessoryOptimizer.available() || minecraft.player == null) {
            return graph;
        }
        Set<String> seen = new LinkedHashSet<>();
        List<ItemStack> candidates = AccessoryOptimizer.candidates(minecraft, source);
        for (ItemStack stack : candidates) {
            if (stack.isEmpty() || graph.items.size() >= maxItems) {
                continue;
            }
            String id = AccessoryOptimizer.itemId(stack);
            if (!seen.add(id)) {
                continue;
            }
            Map<String, AccessoryOptimizer.Bonus> merged = new LinkedHashMap<>();
            for (String slotId : AccessoryOptimizer.eligibleSlots(stack, minecraft.player)) {
                Map<String, AccessoryOptimizer.Bonus> bonuses = AccessoryOptimizer.bonuses(
                        stack, slotId, 0, minecraft.player);
                for (Map.Entry<String, AccessoryOptimizer.Bonus> entry : bonuses.entrySet()) {
                    merged.put(entry.getKey(), entry.getValue());
                }
                if (!merged.isEmpty()) {
                    break;
                }
            }
            if (merged.isEmpty()) {
                // "All registered" contains tens of thousands of non-Curios items; skip them so
                // the graph only contains items that actually modify an attribute.
                continue;
            }
            Node item = new Node(Kind.ITEM, id, stack.getHoverName().getString(), stack.copy());
            graph.items.put(id, item);
            graph.nodes.add(item);
            List<String> attrs = new ArrayList<>();
            String primary = null;
            double bestWeight = -1;
            for (Map.Entry<String, AccessoryOptimizer.Bonus> entry : merged.entrySet()) {
                String key = entry.getKey();
                attrs.add(key);
                Node attribute = graph.attributes.computeIfAbsent(key,
                        k -> new Node(Kind.ATTRIBUTE, k, attributeLabel(k), ItemStack.EMPTY));
                if (!graph.nodes.contains(attribute)) {
                    graph.nodes.add(attribute);
                }
                graph.edges.add(new Edge(item, attribute, entry.getValue().text()));
                double weight = Math.abs(entry.getValue().flat())
                        + Math.abs(entry.getValue().basePercent())
                        + Math.abs(entry.getValue().totalPercent());
                if (weight > bestWeight) {
                    bestWeight = weight;
                    primary = key;
                }
            }
            if (primary != null) {
                graph.grouped.computeIfAbsent(primary, k -> new ArrayList<>()).add(id);
            }
            graph.itemAttributes.put(id, attrs);
        }
        for (String key : graph.attributes.keySet()) {
            graph.grouped.computeIfAbsent(key, k -> new ArrayList<>());
        }
        return graph;
    }

    private static String attributeLabel(String id) {
        try {
            var location = net.minecraft.resources.ResourceLocation.tryParse(id);
            if (location != null) {
                Attribute attribute = BuiltInRegistries.ATTRIBUTE.get(location);
                if (attribute != null) {
                    return Component.translatable(attribute.getDescriptionId()).getString();
                }
            }
        } catch (Throwable ignored) {
        }
        return id;
    }
}
