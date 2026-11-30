package com.blockfinder.client.starmap;

import com.blockfinder.client.accessory.AccessoryOptimizer;
import com.blockfinder.client.accessory.PlanMath;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Draft of candidate items with a visible-modifier summary, slot conflicts and a confidence
 * estimate. Everything here is computed from client-visible data only.
 */
public final class StarDraft {

    public enum Confidence {HIGH, MEDIUM, LOW}

    public record AttributeLine(String attributeId, String label, double currentValue,
                                double estimated, PlanMath.Contribution contribution, String note) {
    }

    public record Summary(List<AttributeLine> lines, List<String> conflicts, Confidence confidence,
                          java.util.Map<String, Integer> slotUse) {
    }

    private StarDraft() {
    }

    public static Summary summarize(Minecraft minecraft, StarGraph graph, Set<String> draft) {
        Map<String, PlanMath.Contribution> totals = new LinkedHashMap<>();
        Map<String, Integer> slotUse = new LinkedHashMap<>();
        List<String> conflicts = new ArrayList<>();
        boolean slotDataAvailable = !AccessoryOptimizer.slotCounts(minecraft.player).isEmpty();
        Map<String, Integer> slotCounts = AccessoryOptimizer.slotCounts(minecraft.player);
        for (String id : draft) {
            StarGraph.Node node = graph.items.get(id);
            if (node == null || node.stack.isEmpty()) {
                continue;
            }
            ItemStack stack = node.stack;
            Set<String> slots = AccessoryOptimizer.eligibleSlots(stack, minecraft.player);
            if (!slots.isEmpty()) {
                String slot = slots.iterator().next();
                slotUse.merge(slot, 1, Integer::sum);
            }
            for (String slot : slots) {
                Map<String, AccessoryOptimizer.Bonus> bonuses = AccessoryOptimizer.bonuses(
                        stack, slot, 0, minecraft.player);
                for (Map.Entry<String, AccessoryOptimizer.Bonus> entry : bonuses.entrySet()) {
                    PlanMath.Contribution old = totals.getOrDefault(entry.getKey(),
                            new PlanMath.Contribution(0, 0, 0));
                    AccessoryOptimizer.Bonus bonus = entry.getValue();
                    totals.put(entry.getKey(), new PlanMath.Contribution(
                            old.flat() + bonus.flat(),
                            old.basePercent() + bonus.basePercent(),
                            old.totalPercent() + bonus.totalPercent()));
                }
                if (!bonuses.isEmpty()) {
                    break;
                }
            }
        }
        if (slotDataAvailable) {
            for (Map.Entry<String, Integer> entry : slotUse.entrySet()) {
                int available = slotCounts.getOrDefault(entry.getKey(), 0);
                if (entry.getValue() > available) {
                    conflicts.add(AccessoryOptimizer.slotName(entry.getKey()) + " "
                            + entry.getValue() + " > " + available);
                }
            }
        }
        List<AttributeLine> lines = new ArrayList<>();
        for (Map.Entry<String, PlanMath.Contribution> entry : totals.entrySet()) {
            String key = entry.getKey();
            ResourceLocation location = ResourceLocation.tryParse(key);
            Attribute attribute = location == null ? null : BuiltInRegistries.ATTRIBUTE.get(location);
            String label = attribute == null ? key : net.minecraft.network.chat.Component
                    .translatable(attribute.getDescriptionId()).getString();
            double current = 0.0;
            AttributeInstance instance = attribute == null || minecraft.player == null
                    ? null : minecraft.player.getAttribute(attribute);
            if (instance != null) {
                current = instance.getValue();
            }
            StarCorrections.Correction correction = StarCorrections.get(key);
            double estimated = PlanMath.maxValue(current, List.of(), List.of(entry.getValue()));
            if (correction != null) {
                estimated += correction.flat();
            }
            lines.add(new AttributeLine(key, label, current, estimated, entry.getValue(),
                    correction == null ? "" : correction.note()));
        }
        Confidence confidence;
        if (!AccessoryOptimizer.available() || !slotDataAvailable) {
            confidence = Confidence.LOW;
        } else if (!conflicts.isEmpty()) {
            confidence = Confidence.MEDIUM;
        } else {
            confidence = Confidence.HIGH;
        }
        return new Summary(lines, conflicts, confidence, slotUse);
    }
}
