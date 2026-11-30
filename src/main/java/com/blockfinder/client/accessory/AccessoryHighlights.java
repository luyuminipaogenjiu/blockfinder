package com.blockfinder.client.accessory;

import com.blockfinder.BlockFinder;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Green frames + ghost icons over Curios slots that should change. The draw list is cached and
 * rebuilt only when the screen, page, plan or equipped set changes; steady-state rendering does no
 * planning or reflection.
 */
public final class AccessoryHighlights {

    private record Highlight(int x, int y, ItemStack ghost) {
    }

    private static final Map<String, ItemStack> BEST = new LinkedHashMap<>();

    private static int version;
    private static long lastAutoRefresh;
    private static String lastSignature = "";

    private static Object cachedScreen;
    private static int cachedPage = Integer.MIN_VALUE;
    private static int cachedVersion = -1;
    private static String cachedWornKey = "";
    private static long cachedWornAt;
    private static List<Highlight> cachedHighlights = List.of();
    private static final Map<Integer, List<Slot>> pageCache = new HashMap<>();

    private AccessoryHighlights() {
    }

    public static void update(AccessoryOptimizer.Plan plan) {
        BEST.clear();
        if (plan != null) {
            for (AccessoryOptimizer.SlotRow row : plan.rows()) {
                if (row.best().isEmpty()) {
                    continue;
                }
                if (!row.current().isEmpty() && ItemStack.isSameItem(row.current(), row.best())) {
                    continue;
                }
                BEST.put(row.id() + "#" + row.index(), row.best().copy());
            }
        }
        version++;
        cachedVersion = -1;
    }

    public static int size() {
        return BEST.size();
    }

    public static void invalidate() {
        cachedVersion = -1;
        cachedScreen = null;
        cachedPage = Integer.MIN_VALUE;
        pageCache.clear();
        lastSignature = "";
    }

    /** Recompute the plan outside of rendering (screen opened / equipment changed). */
    public static void prepare(Minecraft minecraft) {
        if (!AccessoryOptimizer.available() || minecraft.player == null) {
            return;
        }
        Set<String> attributes = BlockFinder.CONFIG.accessoryAttributes.isEmpty()
                ? AccessoryOptimizer.allAttributeIds()
                : new LinkedHashSet<>(BlockFinder.CONFIG.accessoryAttributes);
        update(AccessoryOptimizer.plan(minecraft, 0, attributes,
                BlockFinder.CONFIG.accessoryPrimary, !BlockFinder.CONFIG.accessoryPlanCleared));
    }

    /** Recomputes when equipped Curios change; cheap signature check, no rendering work. */
    public static void tickRefresh(Minecraft minecraft) {
        if (!AccessoryOptimizer.available() || minecraft.player == null) {
            return;
        }
        if (minecraft.screen instanceof com.blockfinder.client.gui.AccessoryScreen) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastAutoRefresh < 1000L) {
            return;
        }
        lastAutoRefresh = now;
        String current = wornSignature(minecraft);
        if (current.equals(lastSignature)) {
            return;
        }
        lastSignature = current;
        prepare(minecraft);
    }

    public static void render(GuiGraphics graphics, Screen screen) {
        if (!BlockFinder.CONFIG.accessoryHighlightCurios) {
            return;
        }
        if (!(screen instanceof AbstractContainerScreen<?> menu)) {
            return;
        }
        int page = pageOf(menu);
        if (screen != cachedScreen) {
            cachedScreen = screen;
            cachedPage = Integer.MIN_VALUE;
            pageCache.clear();
        }
        String wornKey = wornSignature(Minecraft.getInstance());
        long now = System.currentTimeMillis();
        if (!wornKey.equals(cachedWornKey) || now - cachedWornAt > 1000L) {
            cachedWornKey = wornKey;
            cachedWornAt = now;
            cachedVersion = -1;
        }
        if (page != cachedPage || version != cachedVersion) {
            cachedPage = page;
            cachedVersion = version;
            cachedHighlights = build(menu, page);
        }
        if (cachedHighlights.isEmpty()) {
            return;
        }
        int guiLeft = guiLeft(screen);
        int guiTop = guiTop(screen);
        for (Highlight highlight : cachedHighlights) {
            int x = guiLeft + highlight.x();
            int y = guiTop + highlight.y();
            graphics.fill(x - 1, y - 1, x + 17, y + 17, 0x3333FF99);
            graphics.fill(x - 1, y - 1, x + 17, y, 0xFF33FF99);
            graphics.fill(x - 1, y + 16, x + 17, y + 17, 0xFF33FF99);
            graphics.fill(x - 1, y - 1, x, y + 17, 0xFF33FF99);
            graphics.fill(x + 16, y - 1, x + 17, y + 17, 0xFF33FF99);
        }
        boolean ghosts = false;
        for (Highlight highlight : cachedHighlights) {
            if (!highlight.ghost().isEmpty()) {
                ghosts = true;
                break;
            }
        }
        if (!ghosts) {
            return;
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 0.45F);
        try {
            for (Highlight highlight : cachedHighlights) {
                if (highlight.ghost().isEmpty()) {
                    continue;
                }
                int x = guiLeft + highlight.x();
                int y = guiTop + highlight.y();
                try {
                    graphics.renderItem(highlight.ghost(), x, y);
                } catch (Throwable ignored) {
                }
            }
        } finally {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static List<Highlight> build(AbstractContainerScreen<?> screen, int page) {
        List<Highlight> list = new ArrayList<>();
        List<Slot> slots = pageCache.computeIfAbsent(page, p -> slotsForPage(screen, p));
        Set<String> worn = AccessoryOptimizer.available() && Minecraft.getInstance().player != null
                ? AccessoryOptimizer.equippedIds(Minecraft.getInstance().player) : Set.of();
        Set<String> used = new HashSet<>();
        for (Slot slot : slots) {
            String id = invokeString(slot, "getIdentifier");
            int index = invokeInt(slot, "getSlotIndex");
            if (id == null || index < 0) {
                continue;
            }
            String key = id + "#" + index;
            ItemStack best = BEST.get(key);
            String matchedKey = key;
            if (best == null) {
                for (Map.Entry<String, ItemStack> entry : BEST.entrySet()) {
                    if (entry.getKey().startsWith(id + "#") && !used.contains(entry.getKey())) {
                        best = entry.getValue();
                        matchedKey = entry.getKey();
                        break;
                    }
                }
            }
            if (best == null || best.isEmpty()) {
                continue;
            }
            if (!slot.getItem().isEmpty() && ItemStack.isSameItem(slot.getItem(), best)) {
                continue;
            }
            if (worn.contains(AccessoryOptimizer.itemId(best))) {
                continue;
            }
            used.add(matchedKey);
            boolean empty = slot.getItem().isEmpty();
            list.add(new Highlight(slot.x, slot.y, empty ? best.copy() : ItemStack.EMPTY));
        }
        return list;
    }

    private static List<Slot> slotsForPage(AbstractContainerScreen<?> screen, int page) {
        List<Slot> slots = new ArrayList<>();
        for (Slot slot : screen.getMenu().slots) {
            if (slot.getClass().getName().endsWith("CurioSlot")) {
                slots.add(slot);
            }
        }
        if (!slots.isEmpty()) {
            return slots;
        }
        Object menu = screen.getMenu();
        if (!menu.getClass().getName().contains("CuriosContainerV2")) {
            return slots;
        }
        try {
            Field field = menu.getClass().getDeclaredField("proxySlots");
            field.setAccessible(true);
            Object value = field.get(menu);
            if (!(value instanceof List<?> proxies)) {
                return slots;
            }
            for (Object proxy : proxies) {
                Method pageMethod = proxy.getClass().getMethod("page");
                Method slotMethod = proxy.getClass().getMethod("slot");
                if ((int) pageMethod.invoke(proxy) != page) {
                    continue;
                }
                Object slot = slotMethod.invoke(proxy);
                if (slot instanceof Slot s && s.getClass().getName().endsWith("CurioSlot")) {
                    slots.add(s);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return slots;
    }

    private static String wornSignature(Minecraft minecraft) {
        if (!AccessoryOptimizer.available() || minecraft.player == null) {
            return "";
        }
        StringBuilder signature = new StringBuilder();
        for (AccessoryOptimizer.Equipped equipped : AccessoryOptimizer.equipped(minecraft.player)) {
            signature.append(AccessoryOptimizer.itemId(equipped.stack()))
                    .append("#").append(equipped.id()).append("#").append(equipped.index()).append(";");
        }
        return signature.toString();
    }

    private static int pageOf(AbstractContainerScreen<?> screen) {
        Object menu = screen.getMenu();
        return menu.getClass().getName().contains("CuriosContainerV2") ? fieldInt(menu, "currentPage") : 0;
    }

    private static int fieldInt(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.getInt(target);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }

    private static int guiLeft(Screen screen) {
        int value = field(screen, "leftPos");
        return value != Integer.MIN_VALUE ? value : ((AbstractContainerScreen<?>) screen).getGuiLeft();
    }

    private static int guiTop(Screen screen) {
        int value = field(screen, "topPos");
        return value != Integer.MIN_VALUE ? value : ((AbstractContainerScreen<?>) screen).getGuiTop();
    }

    private static int field(Screen screen, String name) {
        try {
            Field field = AbstractContainerScreen.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.getInt(screen);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Integer.MIN_VALUE;
        }
    }

    private static String invokeString(Slot slot, String method) {
        try {
            Method m = slot.getClass().getMethod(method);
            Object value = m.invoke(slot);
            return value instanceof String s ? s : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static int invokeInt(Slot slot, String method) {
        try {
            Method m = slot.getClass().getMethod(method);
            Object value = m.invoke(slot);
            return value instanceof Integer i ? i : -1;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
    }
}
