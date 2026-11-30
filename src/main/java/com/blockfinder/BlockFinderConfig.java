package com.blockfinder;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Plain JSON config stored in {@code config/blockfinder.json}.
 *
 * <p>Holds the target lists (blocks and entities) plus everything the renders read every
 * frame. The GUI mutates it and asks for a save; nothing here is thread-safe on purpose.</p>
 */
public final class BlockFinderConfig {

    /** One row of the search list. */
    /** A named bundle of targets, so common setups can be reloaded in one click. */
    public static final class Preset {
        public String name = "";
        public List<String> blocks = new ArrayList<>();
        public List<String> entities = new ArrayList<>();

        public Preset() {
        }

        public Preset(String name) {
            this.name = name;
        }
    }

    public static final class TargetEntry {
        public String id = "";
        public boolean enabled = true;
        /** Marked as rare: a HUD alert + sound fires when it first appears in range. */
        public boolean rare;
        /** 0 = automatic palette colour, otherwise 0xRRGGBB. */
        public int color;
        /** 0 = use the global nearest-N value. */
        public int nearestN;

        public TargetEntry() {
        }

        public TargetEntry(String id) {
            this.id = id;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE_NAME = "blockfinder.json";

    // ------------------------------------------------------------------ targets
    public List<TargetEntry> blocks = new ArrayList<>();
    public List<TargetEntry> entities = new ArrayList<>();

    // ------------------------------------------------------------------ visuals
    public int colorRgb = 0x33FF99;
    public int entityColorRgb = 0xFF6B6B;
    public float lineWidth = 2.0F;
    /** Lines visible through terrain. */
    public boolean lineThroughWalls = true;
    /** Translucent block faces. */
    public boolean filled = true;
    /** Faces visible through terrain (independent from the outline). */
    public boolean fillThroughWalls = true;
    /** Rank numbers + names floating above the highlights. */
    public boolean showRank = true;
    /** Distance in blocks next to the rank. */
    public boolean showDistance = true;
    /** Show the localized block name above the highlight. */
    public boolean showBlockName = true;
    /** Show the entity name above its box. */
    public boolean showEntityName = true;
    /** Only draw the N nearest hits. */
    public boolean nearestOnly = false;
    public int nearestCount = 20;
    /** Give matched entities the vanilla glowing outline (visible through walls). */
    public boolean entityGlow = true;
    /** Navigation line: 0 = off, 1 = straight to the nearest target, 2 = elbow (horizontal then vertical). */
    public int navMode = 1;
    /** Multiplier for the floating label size (constant on screen, this scales it). */
    public float labelScale = 1.0F;
    /** HUD preset corner: 0 = top-left, 1 = top-right, 2 = bottom-left, 3 = bottom-right. */
    public int hudCorner = 0;
    /** Thickness multiplier of the navigation ribbon. */
    public float navWidth = 1.0F;

    // ------------------------------------------------------------------ scanning
    public int scanRadiusChunks = 12;
    public int chunksPerTick = 64;
    public int maxHighlights = 3000;
    public int rescanIntervalTicks = 60;

    public boolean showHud = true;
    /** How long the instance list highlights a type after clicking its share row. */
    public int jumpHighlightMs = 1800;
    /** Show a small swap button next to each backpack row in the inventory screen. */
    public boolean inventorySwapButtons = true;
    /** Put the row-swap buttons on the left of the inventory instead of the right. */
    public boolean inventorySwapLeft;
    /** Accessory optimizer: disabled item ids, goal attributes, primary attribute and source mode. */
    public List<String> accessoryDisabled = new ArrayList<>();
    public List<String> accessoryAttributes = new ArrayList<>();
    public String accessoryPrimary = "";
    public List<String> accessoryPinned = new ArrayList<>();
    public boolean accessoryPlanCleared;
    public boolean accessoryOnlyChanges;
    public boolean accessoryHighlightCurios = true;
    /** Append a short guide-book sentence to item tooltips (local Patchouli / GuideME scan). */
    public boolean guideHoverTips = true;
    public int guideHoverMaxChars = 110;
    /** Independent fallback sources shown when no guide book mentions the item. */
    public boolean guideHintRecipe = true;
    public boolean guideHintAdvancement = true;
    public boolean guideHintMod = true;
    public boolean accessoryAutoSlotItems = true;
    /** Off by default: almost every accessory can only be worn once. */
    public boolean accessoryAllowDuplicateIds = false;
    public List<String> accessorySlotLocks = new ArrayList<>();
    public java.util.Map<String, String> accessorySlotPins = new java.util.LinkedHashMap<>();
    public boolean accessoryHighlightDebug = true;
    public int accessorySource;
    /** Block ids never scanned or highlighted (skips whole sections when possible). */
    public List<String> blacklist = new ArrayList<>();
    /** Block overview: skip fluids/plants, radius, and stats mode (0 count, 1 species). */
    public boolean blockOverviewSkipSoft;
    public int blockOverviewRadius = 8;
    public int blockOverviewStatMode;
    /** Block overview sort: 0 count, 1 name. */
    public int blockOverviewSort;
    /** Instance list sort: 0 distance, 1 name, 2 type. */
    public int instanceSort;
    /** Waypoint list sort: 0 distance, 1 name. */
    public int waypointSort;
    /** Play a quiet ping and show a HUD line when the nearest target is reached. */
    public boolean arrivalAlerts = true;
    /** Defense tracking re-locks the nearest mob on loss; false = hunt mode keeps one target. */
    public boolean trackDefense = true;
    /** Allow auto-locking players with the track key. */
    public boolean trackPlayers;
    /** Track key toggles the lock instead of requiring a hold. */
    public boolean trackToggle;
    /** Lower the per-tick chunk budget automatically when a scan tick takes too long. */
    public boolean adaptiveScan = true;
    /** HUD/list counters: true = only the current radius, false = cumulative found. */
    public boolean countCurrentArea;
    /** Only scan newly entered chunks when walking, instead of restarting the whole sweep. */
    public boolean ringScan = true;
    /** Keep only N nearest per target type instead of globally. */
    public boolean perTypeNearest;
    /** Draw a translucent plate behind the HUD text. */
    public boolean hudBackground;
    /** HUD text scale and free offset (added to the corner anchor). */
    public float hudScale = 1.0F;
    public int hudOffsetX;
    public int hudOffsetY;
    /** Draw a vertical beam above the nearest targets so they can be spotted from afar. */
    public boolean beams;
    /** Only highlight blocks between yMin and yMax (inclusive). */
    public boolean yFilter;
    public int yMin = -64;
    public int yMax = 320;
    /** Play a sound when a rare target first appears. */
    public boolean alertSound = true;
    /** Auto-refresh interval of the instance list, in ticks; 0 turns it off. */
    public int instanceRefreshTicks = 20;
    /** Lootr containers this player already opened are skipped by highlight/navigation. */
    public boolean skipOpenedLootr = true;
    /** Client-side removal of the Darkness effect. */
    public boolean clearDarkness = true;
    /** Hide the on-fire screen overlay so it does not block the view. */
    public boolean hideFireOverlay = true;
    /** Allow the "look at tracked entity" key to rotate the camera. */
    public boolean snapToTracked = true;
    /** Automatically move container contents into the inventory when a container is opened. */
    public boolean autoLootOnOpen;
    /** Blocks farther than this (in blocks) are not rendered at all. */
    public int renderDistance = 128;
    /** Recently used search queries, newest first. */
    public List<String> searchHistory = new ArrayList<>();
    /** Queries pinned by the player. */
    public List<String> favorites = new ArrayList<>();
    /** Show the villager-trades button on the entity tab. */
    public boolean showTrades = true;
    /** Config schema version, used for migrations. */
    public int configVersion = 4;
    /** Saved target bundles. */
    public List<Preset> presets = new ArrayList<>();

    // Last text typed in each tab, restored when the screen is opened again.
    public String query = "";
    public String entityQuery = "";

    private transient Path file;

    public Path file() {
        if (this.file == null) {
            this.file = FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
        }
        return this.file;
    }

    public void load() {
        Path path = file();
        if (!Files.isRegularFile(path)) {
            save();
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            BlockFinderConfig loaded = GSON.fromJson(reader, BlockFinderConfig.class);
            if (loaded != null) {
                copyFrom(loaded);
            }
        } catch (JsonSyntaxException e) {
            BlockFinder.LOGGER.warn("[BlockFinder] config is malformed, using defaults: {}", e.getMessage());
        } catch (Exception e) {
            BlockFinder.LOGGER.warn("[BlockFinder] could not read config: {}", e.toString());
        }
        migrate();
        clamp();
    }

    public void save() {
        clamp();
        Path path = file();
        try {
            Files.createDirectories(path.getParent());
            try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
        } catch (Exception e) {
            BlockFinder.LOGGER.warn("[BlockFinder] could not write config: {}", e.toString());
        }
    }

    /** Old configs only had a single {@code query} string. */
    private void migrate() {
        if (this.blocks == null) {
            this.blocks = new ArrayList<>();
        }
        if (this.entities == null) {
            this.entities = new ArrayList<>();
        }
        if (this.blacklist == null) {
            this.blacklist = new ArrayList<>();
        }
        if (this.accessoryDisabled == null) {
            this.accessoryDisabled = new ArrayList<>();
        }
        if (this.accessoryAttributes == null) {
            this.accessoryAttributes = new ArrayList<>();
        }
        if (this.accessoryPinned == null) {
            this.accessoryPinned = new ArrayList<>();
        }
        if (this.accessorySlotLocks == null) {
            this.accessorySlotLocks = new ArrayList<>();
        }
        if (this.accessorySlotPins == null) {
            this.accessorySlotPins = new java.util.LinkedHashMap<>();
        }
        if (this.blocks.isEmpty() && this.query != null && !this.query.isBlank()) {
            this.blocks.add(new TargetEntry(this.query.trim()));
        }
        this.blocks.removeIf(entry -> entry == null || entry.id == null || entry.id.isBlank());
        this.entities.removeIf(entry -> entry == null || entry.id == null || entry.id.isBlank());
        for (TargetEntry entry : this.blocks) {
            entry.id = entry.id.trim();
        }
        for (TargetEntry entry : this.entities) {
            entry.id = entry.id.trim();
        }
    }

    /**
     * Copies every public config field from the freshly loaded instance. Reflection is used on
     * purpose: the previous hand-written list silently dropped new fields, so blacklist, accessory
     * lists, HUD scale and highlight timing reset to defaults on every restart.
     */
    private void copyFrom(BlockFinderConfig other) {
        for (java.lang.reflect.Field field : BlockFinderConfig.class.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            try {
                field.set(this, field.get(other));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
    }
    /** Keeps values sane even if someone edits the json by hand. */
    public void clamp() {
        this.scanRadiusChunks = clampInt(this.scanRadiusChunks, 1, 32);
        this.chunksPerTick = clampInt(this.chunksPerTick, 4, 512);
        this.maxHighlights = clampInt(this.maxHighlights, 1, 20000);
        this.rescanIntervalTicks = clampInt(this.rescanIntervalTicks, 10, 600);
        this.nearestCount = clampInt(this.nearestCount, 1, 2000);
        this.lineWidth = Math.max(1.0F, Math.min(4.0F, this.lineWidth));
        this.navMode = clampInt(this.navMode, 0, 2);
        this.labelScale = Math.max(0.1F, Math.min(2.5F, this.labelScale));
        this.hudCorner = clampInt(this.hudCorner, 0, 3);
        this.navWidth = Math.max(0.2F, Math.min(5.0F, this.navWidth));
        this.hudScale = Math.max(0.5F, Math.min(2.0F, this.hudScale));
        this.jumpHighlightMs = clampInt(this.jumpHighlightMs, 200, 10000);
        this.yMin = clampInt(this.yMin, -128, 384);
        this.yMax = clampInt(this.yMax, -128, 384);
        if (this.yMax < this.yMin) {
            int swap = this.yMin;
            this.yMin = this.yMax;
            this.yMax = swap;
        }
        this.colorRgb &= 0xFFFFFF;
        this.entityColorRgb &= 0xFFFFFF;
        if (this.query == null) {
            this.query = "";
        }
        if (this.entityQuery == null) {
            this.entityQuery = "";
        }
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
