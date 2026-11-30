package com.blockfinder.client;

import com.blockfinder.util.Tr;

import com.blockfinder.BlockFinder;
import com.blockfinder.BlockFinderConfig;
import com.blockfinder.client.accessory.AccessoryHighlights;
import com.blockfinder.client.accessory.SnapshotExport;
import com.blockfinder.client.accessory.SnapshotStore;
import com.blockfinder.client.gui.AccessoryScreen;
import com.blockfinder.client.gui.FinderScreen;
import com.blockfinder.search.EntitySearchManager;
import com.blockfinder.search.Pinyin;
import com.blockfinder.search.SearchManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderBlockScreenEffectEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/** Per-frame / per-tick glue: key handling, scanning and the HUD readout. */
@Mod.EventBusSubscriber(modid = BlockFinder.MODID, value = Dist.CLIENT)
public final class ClientEvents {

    private static boolean targetsApplied;
    private static boolean pinyinWarmed;
    private static boolean highlightsVisible = true;
    private static long lastSnapshotCapture;
    /** Size of the HUD text as last drawn, so the layout screen clamps against the real box. */
    private static int lastHudWidth;
    private static int lastHudHeight;
    private static String lastDimension = "";

    private ClientEvents() {
    }

    /** /blockfinder export：把实时快照导出给外部程序（loadout analyzer）。 */
    @SubscribeEvent
    public static void onRegisterClientCommands(
            net.minecraftforge.client.event.RegisterClientCommandsEvent event) {
        event.getDispatcher().register(
                net.minecraft.commands.Commands.literal("blockfinder")
                        .then(net.minecraft.commands.Commands.literal("export").executes(ctx -> {
                            Minecraft mc = Minecraft.getInstance();
                            String message = SnapshotExport.run(mc.player);
                            ctx.getSource().sendSuccess(() -> Component.literal(message), false);
                            return 1;
                        }))
                        .then(net.minecraft.commands.Commands.literal("snapinfo").executes(ctx -> {
                            String message = "[BlockFinder] " + SnapshotExport.summary();
                            ctx.getSource().sendSuccess(() -> Component.literal(message), false);
                            return 1;
                        })));
    }

    /** Toggled with the second key bind (default J). */
    public static boolean areHighlightsVisible() {
        return highlightsVisible;
    }

    /** Adds the block or entity under the crosshair to the matching list (default key: K). */
    /** Rotates the camera towards the tracked entity (default key: O). */
    /**
     * Turns towards the tracked entity once per frame instead of once per tick: a 20 Hz rotation is
     * visibly steppy at 60+ FPS, which made the old smoothing feel worse than the hard snap.
     */
    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (!BlockFinder.CONFIG.snapToTracked || minecraft.player == null || minecraft.screen != null) {
            lastFrameNanos = 0L;
            return;
        }
        boolean lookActive = BlockFinder.CONFIG.trackToggle ? trackLocked : KeyBinds.LOOK_AT_TRACKED.isDown();
        if (!lookActive) {
            lastFrameNanos = 0L;
            return;
        }
        net.minecraft.world.phys.Vec3 target = EntityTracker.INSTANCE.getPosition();
        if (target == null) {
            return;
        }
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.016F : (now - lastFrameNanos) / 1.0e9F;
        lastFrameNanos = now;
        dt = net.minecraft.util.Mth.clamp(dt, 0.002F, 0.1F);

        net.minecraft.world.phys.Vec3 eye = minecraft.player.getEyePosition();
        // Aim at the entity's eyes (interpolated) instead of the feet: the old target sat at the
        // bottom of the hitbox, so the camera ended up looking at the ground.
        EntityTracker tracker = EntityTracker.INSTANCE;
        if (!tracker.isWaypoint() && tracker.entityId() >= 0 && minecraft.level != null) {
            net.minecraft.world.entity.Entity entity = minecraft.level.getEntity(tracker.entityId());
            if (entity != null) {
                target = entity.getEyePosition(event.renderTickTime);
            }
        }
        double dx = target.x - eye.x;
        double dy = target.y - eye.y;
        double dz = target.z - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float targetYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float targetPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.max(0.001, horizontal)));

        float alpha = 1.0F - (float) Math.exp(-18.0F * dt);
        float yawDelta = net.minecraft.util.Mth.wrapDegrees(targetYaw - minecraft.player.getYRot());
        float pitchDelta = targetPitch - minecraft.player.getXRot();
        // Cap the angular speed so a target behind the player does not whip the camera around.
        float yawStep = net.minecraft.util.Mth.clamp(yawDelta * alpha, -420.0F * dt, 420.0F * dt);
        float pitchStep = net.minecraft.util.Mth.clamp(pitchDelta * alpha, -320.0F * dt, 320.0F * dt);
        minecraft.player.setYRot(minecraft.player.getYRot() + yawStep);
        minecraft.player.setXRot(minecraft.player.getXRot() + pitchStep);
        // Keep the interpolation origin in step, otherwise the camera lags a frame behind the input.
        minecraft.player.yRotO += yawStep;
        minecraft.player.xRotO += pitchStep;
    }

    private static long lastFrameNanos;
    private static long lastNoTrackAlert;
    /** Pings once when the player walks up to the current nearest highlight. */
    /** Nearest living mob, ignoring items, XP orbs, projectiles and armour stands. */
    private static net.minecraft.world.entity.Entity findNearestMob(Minecraft minecraft) {
        if (minecraft.level == null || minecraft.player == null) {
            return null;
        }
        net.minecraft.world.entity.Entity best = null;
        double bestSq = Double.MAX_VALUE;
        for (net.minecraft.world.entity.Entity entity : minecraft.level.entitiesForRendering()) {
            if (entity == minecraft.player || !(entity instanceof net.minecraft.world.entity.LivingEntity living)
                    || !living.isAlive() || entity.isRemoved()) {
                continue;
            }
            if (entity instanceof net.minecraft.world.entity.decoration.ArmorStand) {
                continue;
            }
            if (!BlockFinder.CONFIG.trackPlayers && entity instanceof net.minecraft.world.entity.player.Player) {
                continue;
            }
            double distance = entity.distanceToSqr(minecraft.player);
            if (distance < bestSq) {
                bestSq = distance;
                best = entity;
            }
        }
        return best;
    }
    /** Position of the small row-swap button for backpack row 0..2, or null when unavailable. */
    private static int[] rowSwapButton(net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> screen,
                                       int row) {
        int index = 9 + row * 9;
        if (index >= screen.getMenu().slots.size()) {
            return null;
        }
        net.minecraft.world.inventory.Slot slot = screen.getMenu().slots.get(index);
        // getGuiLeft/getGuiTop already include the recipe-book offset, so the buttons stay aligned.
        int left = screen.getGuiLeft();
        int top = screen.getGuiTop();
        int x = BlockFinder.CONFIG.inventorySwapLeft
                ? Math.max(2, left - 14)
                : Math.min(left + screen.getXSize() + 2, screen.width - 14);
        return new int[]{x, top + slot.y + 3};
    }

    /** Draws the row-swap buttons on the inventory screen. */
    /** Green frames and ghost icons over Curios slots that need a change. */
    @SubscribeEvent
    public static void onCuriosHighlight(ScreenEvent.Render.Post event) {
        AccessoryHighlights.render(event.getGuiGraphics(), event.getScreen());
    }

    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Post event) {
        if (!BlockFinder.CONFIG.inventorySwapButtons
                || !(event.getScreen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen screen)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        for (int row = 0; row < 3; row++) {
            int[] pos = rowSwapButton(screen, row);
            if (pos == null) {
                continue;
            }
            boolean hovered = event.getMouseX() >= pos[0] && event.getMouseX() < pos[0] + 12
                    && event.getMouseY() >= pos[1] && event.getMouseY() < pos[1] + 12;
            event.getGuiGraphics().fill(pos[0], pos[1], pos[0] + 12, pos[1] + 12,
                    hovered ? 0xFF3A6B4A : 0xCC2A2A2A);
            event.getGuiGraphics().drawCenteredString(minecraft.font, "↕", pos[0] + 6, pos[1] + 2,
                    hovered ? 0xFFFFFFFF : 0xFFB0B0B0);
            if (hovered) {
                event.getGuiGraphics().renderTooltip(minecraft.font,
                        net.minecraft.network.chat.Component.literal(Tr.get("与快捷栏整行对调")), event.getMouseX(), event.getMouseY());
            }
        }
    }

    /** Swaps the clicked backpack row with the hotbar row (nine vanilla slot-swap clicks). */
    @SubscribeEvent
    public static void onScreenMouse(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != 0 || !BlockFinder.CONFIG.inventorySwapButtons
                || !(event.getScreen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen screen)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.gameMode == null) {
            return;
        }
        for (int row = 0; row < 3; row++) {
            int[] pos = rowSwapButton(screen, row);
            if (pos == null) {
                continue;
            }
            if (event.getMouseX() >= pos[0] && event.getMouseX() < pos[0] + 12
                    && event.getMouseY() >= pos[1] && event.getMouseY() < pos[1] + 12) {
                for (int col = 0; col < 9; col++) {
                    int slotIndex = 9 + row * 9 + col;
                    minecraft.gameMode.handleInventoryMouseClick(screen.getMenu().containerId, slotIndex, col,
                            net.minecraft.world.inventory.ClickType.SWAP, minecraft.player);
                }
                event.setCanceled(true);
                return;
            }
        }
    }
    private static void checkArrival(Minecraft minecraft) {
        if (!BlockFinder.CONFIG.arrivalAlerts || minecraft.player == null || minecraft.level == null) {
            return;
        }
        var hits = SearchManager.INSTANCE.getHighlights();
        if (hits.isEmpty()) {
            lastArrivalPos = null;
            arrivalDone = false;
            return;
        }
        BlockPos pos = hits.get(0).pos();
        if (lastArrivalPos == null || !lastArrivalPos.equals(pos)) {
            lastArrivalPos = pos;
            arrivalDone = false;
        }
        if (arrivalDone) {
            return;
        }
        double dx = pos.getX() + 0.5 - minecraft.player.getX();
        double dy = pos.getY() + 0.5 - minecraft.player.getY();
        double dz = pos.getZ() + 0.5 - minecraft.player.getZ();
        if (dx * dx + dy * dy + dz * dz > 9.0) {
            return;
        }
        arrivalDone = true;
        net.minecraft.world.level.block.state.BlockState state = minecraft.level.getBlockState(pos);
        if (state.isAir()) {
            return;
        }
        String name = state.getBlock().getName().getString();
        Alerts.pushQuiet(Tr.get("到达：") + name);
        minecraft.player.playNotifySound(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING.value(),
                net.minecraft.sounds.SoundSource.PLAYERS, 0.35F, 1.6F);
    }
    private static boolean trackLocked;
    private static int defenseTicker;
    private static int goneTicker;
    private static boolean suppressAutoTrack;
    private static long lastNoMobAlert;
    private static BlockPos lastArrivalPos;
    private static boolean arrivalDone;

    private static void lookAtTracked(Minecraft minecraft) {
        if (!BlockFinder.CONFIG.snapToTracked || minecraft.player == null) {
            return;
        }
        net.minecraft.world.phys.Vec3 target = EntityTracker.INSTANCE.getPosition();
        if (target == null) {
            long now = System.currentTimeMillis();
            if (now - lastNoTrackAlert > 2000L) {
                lastNoTrackAlert = now;
                Alerts.pushQuiet(Tr.get("没有正在追踪的实体"));
            }
            return;
        }
        // The actual turning happens per frame in onRenderFrame(); this only keeps the warning.
    }

    private static MerchantScreen lastTradeScreen;

    /** Keeps the trade list of the last opened villager, including locked offers. */
    private static void captureTrades(Minecraft minecraft) {
        if (minecraft.screen instanceof MerchantScreen screen) {
            // Re-read every tick: the offers packet can arrive after the screen is opened.
            lastTradeScreen = screen;
            TradeCache.updateOffers(screen.getMenu().getOffers(), screen.getMenu().getTraderLevel());
        } else {
            lastTradeScreen = null;
        }
    }

    /** Remembers which villager the offers belong to, so the trade screen can point at it. */
    @SubscribeEvent
    public static void onEntityInteract(
            net.minecraftforge.event.entity.player.PlayerInteractEvent.EntityInteract event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        if (event.getTarget() instanceof net.minecraft.world.entity.npc.AbstractVillager villager) {
            TradeCache.setVillager(villager);
        }
    }

    /** The loot key must work while a container screen has focus, so read raw key events. */
    @SubscribeEvent
    public static void onKeyInput(net.minecraftforge.client.event.InputEvent.Key event) {
        if (event.getAction() != org.lwjgl.glfw.GLFW.GLFW_PRESS) {
            return;
        }
        if (event.getKey() == KeyBinds.AUTO_LOOT.getKey().getValue()) {
            AutoLoot.trigger();
        }
    }

    /** Free vision helpers: no Darkness tint, and no fire overlay covering the screen. */
    @SubscribeEvent
    public static void onBlockScreenEffect(RenderBlockScreenEffectEvent event) {
        if (BlockFinder.CONFIG.hideFireOverlay
                && event.getOverlayType() == RenderBlockScreenEffectEvent.OverlayType.FIRE) {
            event.setCanceled(true);
        }
    }
    /** Marks the edited chunk so the highlight updates without a full rescan. */
    @SubscribeEvent
    public static void onLeftClickBlock(
            net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock event) {
        if (event.getLevel().isClientSide()) {
            SearchManager.INSTANCE.markChunkDirty(new net.minecraft.world.level.ChunkPos(event.getPos()));
        }
    }

    @SubscribeEvent
    public static void onRightClickBlockMark(
            net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide()) {
            SearchManager.INSTANCE.markChunkDirty(new net.minecraft.world.level.ChunkPos(event.getPos()));
        }
    }
    /** Remembers Lootr containers the player opens, so navigation can skip them. */
    @SubscribeEvent
    public static void onRightClickBlock(
            net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (!BlockFinder.CONFIG.skipOpenedLootr) {
            return;
        }
        if (!event.getLevel().isClientSide()) {
            return;
        }
        var level = event.getLevel();
        // Sneak + block in hand places a block instead of opening the container.
        var player = event.getEntity();
        if (player != null && player.isSecondaryUseActive()
                && (player.getMainHandItem().getItem() instanceof net.minecraft.world.item.BlockItem
                || player.getOffhandItem().getItem() instanceof net.minecraft.world.item.BlockItem)) {
            return;
        }
        if (LootrCompat.isLootr(level, event.getPos(), level.getBlockState(event.getPos()))) {
            LootrCompat.markOpened(level, event.getPos());
        }
    }
    private static void quickAddLookingAt(Minecraft minecraft) {
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        net.minecraft.world.phys.HitResult hit = minecraft.hitResult;
        String id = null;
        boolean blocks = false;
        if (hit instanceof net.minecraft.world.phys.BlockHitResult blockHit) {
            net.minecraft.world.level.block.state.BlockState state = minecraft.level.getBlockState(blockHit.getBlockPos());
            if (!state.isAir()) {
                id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                blocks = true;
            }
        } else if (hit instanceof net.minecraft.world.phys.EntityHitResult entityHit) {
            id = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                    .getKey(entityHit.getEntity().getType()).toString();
        }
        if (id == null || id.isEmpty()) {
            Alerts.pushQuiet(Tr.get("准星没有对准方块或生物"));
            return;
        }
        List<BlockFinderConfig.TargetEntry> list = blocks ? BlockFinder.CONFIG.blocks : BlockFinder.CONFIG.entities;
        for (BlockFinderConfig.TargetEntry entry : list) {
            if (entry.id.equalsIgnoreCase(id)) {
                Alerts.pushQuiet(Tr.get("列表里已经有了：") + id);
                return;
            }
        }
        (blocks ? BlockFinder.CONFIG.blocks : BlockFinder.CONFIG.entities)
                .add(new BlockFinderConfig.TargetEntry(id));
        BlockFinder.CONFIG.save();
        reloadTargets();
        Alerts.pushQuiet((blocks ? Tr.get("已加入方块列表：") : Tr.get("已加入生物列表：")) + id);
    }
    /** Re-parses the enabled targets and restarts the searches. Safe to call from the GUI. */
    public static void reloadTargets() {
        SearchManager.INSTANCE.apply(BlockFinder.CONFIG.blocks);
        EntitySearchManager.INSTANCE.apply(BlockFinder.CONFIG.entities);
        targetsApplied = true;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        while (KeyBinds.OPEN_SCREEN.consumeClick()) {
            if (minecraft.screen == null && minecraft.player != null) {
                minecraft.setScreen(new com.blockfinder.client.gui.HubScreen(null));
            }
        }

        if (minecraft.level == null) {
            targetsApplied = false;
        } else {
            if (!targetsApplied) {
                reloadTargets();
            }
            if (!pinyinWarmed) {
                pinyinWarmed = true;
                Pinyin.warmUp();
            }
        }

        while (KeyBinds.TOGGLE_HIGHLIGHTS.consumeClick()) {
            highlightsVisible = !highlightsVisible;
        }
        while (KeyBinds.QUICK_ADD.consumeClick()) {
            quickAddLookingAt(minecraft);
        }
        while (KeyBinds.LOOK_AT_TRACKED.consumeClick()) {
            // One key: look at the current target, or acquire the nearest living mob when idle.
            if (!EntityTracker.INSTANCE.isActive()) {
                acquireNearest(minecraft);
            }
            if (BlockFinder.CONFIG.trackToggle) {
                trackLocked = !trackLocked && EntityTracker.INSTANCE.isActive();
            }
        }
        if (!EntityTracker.INSTANCE.isActive() && !(BlockFinder.CONFIG.trackDefense && trackLocked)) {
            trackLocked = false;
        }
        boolean lookActive = BlockFinder.CONFIG.trackToggle ? trackLocked : KeyBinds.LOOK_AT_TRACKED.isDown();
        if (BlockFinder.CONFIG.snapToTracked && lookActive) {
            lookAtTracked(minecraft);
        }
        while (KeyBinds.TOGGLE_TRACK_MODE.consumeClick()) {
            BlockFinder.CONFIG.trackToggle = !BlockFinder.CONFIG.trackToggle;
            BlockFinder.CONFIG.save();
            Alerts.pushQuiet(Tr.get("追踪模式：") + (BlockFinder.CONFIG.trackToggle ? Tr.get("锁定") : Tr.get("长按")));
        }
        while (KeyBinds.STOP_TRACK.consumeClick()) {
            trackLocked = false;
            suppressAutoTrack = KeyBinds.LOOK_AT_TRACKED.isDown();
            EntityTracker.INSTANCE.clear();
            Alerts.pushQuiet(Tr.get("已取消追踪"));
        }
        while (KeyBinds.REFRESH_RENDER.consumeClick()) {
            reloadTargets();
            Alerts.pushQuiet(Tr.get("已刷新渲染与扫描"));
        }
        if (minecraft.level != null) {
            String dimension = minecraft.level.dimension().location().toString();
            if (!dimension.equals(lastDimension)) {
                lastDimension = dimension;
                reloadTargets();
            }
        }
        AutoLoot.tick(minecraft);
        if (BlockFinder.CONFIG.clearDarkness && minecraft.player != null
                && minecraft.player.hasEffect(MobEffects.DARKNESS)) {
            minecraft.player.removeEffect(MobEffects.DARKNESS);
        }
        if (minecraft.player != null && minecraft.level != null
                && minecraft.level.getGameTime() % 40L == 0L
                && System.currentTimeMillis() - lastSnapshotCapture > 2000L) {
            lastSnapshotCapture = System.currentTimeMillis();
            SnapshotStore.Result own = SnapshotStore.captureInventory(minecraft.player);
            if (own.added() > 0) {
                Alerts.pushQuiet(Tr.get("自动抓取：新增 ") + own.added() + Tr.get(" 个，共 ")
                        + own.total() + Tr.get(" 个"));
            }
            if (minecraft.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> container) {
                SnapshotStore.capture(container);
            }
        }
        while (KeyBinds.OPEN_ACCESSORY.consumeClick()) {
            if (minecraft.screen == null) {
                minecraft.setScreen(new AccessoryScreen(null));
            }
        }
        while (KeyBinds.OPEN_STAR_MAP.consumeClick()) {
            if (minecraft.screen == null) {
                minecraft.setScreen(new com.blockfinder.client.starmap.StarMapScreen(null));
            }
        }
        AccessoryHighlights.tickRefresh(minecraft);
        captureTrades(minecraft);
        TradeCache.tick();
        if (minecraft.level != null && minecraft.player != null && minecraft.level.getGameTime() % 40L == 0L) {
            BiomeTracker.track(minecraft.level, minecraft.player.blockPosition());
        }
        BiomeTracker.tick();
        StructureTracker.tick();
        WaypointStore.tick();
        if (Alerts.consumeSound() && minecraft.player != null && minecraft.level != null) {
            minecraft.level.playLocalSound(minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ(),
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.9F, 1.5F, false);
        }
        LootrCompat.tick();
        SearchManager.INSTANCE.tick(minecraft);
        checkArrival(minecraft);
        EntitySearchManager.INSTANCE.tick(minecraft);
        EntityTracker.INSTANCE.tick(minecraft);
        tickTracking(minecraft);
    }

    /**
     * Hunt mode keeps one fixed target and stops when it dies; defense mode re-locks the nearest
     * living mob whenever the current one dies, unloads or runs too far away.
     */
    private static void tickTracking(Minecraft minecraft) {
        EntityTracker tracker = EntityTracker.INSTANCE;
        boolean engaged = BlockFinder.CONFIG.trackToggle ? trackLocked : KeyBinds.LOOK_AT_TRACKED.isDown();
        if (suppressAutoTrack && !KeyBinds.LOOK_AT_TRACKED.isDown()) {
            suppressAutoTrack = false;
        }
        if (tracker.isWaypoint()) {
            return;
        }
        if (!tracker.isActive()) {
            // Keep hunting while the key/lock is engaged, even after the tracker gave up.
            if (engaged && BlockFinder.CONFIG.trackDefense && !suppressAutoTrack && ++goneTicker % 5 == 0) {
                acquireNearest(minecraft);
            }
            return;
        }
        net.minecraft.world.entity.Entity entity = minecraft.level == null
                ? null : minecraft.level.getEntity(tracker.entityId());
        // Only a dead/removed entity counts as lost; tracking used to give up past 96 blocks, which
        // made far entities picked from the instance list impossible to keep pinned.
        boolean gone = entity == null || !entity.isAlive() || entity.isRemoved();
        if (!gone) {
            // Defense mode keeps the *nearest* enemy: switch when another mob is clearly closer.
            if (BlockFinder.CONFIG.trackDefense && !tracker.isManual() && minecraft.player != null
                    && ++defenseTicker % 20 == 0) {
                net.minecraft.world.entity.Entity nearest = findNearestMob(minecraft);
                if (nearest != null && nearest != entity) {
                    double current = entity.distanceToSqr(minecraft.player);
                    double candidate = nearest.distanceToSqr(minecraft.player);
                    if (candidate < current * 0.75) {
                        tracker.trackAuto(nearest);
                    }
                }
            }
            return;
        }
        if (BlockFinder.CONFIG.trackDefense) {
            if (!engaged || suppressAutoTrack) {
                tracker.clear();
                return;
            }
            // Re-acquiring walks every loaded entity, so only retry a few times per second.
            if (++goneTicker % 5 == 0) {
                acquireNearest(minecraft);
            }
        } else {
            tracker.clear();
            trackLocked = false;
        }
    }

    /** Locks the nearest living mob; never items, XP orbs, projectiles or armour stands. */
    private static void acquireNearest(Minecraft minecraft) {
        net.minecraft.world.entity.Entity nearest = findNearestMob(minecraft);
        if (nearest == null) {
            long now = System.currentTimeMillis();
            if (now - lastNoMobAlert > 3000L) {
                lastNoMobAlert = now;
                Alerts.pushQuiet(Tr.get("附近没有可追踪的生物"));
            }
        } else {
            EntityTracker.INSTANCE.trackAuto(nearest);
        }
    }

    /** Width of the HUD text in GUI pixels, or 0 before it ever rendered. */
    public static int hudTextWidth() {
        return lastHudWidth;
    }

    public static int hudTextHeight() {
        return lastHudHeight;
    }

    private record Line(String text, int color) {
    }

    /** Hover any item: append the best matching line from locally installed guide books. */
    @SubscribeEvent
    public static void onItemTooltip(net.minecraftforge.event.entity.player.ItemTooltipEvent event) {
        if (!BlockFinder.CONFIG.guideHoverTips) {
            return;
        }
        String snippet = com.blockfinder.guide.GuideIndex.snippet(event.getItemStack());
        if (snippet != null && !snippet.isBlank()) {
            event.getToolTip().add(net.minecraft.network.chat.Component.literal("『手册』" + snippet)
                    .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
            return;
        }
        var hint = com.blockfinder.guide.ItemHints.hint(event.getItemStack());
        if (hint == null || hint.text() == null || hint.text().isBlank()) {
            return;
        }
        boolean allowed = switch (hint.kind()) {
            case "获取" -> BlockFinder.CONFIG.guideHintRecipe;
            case "进度" -> BlockFinder.CONFIG.guideHintAdvancement;
            case "模组" -> BlockFinder.CONFIG.guideHintMod;
            default -> false;
        };
        if (!allowed) {
            return;
        }
        String text = com.blockfinder.guide.GuideText.shorten(hint.text(),
                Math.max(40, BlockFinder.CONFIG.guideHoverMaxChars));
        var color = hint.completed() ? net.minecraft.ChatFormatting.GREEN
                : net.minecraft.ChatFormatting.GRAY;
        event.getToolTip().add(net.minecraft.network.chat.Component.literal(
                        "『" + hint.kind() + "』" + text)
                .withStyle(color));
    }

    @SubscribeEvent
    public static void onJoinWorld(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingIn event) {
        com.blockfinder.guide.GuideIndex.invalidate();
        com.blockfinder.guide.ItemHints.clearCache();
    }

    @SubscribeEvent
    public static void onRegisterClientReload(
            net.minecraftforge.client.event.RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new net.minecraft.server.packs.resources.SimplePreparableReloadListener<Void>() {
            @Override
            protected Void prepare(net.minecraft.server.packs.resources.ResourceManager manager,
                                   net.minecraft.util.profiling.ProfilerFiller profiler) {
                return null;
            }

            @Override
            protected void apply(Void value,
                                 net.minecraft.server.packs.resources.ResourceManager manager,
                                 net.minecraft.util.profiling.ProfilerFiller profiler) {
                com.blockfinder.guide.GuideIndex.invalidate();
                com.blockfinder.guide.ItemHints.clearCache();
            }
        });
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!BlockFinder.CONFIG.showHud) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen != null || minecraft.player == null || minecraft.level == null) {
            return;
        }
        SearchManager blocks = SearchManager.INSTANCE;
        EntitySearchManager entities = EntitySearchManager.INSTANCE;
        boolean hasSearch = blocks.hasTargets() || entities.hasTargets();
        boolean searching = BlockFinder.CONFIG.trackDefense && !EntityTracker.INSTANCE.isActive()
                && !suppressAutoTrack
                && (BlockFinder.CONFIG.trackToggle ? trackLocked : KeyBinds.LOOK_AT_TRACKED.isDown());
        boolean hasTracking = EntityTracker.INSTANCE.isActive() || EntityTracker.INSTANCE.isRecentlyLost()
                || searching;
        if (!hasSearch && !hasTracking) {
            return;
        }

        List<Line> lines = new ArrayList<>();
        String alert = Alerts.message();
        if (alert != null) {
            boolean bright = (Alerts.remaining() / 250L) % 2 == 0;
            lines.add(new Line(alert, bright ? 0xFFFFD24A : 0xFFFFFFFF));
        }
        if (hasSearch) {
            if (blocks.getTotalFound() + entities.getTotalFound() > 0 || blocks.isScanning()) {
                StringBuilder stats = new StringBuilder(Tr.get("方块搜索器"));
                if (blocks.hasTargets()) {
                    stats.append(Tr.get("  方块×")).append(blocks.getTotalFound());
                }
                if (entities.hasTargets()) {
                    stats.append(Tr.get("  实体×")).append(entities.getTotalFound());
                }
                if (blocks.isScanning()) {
                    stats.append(Tr.get("  [扫描 ")).append(blocks.getProgressPercent()).append("%]");
                }
                if (blocks.getSkippedOpened() > 0) {
                    stats.append(Tr.get("  已开箱×")).append(blocks.getSkippedOpened());
                }
                lines.add(new Line(stats.toString(), 0xFFFFEE88));
            }
            String navigation = buildNavigation(minecraft);
            if (navigation != null) {
                lines.add(new Line(navigation, 0xFFFFC46B));
            }
        }
        String tracking = buildTracking(minecraft);
        if (tracking != null) {
            lines.add(new Line(tracking, 0xFF66E0FF));
        }
        if (lines.isEmpty()) {
            return;
        }

        GuiGraphics graphics = event.getGuiGraphics();
        int guiWidth = minecraft.getWindow().getGuiScaledWidth();
        int guiHeight = minecraft.getWindow().getGuiScaledHeight();
        int width = 0;
        for (Line line : lines) {
            width = Math.max(width, minecraft.font.width(line.text()));
        }
        int corner = BlockFinder.CONFIG.hudCorner;
        float scale = Mth.clamp(BlockFinder.CONFIG.hudScale, 0.5F, 2.0F);
        lastHudWidth = width;
        lastHudHeight = lines.size() * 12;
        int scaledWidth = (int) (width * scale);
        int scaledHeight = (int) (lines.size() * 12 * scale);
        int x = (corner % 2 == 1) ? guiWidth - scaledWidth - 6 : 6;
        int y = (corner >= 2) ? guiHeight - scaledHeight - 8 : 6;
        x += BlockFinder.CONFIG.hudOffsetX;
        y += BlockFinder.CONFIG.hudOffsetY;
        x = Mth.clamp(x, 0, Math.max(0, guiWidth - scaledWidth));
        y = Mth.clamp(y, 0, Math.max(0, guiHeight - scaledHeight));
        graphics.pose().pushPose();
        graphics.pose().scale(scale, scale, 1.0F);
        if (BlockFinder.CONFIG.hudBackground) {
            graphics.fill((int) (x / scale) - 4, (int) (y / scale) - 4,
                    (int) ((x + scaledWidth) / scale) + 4, (int) ((y + scaledHeight) / scale) + 4, 0x88000000);
        }
        for (int i = 0; i < lines.size(); i++) {
            graphics.drawString(minecraft.font, lines.get(i).text(),
                    (int) (x / scale), (int) ((y + i * 12 * scale) / scale), lines.get(i).color(), true);
        }
        graphics.pose().popPose();
    }
    /** One-line navigation hint towards the closest target (a full route polyline was unreadable). */
    private static String buildNavigation(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null) {
            return null;
        }
        BlockPos blockPos = SearchManager.INSTANCE.getHighlights().isEmpty()
                ? null : SearchManager.INSTANCE.getHighlights().get(0).pos();
        EntitySearchManager.Hit entityHit = EntitySearchManager.INSTANCE.getHits().isEmpty()
                ? null : EntitySearchManager.INSTANCE.getHits().get(0);

        double best = Double.MAX_VALUE;
        String name = null;
        double tx = 0.0;
        double ty = 0.0;
        double tz = 0.0;

        if (blockPos != null) {
            tx = blockPos.getX() + 0.5;
            ty = blockPos.getY() + 0.5;
            tz = blockPos.getZ() + 0.5;
            best = minecraft.player.distanceToSqr(tx, ty, tz);
            name = minecraft.level.getBlockState(blockPos).getBlock().getName().getString();
        }
        if (entityHit != null) {
            AABB box = entityHit.box;
            double ex = (box.minX + box.maxX) / 2.0;
            double ey = (box.minY + box.maxY) / 2.0;
            double ez = (box.minZ + box.maxZ) / 2.0;
            double distanceSq = minecraft.player.distanceToSqr(ex, ey, ez);
            if (distanceSq < best) {
                best = distanceSq;
                name = entityHit.name;
                tx = ex;
                ty = ey;
                tz = ez;
            }
        }
        if (name == null) {
            return null;
        }

        double dx = tx - minecraft.player.getX();
        double dz = tz - minecraft.player.getZ();
        double dy = ty - minecraft.player.getY();
        double targetYaw = Math.toDegrees(Math.atan2(-dx, dz));
        double diff = Mth.wrapDegrees(targetYaw - minecraft.player.getYRot());
        String vertical = Math.abs(dy) > 6.0 ? (dy > 0.0 ? Tr.get("  上") : Tr.get("  下")) : "";
        return arrowFor(diff) + Tr.get(" 最近 ") + name + "  " + Math.round(Math.sqrt(best)) + "m" + vertical;
    }

    private static String buildTracking(Minecraft minecraft) {
        EntityTracker tracker = EntityTracker.INSTANCE;
        if (!tracker.isActive() && BlockFinder.CONFIG.trackDefense && !suppressAutoTrack) {
            boolean engaged = BlockFinder.CONFIG.trackToggle ? trackLocked : KeyBinds.LOOK_AT_TRACKED.isDown();
            if (engaged) {
                return Tr.get("◎ 追踪：搜索中…");
            }
        }
        if (tracker.isActive()) {
            var target = tracker.getPosition();
            if (target == null || minecraft.player == null) {
                return null;
            }
            if (tracker.isWaypoint() && minecraft.level != null
                    && !tracker.waypointDimension().equals(minecraft.level.dimension().location().toString())) {
                return Tr.get("◎ 路点 ") + tracker.getName() + Tr.get("（在 ") + tracker.waypointDimension() + "）";
            }
            double dx = target.x - minecraft.player.getX();
            double dz = target.z - minecraft.player.getZ();
            double dy = target.y - minecraft.player.getY();
            double targetYaw = Math.toDegrees(Math.atan2(-dx, dz));
            double diff = Mth.wrapDegrees(targetYaw - minecraft.player.getYRot());
            String vertical = Math.abs(dy) > 6.0 ? (dy > 0.0 ? Tr.get("  上") : Tr.get("  下")) : "";
            return Tr.get("◎ 追踪 ") + tracker.getName() + "  " + Math.round(tracker.getDistance()) + "m" + vertical
                    + "  " + arrowFor(diff)
                    + (tracker.isManual() ? Tr.get("（固定）")
                    : (trackLocked ? (BlockFinder.CONFIG.trackDefense
                    ? Tr.get("（锁定·防御）") : Tr.get("（锁定·追杀）")) : ""));
        }
        if (tracker.isRecentlyLost()) {
            return Tr.get("◎ 追踪目标已消失");
        }
        return null;
    }

    private static String arrowFor(double diff) {
        if (diff >= -22.5 && diff < 22.5) {
            return "↑";
        }
        if (diff >= 22.5 && diff < 67.5) {
            return "↗";
        }
        if (diff >= 67.5 && diff < 112.5) {
            return "→";
        }
        if (diff >= 112.5 && diff < 157.5) {
            return "↘";
        }
        if (diff >= 157.5) {
            return "↓";
        }
        if (diff >= -67.5) {
            return "↖";
        }
        if (diff >= -112.5) {
            return "←";
        }
        if (diff >= -157.5) {
            return "↙";
        }
        return "↓";
    }
}
