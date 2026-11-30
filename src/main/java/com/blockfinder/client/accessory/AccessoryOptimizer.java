package com.blockfinder.client.accessory;

import com.blockfinder.BlockFinder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.common.util.LazyOptional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Accessory optimizer backed by the real Curios API and the attribute system.
 *
 * <p>Curios is a compile-only dependency: this class is only touched after
 * {@link #available()} returns true, so the mod still runs without Curios installed.</p>
 */
public final class AccessoryOptimizer {

    public record Attr(String id, String name, Attribute attribute) {
    }

    /** Flat and percentage totals for one attribute, in game units. */
    /** Attribute contribution split by operation: flat, multiply-base and multiply-total (in % points). */
    public record Bonus(double flat, double basePercent, double totalPercent) {
        public Bonus(double flat, double percent) {
            this(flat, 0.0, percent);
        }

        public double percent() {
            return this.basePercent + this.totalPercent;
        }

        public double sum() {
            return this.flat + percent();
        }

        public String text() {
            String percentText = "+" + trim(percent()) + "% (=+" + trim(percent() / 100.0) + "x)";
            if (percent() != 0.0 && this.flat != 0.0) {
                return "+" + trim(this.flat) + " / " + percentText;
            }
            if (percent() != 0.0) {
                return percentText;
            }
            return "+" + trim(this.flat);
        }

        private static String trim(double value) {
            return value == Math.rint(value) ? String.valueOf((long) value)
                    : String.format(Locale.ROOT, "%.1f", value);
        }
    }

    public record Equipped(String id, int index, ItemStack stack) {
    }

    public record Scored(ItemStack stack, double total, double primary, Map<String, Bonus> bonuses) {
    }

    public record SlotRow(String id, int index, ItemStack current, double currentScore,
                          ItemStack best, double bestScore) {
    }

    public record Plan(List<SlotRow> rows, double currentTotal, double bestTotal) {
    }

    private static final UUID MODIFIER_ID = UUID.nameUUIDFromBytes("blockfinder-accessory".getBytes());
    private static List<Attr> catalog;

    private AccessoryOptimizer() {
    }

    public static boolean available() {
        return ModList.get().isLoaded("curios");
    }

    public static List<Attr> attributes() {
        if (catalog == null) {
            List<Attr> list = new ArrayList<>();
            for (Attribute attribute : BuiltInRegistries.ATTRIBUTE) {
                ResourceLocation key = BuiltInRegistries.ATTRIBUTE.getKey(attribute);
                if (key != null) {
                    list.add(new Attr(key.toString(), Component.translatable(attribute.getDescriptionId()).getString(),
                            attribute));
                }
            }
            list.sort(Comparator.comparing(Attr::name, String.CASE_INSENSITIVE_ORDER));
            catalog = list;
        }
        return catalog;
    }

    public static Attr attribute(String id) {
        for (Attr attr : attributes()) {
            if (attr.id().equals(id)) {
                return attr;
            }
        }
        return null;
    }

    public static String attributeName(String id) {
        Attr attr = attribute(id);
        return attr == null ? id : attr.name();
    }

    public static Set<String> allAttributeIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (Attr attr : attributes()) {
            ids.add(attr.id());
        }
        return ids;
    }

    private static Object handler(Player player) {
        if (!available() || player == null) {
            return null;
        }
        LazyOptional<top.theillusivec4.curios.api.type.capability.ICuriosItemHandler> optional =
                top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(player);
        return optional.resolve().orElse(null);
    }

    public static Map<String, Integer> slotCounts(Player player) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        Object raw = handler(player);
        if (!(raw instanceof top.theillusivec4.curios.api.type.capability.ICuriosItemHandler handler)) {
            return counts;
        }
        for (Map.Entry<String, top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler> entry
                : handler.getCurios().entrySet()) {
            counts.put(entry.getKey(), entry.getValue().getSlots());
        }
        return counts;
    }

    /** Whether an item fits a slot; the generic "curio" slot accepts any accessory. */
    public static boolean canEquip(ItemStack stack, String slotId, Player player) {
        Set<String> slots = eligibleSlots(stack, player);
        if (slots.contains(slotId)) {
            return true;
        }
        return "curio".equals(slotId) && !slots.isEmpty();
    }

    /** A slot lock keeps the current item in that exact slot (used by the left star). */
    public static boolean isSlotLocked(String id, int index) {
        return BlockFinder.CONFIG.accessorySlotLocks.contains(id + "#" + index);
    }

    public static void toggleSlotLock(String id, int index) {
        String key = id + "#" + index;
        if (!BlockFinder.CONFIG.accessorySlotLocks.remove(key)) {
            BlockFinder.CONFIG.accessorySlotLocks.add(key);
        }
        BlockFinder.CONFIG.save();
    }

    /** Slot-specific pin: the exact item that must go into this slot (supports multi-copy items). */
    public static String slotPin(String id, int index) {
        return BlockFinder.CONFIG.accessorySlotPins.get(id + "#" + index);
    }

    public static void toggleSlotPin(String id, int index, String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return;
        }
        String key = id + "#" + index;
        String current = BlockFinder.CONFIG.accessorySlotPins.get(key);
        if (itemId.equals(current)) {
            BlockFinder.CONFIG.accessorySlotPins.remove(key);
        } else {
            BlockFinder.CONFIG.accessorySlotPins.put(key, itemId);
        }
        BlockFinder.CONFIG.save();
    }

    /** Item ids of everything currently equipped in Curios slots. */
    public static Set<String> equippedIds(Player player) {
        Set<String> ids = new LinkedHashSet<>();
        for (Equipped equipped : equipped(player)) {
            ids.add(itemId(equipped.stack()));
        }
        return ids;
    }

    public static List<Equipped> equipped(Player player) {
        List<Equipped> list = new ArrayList<>();
        Object raw = handler(player);
        if (!(raw instanceof top.theillusivec4.curios.api.type.capability.ICuriosItemHandler handler)) {
            return list;
        }
        for (Map.Entry<String, top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler> entry
                : handler.getCurios().entrySet()) {
            top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler stacks =
                    entry.getValue().getStacks();
            for (int i = 0; i < stacks.getSlots(); i++) {
                ItemStack stack = stacks.getStackInSlot(i);
                if (!stack.isEmpty()) {
                    list.add(new Equipped(entry.getKey(), i, stack.copy()));
                }
            }
        }
        return list;
    }

    /** Slot ids this item can go into, straight from Curios data. */
    public static Set<String> eligibleSlots(ItemStack stack, Player player) {
        Set<String> ids = new LinkedHashSet<>();
        if (!available() || player == null || stack.isEmpty()) {
            return ids;
        }
        ids.addAll(top.theillusivec4.curios.api.CuriosApi.getItemStackSlots(stack, player).keySet());
        return ids;
    }

    /** Attribute bonuses the item would grant in the given slot context. */
    public static Map<String, Bonus> bonuses(ItemStack stack, String slotId, int index, Player player) {
        Map<String, Bonus> out = new HashMap<>();
        if (!available() || player == null || stack.isEmpty() || slotId == null) {
            return out;
        }
        com.google.common.collect.Multimap<Attribute, AttributeModifier> modifiers =
                top.theillusivec4.curios.api.CuriosApi.getAttributeModifiers(
                        new top.theillusivec4.curios.api.SlotContext(slotId, player, index, false, true),
                        MODIFIER_ID, stack);
        for (Map.Entry<Attribute, AttributeModifier> entry : modifiers.entries()) {
            ResourceLocation key = BuiltInRegistries.ATTRIBUTE.getKey(entry.getKey());
            if (key == null) {
                continue;
            }
            AttributeModifier modifier = entry.getValue();
            Bonus old = out.getOrDefault(key.toString(), new Bonus(0.0, 0.0));
            switch (modifier.getOperation()) {
                case ADDITION -> out.put(key.toString(), new Bonus(old.flat() + modifier.getAmount(),
                        old.basePercent(), old.totalPercent()));
                case MULTIPLY_BASE -> out.put(key.toString(), new Bonus(old.flat(),
                        old.basePercent() + modifier.getAmount() * 100.0, old.totalPercent()));
                default -> out.put(key.toString(), new Bonus(old.flat(), old.basePercent(),
                        old.totalPercent() + modifier.getAmount() * 100.0));
            }
        }
        return out;
    }

    /** Best bonus set for this item across its eligible slots (used for ranking lists). */
    public static Map<String, Bonus> bestBonuses(ItemStack stack, Player player) {
        Map<String, Bonus> best = null;
        double bestScore = -Double.MAX_VALUE;
        for (String slot : eligibleSlots(stack, player)) {
            Map<String, Bonus> bonus = bonuses(stack, slot, 0, player);
            double score = 0.0;
            for (Bonus value : bonus.values()) {
                score += value.sum();
            }
            if (score > bestScore) {
                bestScore = score;
                best = bonus;
            }
        }
        return best == null ? Map.of() : best;
    }

    /** Stable registry id used by the disabled/pinned lists. */
    public static String itemId(ItemStack stack) {
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key == null ? stack.getItem().toString() : key.toString();
    }

    public static boolean isDisabled(ItemStack stack) {
        return BlockFinder.CONFIG.accessoryDisabled.contains(itemId(stack));
    }

    public static void toggleDisabled(ItemStack stack) {
        String id = itemId(stack);
        if (!BlockFinder.CONFIG.accessoryDisabled.remove(id)) {
            BlockFinder.CONFIG.accessoryDisabled.add(id);
        }
        BlockFinder.CONFIG.save();
    }

    public static void capture(AbstractContainerScreen<?> screen) {
        SnapshotStore.capture(screen);
    }


    public static void clearSnapshot() {
        SnapshotStore.clear();
    }

    public static int snapshotSize() {
        return SnapshotStore.size();
    }

    public static List<ItemStack> snapshotStacks() {
        return SnapshotStore.stacks();
    }


    public static List<ItemStack> inventoryStacks(Player player) {
        List<ItemStack> list = new ArrayList<>();
        if (player == null) {
            return list;
        }
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.isEmpty()) {
                list.add(stack.copy());
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (!stack.isEmpty()) {
                list.add(stack.copy());
            }
        }
        return list;
    }

    public static List<ItemStack> allRegistered() {
        List<ItemStack> list = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            list.add(new ItemStack(item));
        }
        return list;
    }

    /** Candidates for the current source mode. */
    public static List<ItemStack> candidates(Minecraft minecraft, int source) {
        Player player = minecraft.player;
        List<ItemStack> list = new ArrayList<>();
        if (source == 1) {
            return snapshotStacks();
        }
        if (source == 2) {
            return allRegistered();
        }
        for (Equipped equipped : equipped(player)) {
            list.add(equipped.stack().copy());
        }
        list.addAll(inventoryStacks(player));
        list.addAll(snapshotStacks());
        return list;
    }

    public static double score(Map<String, Bonus> bonuses, Set<String> attributes) {
        double total = 0.0;
        for (String id : attributes) {
            Bonus bonus = bonuses.get(id);
            if (bonus != null) {
                total += bonus.sum();
            }
        }
        return total;
    }

    public static List<Scored> rank(List<ItemStack> stacks, Set<String> attributes, String primary) {
        Map<String, Scored> byItem = new LinkedHashMap<>();
        for (ItemStack stack : stacks) {
            if (stack.isEmpty() || isDisabled(stack)) {
                continue;
            }
            Map<String, Bonus> bonus = bestBonuses(stack, Minecraft.getInstance().player);
            if (bonus.isEmpty()) {
                continue;
            }
            double total = score(bonus, attributes);
            Bonus primaryBonus = primary == null || primary.isBlank() ? null : bonus.get(primary);
            double primaryValue = primaryBonus == null ? 0.0 : primaryBonus.sum();
            if (total <= 0.0 && primaryValue <= 0.0) {
                continue;
            }
            String key = itemId(stack);
            Scored existing = byItem.get(key);
            if (existing == null || total > existing.total()) {
                byItem.put(key, new Scored(stack.copy(), total, primaryValue, bonus));
            }
        }
        List<Scored> list = new ArrayList<>(byItem.values());
        if (primary != null && !primary.isBlank()) {
            list.sort(Comparator.comparingDouble(Scored::primary).reversed()
                    .thenComparing(Comparator.comparingDouble(Scored::total).reversed()));
        } else {
            list.sort(Comparator.comparingDouble(Scored::total).reversed());
        }
        return list;
    }

    public static boolean isPinned(ItemStack stack) {
        return BlockFinder.CONFIG.accessoryPinned.contains(itemId(stack));
    }

    public static void togglePinned(ItemStack stack) {
        String id = itemId(stack);
        if (!BlockFinder.CONFIG.accessoryPinned.remove(id)) {
            BlockFinder.CONFIG.accessoryPinned.add(id);
        }
        BlockFinder.CONFIG.save();
    }

    /**
     * Best plan: pinned items are forced into a matching free slot first, then every remaining slot
     * takes the highest-scoring eligible candidate. An item id is only used once in the whole plan;
     * "all items" mode still lists one entry per id, so the same ring is never recommended twice.
     */
    public static Plan plan(Minecraft minecraft, int source, Set<String> attributes, String primary,
                            boolean autoFill) {
        Player player = minecraft.player;
        Map<String, Integer> counts = new HashMap<>(slotCounts(player));
        List<ItemStack> candidates = candidates(minecraft, source);
        List<Scored> ranked = rank(candidates, attributes, primary);

        record SlotDef(String id, int index) {
        }
        Set<String> wornIds = equippedIds(player);
        Set<String> usedIds = new LinkedHashSet<>();
        Map<String, Integer> limits = new HashMap<>();
        for (ItemStack candidate : candidates) {
            limits.merge(itemId(candidate), 1, Integer::sum);
        }
        for (String id : SnapshotStore.ids()) {
            limits.merge(id, Math.max(1, SnapshotStore.count(id)), Math::max);
        }
        Map<String, Integer> usedCount = new HashMap<>();
        Map<String, SlotRow> rows = new LinkedHashMap<>();
        Set<String> forced = new LinkedHashSet<>(BlockFinder.CONFIG.accessoryPinned);
        if (BlockFinder.CONFIG.accessoryAutoSlotItems) {
            int added = 0;
            for (Scored scored : ranked) {
                String id = itemId(scored.stack());
                if (added >= 8) {
                    break;
                }
                if (!wornIds.contains(id) && !forced.contains(id)
                        && !slotBonus(scored.stack(), player).isEmpty()) {
                    forced.add(id);
                    added++;
                }
            }
        }
        // Expansion trinkets grow the slot pool before the slot list is built.
        for (String forcedId : forced) {
            if (wornIds.contains(forcedId)) {
                // Already equipped: getSlots() already includes its bonus; adding it again would
                // double-count the slot.
                continue;
            }
            ItemStack forcedStack = findById(candidates, forcedId);
            if (forcedStack.isEmpty()) {
                continue;
            }
            boolean fitsSomewhere = false;
            for (String slotId : counts.keySet()) {
                if (canEquip(forcedStack, slotId, player)) {
                    fitsSomewhere = true;
                    break;
                }
            }
            if (!fitsSomewhere) {
                continue;
            }
            for (Map.Entry<String, Integer> bonus : slotBonus(forcedStack, player).entrySet()) {
                counts.merge(bonus.getKey(), bonus.getValue(), Integer::sum);
            }
        }
        List<SlotDef> slots = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            for (int index = 0; index < entry.getValue(); index++) {
                slots.add(new SlotDef(entry.getKey(), index));
            }
        }

        // Slot-specific pins: place the exact requested item in that slot, then reserve its id.
        for (SlotDef slot : slots) {
            String pinnedItem = slotPin(slot.id(), slot.index());
            if (pinnedItem == null || rows.containsKey(slot.id() + "#" + slot.index())) {
                continue;
            }
            ItemStack stack = findById(candidates, pinnedItem);
            if (stack.isEmpty() || !canEquip(stack, slot.id(), player)) {
                continue;
            }
            ItemStack current = currentInSlot(player, slot.id(), slot.index());
            double currentScore = current.isEmpty() ? 0.0
                    : score(bonuses(current, slot.id(), slot.index(), player), attributes);
            rows.put(slot.id() + "#" + slot.index(), new SlotRow(slot.id(), slot.index(), current,
                    currentScore, stack.copy(),
                    score(bonuses(stack, slot.id(), slot.index(), player), attributes)));
            usedIds.add(pinnedItem);
        }

        // Locked slots keep their current item and reserve its id for other slots.
        for (SlotDef slot : slots) {
            if (!isSlotLocked(slot.id(), slot.index())) {
                continue;
            }
            ItemStack current = currentInSlot(player, slot.id(), slot.index());
            if (current.isEmpty()) {
                continue;
            }
            double lockedScore = score(bonuses(current, slot.id(), slot.index(), player), attributes);
            rows.put(slot.id() + "#" + slot.index(), new SlotRow(slot.id(), slot.index(), current.copy(),
                    lockedScore, current.copy(), lockedScore));
            usedIds.add(itemId(current));
        }


        // Pinned items that are already equipped lock their own slot: the right column must show
        // the same item instead of recommending a replacement over it.
        for (String pinnedId : forced) {
            for (Equipped equipped : equipped(player)) {
                if (!itemId(equipped.stack()).equals(pinnedId)) {
                    continue;
                }
                String key = equipped.id() + "#" + equipped.index();
                if (rows.containsKey(key)) {
                    continue;
                }
                double score = score(bonuses(equipped.stack(), equipped.id(), equipped.index(), player), attributes);
                rows.put(key, new SlotRow(equipped.id(), equipped.index(), equipped.stack().copy(),
                        score, equipped.stack().copy(), score));
                usedIds.add(pinnedId);
                break;
            }
        }

        for (String pinnedId : forced) {
            ItemStack stack = findById(candidates, pinnedId);
            if (stack.isEmpty() || usedIds.contains(pinnedId)) {
                continue;
            }
            for (SlotDef slot : slots) {
                if (rows.containsKey(slot.id() + "#" + slot.index())
                        || !canEquip(stack, slot.id(), player)) {
                    continue;
                }
                ItemStack current = currentInSlot(player, slot.id(), slot.index());
                Map<String, Bonus> bonus = bonuses(stack, slot.id(), slot.index(), player);
                rows.put(slot.id() + "#" + slot.index(), new SlotRow(slot.id(), slot.index(), current,
                        current.isEmpty() ? 0.0 : score(bonuses(current, slot.id(), slot.index(), player), attributes),
                        stack.copy(), score(bonus, attributes)));
                usedIds.add(pinnedId);
                break;
            }
        }

        for (SlotDef slot : slots) {
            String key = slot.id() + "#" + slot.index();
            if (rows.containsKey(key)) {
                continue;
            }
            ItemStack current = currentInSlot(player, slot.id(), slot.index());
            if (!autoFill) {
                Map<String, Bonus> currentBonus = current.isEmpty()
                        ? Map.of() : bonuses(current, slot.id(), slot.index(), player);
                rows.put(key, new SlotRow(slot.id(), slot.index(), current,
                        score(currentBonus, attributes), ItemStack.EMPTY, 0.0));
                continue;
            }
            double currentScore = current.isEmpty() ? 0.0
                    : score(bonuses(current, slot.id(), slot.index(), player), attributes);
            ItemStack best = ItemStack.EMPTY;
            double bestScore = 0.0;
            double bestKey = -Double.MAX_VALUE;
            double currentKey = primary == null || primary.isBlank()
                    ? currentScore
                    : bonuses(current, slot.id(), slot.index(), player)
                    .getOrDefault(primary, new Bonus(0.0, 0.0)).sum();
            for (Scored scored : ranked) {
                String itemId = itemId(scored.stack());
                int maxCopies = BlockFinder.CONFIG.accessoryAllowDuplicateIds
                        ? Math.max(1, limits.getOrDefault(itemId, 1)) : 1;
                if (wornIds.contains(itemId) || usedCount.getOrDefault(itemId, 0) >= maxCopies
                        || !canEquip(scored.stack(), slot.id(), player)) {
                    continue;
                }
                Map<String, Bonus> bonus = bonuses(scored.stack(), slot.id(), slot.index(), player);
                double total = score(bonus, attributes);
                double key2 = primary == null || primary.isBlank()
                        ? total : bonus.getOrDefault(primary, new Bonus(0.0, 0.0)).sum();
                // Only suggest actual upgrades; a zero/negative delta made the target value drop.
                if (key2 <= currentKey + 0.0001) {
                    continue;
                }
                if (best.isEmpty() || key2 > bestKey) {
                    best = scored.stack();
                    bestScore = total;
                    bestKey = key2;
                }
            }
            if (!best.isEmpty()) {
                String bestId = itemId(best);
                usedIds.add(bestId);
                usedCount.merge(bestId, 1, Integer::sum);
            }
            rows.put(key, new SlotRow(slot.id(), slot.index(), current, currentScore, best, bestScore));
        }

        List<SlotRow> ordered = new ArrayList<>();
        double currentTotal = 0.0;
        double fallbackDelta = 0.0;
        Attr target = primary == null || primary.isBlank() ? null : attribute(primary);
        double base = target != null && player != null && player.getAttribute(target.attribute()) != null
                ? player.getAttribute(target.attribute()).getValue() : Double.NaN;
        List<PlanMath.Contribution> currentContributions = new ArrayList<>();
        List<PlanMath.Contribution> bestContributions = new ArrayList<>();
        for (SlotDef slot : slots) {
            SlotRow row = rows.get(slot.id() + "#" + slot.index());
            if (row != null) {
                ordered.add(row);
                currentTotal += row.currentScore();
                if (row.best().isEmpty()) {
                    continue;
                }
                if (Double.isNaN(base)) {
                    fallbackDelta += row.bestScore() - row.currentScore();
                    continue;
                }
                Map<String, Bonus> currentBonus = row.current().isEmpty() ? Map.of()
                        : bonuses(row.current(), row.id(), row.index(), player);
                Map<String, Bonus> bestBonus = row.best().isEmpty() ? Map.of()
                        : bonuses(row.best(), row.id(), row.index(), player);
                Bonus cur = currentBonus.get(primary);
                Bonus best = bestBonus.get(primary);
                currentContributions.add(new PlanMath.Contribution(
                        cur == null ? 0.0 : cur.flat(),
                        cur == null ? 0.0 : cur.basePercent(),
                        cur == null ? 0.0 : cur.totalPercent()));
                bestContributions.add(new PlanMath.Contribution(
                        best == null ? 0.0 : best.flat(),
                        best == null ? 0.0 : best.basePercent(),
                        best == null ? 0.0 : best.totalPercent()));
            }
        }
        if (!Double.isNaN(base)) {
            double maxValue = PlanMath.maxValue(base, currentContributions, bestContributions);
            Attribute targetAttribute = target == null ? null : target.attribute();
            if (targetAttribute instanceof net.minecraft.world.entity.ai.attributes.RangedAttribute ranged) {
                maxValue = Mth.clamp(maxValue, ranged.getMinValue(), ranged.getMaxValue());
            }
            return new Plan(ordered, base, maxValue);
        }
        return new Plan(ordered, currentTotal, currentTotal + fallbackDelta);
    }

    private static ItemStack findById(List<ItemStack> stacks, String id) {
        for (ItemStack stack : stacks) {
            if (itemId(stack).equals(id)) {
                return stack;
            }
        }
        // Pinned items may live outside the current source (e.g. a storage snapshot); resolve them
        // from the registry so pinning always works.
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key != null) {
            var item = BuiltInRegistries.ITEM.getOptional(key);
            if (item.isPresent()) {
                return new ItemStack(item.get());
            }
        }
        return ItemStack.EMPTY;
    }

    private static ItemStack currentInSlot(Player player, String id, int index) {
        for (Equipped equipped : equipped(player)) {
            if (equipped.id().equals(id) && equipped.index() == index) {
                return equipped.stack();
            }
        }
        return ItemStack.EMPTY;
    }

    /** Extra slots granted by an item, parsed from its tooltip ("+1 戒指槽位" / "+1 ring slot"). */
    public static Map<String, Integer> slotBonus(ItemStack stack) {
        Map<String, Integer> bonus = new HashMap<>();
        if (stack.isEmpty()) {
            return bonus;
        }
        for (String line : tooltipLines(stack)) {
            String lower = line.toLowerCase(Locale.ROOT);
            if (!lower.contains("槽") && !lower.contains("栏") && !lower.contains("欄")
                    && !lower.contains("slot")) {
                continue;
            }
            java.util.regex.Matcher number = java.util.regex.Pattern.compile("[+＋]?(\\d+)").matcher(line);
            if (!number.find()) {
                continue;
            }
            int amount;
            try {
                amount = Integer.parseInt(number.group(1));
            } catch (NumberFormatException e) {
                continue;
            }
            if (amount <= 0) {
                continue;
            }
            String id = null;
            for (String keyword : SLOT_KEYWORDS) {
                if (lower.contains(keyword)) {
                    id = slotId(keyword);
                    break;
                }
            }
            if (id != null) {
                bonus.merge(id, amount, Integer::sum);
            }
        }
        return bonus;
    }

    /** Same as slotBonus(ItemStack) but also reads Curios SlotAttribute modifiers. */
    public static Map<String, Integer> slotBonus(ItemStack stack, Player player) {
        Map<String, Integer> bonus = slotBonus(stack);
        if (!available() || player == null || stack.isEmpty()) {
            return bonus;
        }
        try {
            com.google.common.collect.Multimap<Attribute, AttributeModifier> modifiers =
                    top.theillusivec4.curios.api.CuriosApi.getAttributeModifiers(
                            new top.theillusivec4.curios.api.SlotContext("curio", player, 0, false, true),
                            MODIFIER_ID, stack);
            for (Map.Entry<Attribute, AttributeModifier> entry : modifiers.entries()) {
                if (entry.getKey() instanceof top.theillusivec4.curios.api.SlotAttribute slotAttribute) {
                    int amount = (int) Math.round(entry.getValue().getAmount());
                    if (amount > 0) {
                        bonus.merge(slotAttribute.getIdentifier(), amount, Integer::sum);
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return bonus;
    }

    private static final String[] SLOT_KEYWORDS = {
            "戒指", "ring", "项链", "necklace", "护符", "charm", "腰带", "belt",
            "手镯", "bracelet", "耳环", "earring", "胸", "body", "头", "head",
            "背", "back", "足", "feet", "手", "hands", "面具", "mask", "圣物", "reliquary"
    };

    private static String slotId(String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "戒指", "ring" -> "ring";
            case "项链", "necklace" -> "necklace";
            case "护符", "charm" -> "charm";
            case "腰带", "belt" -> "belt";
            case "手镯", "bracelet" -> "bracelet";
            case "胸", "body" -> "body";
            case "头", "head" -> "head";
            case "背", "back" -> "back";
            case "足", "feet" -> "feet";
            case "手", "hands" -> "hands";
            case "耳环", "earring" -> "earring";
            case "面具", "mask" -> "mask";
            case "圣物", "reliquary" -> "reliquary";
            default -> null;
        };
    }

    private static final Map<String, List<String>> TOOLTIP_CACHE = new HashMap<>();

    private static List<String> tooltipLines(ItemStack stack) {
        String cacheKey = itemId(stack) + "#" + stack.getTag();
        List<String> cached = TOOLTIP_CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        List<String> lines = new ArrayList<>();
        for (net.minecraft.network.chat.Component line : stack.getTooltipLines(
                Minecraft.getInstance().player, net.minecraft.world.item.TooltipFlag.NORMAL)) {
            lines.add(line.getString());
        }
        if (TOOLTIP_CACHE.size() > 1024) {
            TOOLTIP_CACHE.clear();
        }
        TOOLTIP_CACHE.put(cacheKey, lines);
        return lines;
    }

    public static String slotName(String id) {
        return switch (id) {
            case "ring" -> "戒指";
            case "necklace" -> "项链";
            case "belt" -> "腰带";
            case "charm" -> "护符";
            case "body" -> "胸饰";
            case "head" -> "头饰";
            case "hands" -> "手部";
            case "feet" -> "足部";
            case "back" -> "背饰";
            default -> id;
        };
    }
}
