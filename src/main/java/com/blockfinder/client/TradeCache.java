package com.blockfinder.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps the trade list of every villager the player has opened, so it can be reviewed later and
 * grouped per villager. Vanilla only sends offers while the merchant screen is open.
 */
public final class TradeCache {

    /** One trade, stored with item ids so it survives a restart. */
    public static final class Offer {
        public String costA = "";
        public int costACount = 1;
        public String costB = "";
        public int costBCount;
        public String result = "";
        public int resultCount = 1;
        public int uses;
        public int maxUses;
    }

    public static final class VillagerEntry {
        public String uuid = "";
        public String name = "";
        public String dimension = "";
        public int x;
        public int y;
        public int z;
        public int level = 1;
        public long lastSeen;
        public long signature;
        public List<Offer> offers = new ArrayList<>();
    }

    private static final String FILE_NAME = "blockfinder-trades.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type TYPE = new TypeToken<LinkedHashMap<String, VillagerEntry>>() {
    }.getType();
    private static final Map<String, VillagerEntry> ENTRIES = new LinkedHashMap<>();
    private static boolean loaded;
    private static long dirtySince;
    @Nullable
    private static UUID pendingVillager;
    private static int unknownCounter;

    private TradeCache() {
    }

    public static void setVillager(Entity entity) {
        load();
        pendingVillager = entity.getUUID();
        VillagerEntry entry = ENTRIES.computeIfAbsent(entity.getUUID().toString(), key -> new VillagerEntry());
        entry.uuid = entity.getUUID().toString();
        entry.name = entity.getName().getString();
        entry.dimension = entity.level().dimension().location().toString();
        BlockPos pos = entity.blockPosition();
        entry.x = pos.getX();
        entry.y = pos.getY();
        entry.z = pos.getZ();
    }

    /** Called every tick while a merchant screen is open. */
    public static void updateOffers(MerchantOffers offers, int level) {
        load();
        if (offers == null || offers.isEmpty()) {
            return;
        }
        // Without a uuid each record needs its own key, otherwise they overwrite each other.
        String key = pendingVillager == null ? "unknown:" + (++unknownCounter) : pendingVillager.toString();
        VillagerEntry entry = ENTRIES.computeIfAbsent(key, k -> new VillagerEntry());
        if (entry.uuid.isEmpty() && !key.startsWith("unknown")) {
            entry.uuid = key;
        }
        long signature = level;
        for (MerchantOffer offer : offers) {
            signature = signature * 31L + offer.getUses() * 131L + offer.getMaxUses()
                    + offer.getResult().getCount() * 17L + offer.getCostA().getCount();
        }
        entry.level = Math.max(1, level);
        entry.lastSeen = System.currentTimeMillis();
        if (entry.offers.size() == offers.size() && entry.signature == signature) {
            return;
        }
        entry.signature = signature;
        List<Offer> list = new ArrayList<>();
        for (MerchantOffer offer : offers) {
            Offer stored = new Offer();
            stored.costA = itemId(offer.getCostA());
            stored.costACount = offer.getCostA().getCount();
            stored.costB = itemId(offer.getCostB());
            stored.costBCount = offer.getCostB().getCount();
            stored.result = itemId(offer.getResult());
            stored.resultCount = offer.getResult().getCount();
            stored.uses = offer.getUses();
            stored.maxUses = offer.getMaxUses();
            list.add(stored);
        }
        entry.offers = list;
        dirtySince = System.currentTimeMillis();
    }

    public static Collection<VillagerEntry> entries() {
        load();
        return ENTRIES.values();
    }

    /** Removes one villager record (e.g. it died or the trade data is stale). */
    public static void remove(VillagerEntry entry) {
        load();
        String key = null;
        for (Map.Entry<String, VillagerEntry> candidate : ENTRIES.entrySet()) {
            if (candidate.getValue() == entry) {
                key = candidate.getKey();
                break;
            }
        }
        if (key != null) {
            ENTRIES.remove(key);
            dirtySince = System.currentTimeMillis();
        }
    }

    @Nullable
    public static VillagerEntry byUuid(String uuid) {
        load();
        return ENTRIES.get(uuid);
    }

    @Nullable
    public static UUID pendingVillager() {
        return pendingVillager;
    }

    public static void tick() {
        if (dirtySince == 0L || System.currentTimeMillis() - dirtySince < 2000L) {
            return;
        }
        dirtySince = 0L;
        save();
    }

    /** Item stack from a stored id, empty when the id is unknown (mod removed). */
    public static ItemStack stack(String id, int count) {
        if (id == null || id.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ResourceLocation location = ResourceLocation.tryParse(id);
        Item item = location == null ? null : BuiltInRegistries.ITEM.getOptional(location).orElse(null);
        return item == null ? ItemStack.EMPTY : new ItemStack(item, Math.max(1, count));
    }

    private static String itemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key == null ? "" : key.toString();
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path path = file();
        if (!Files.isRegularFile(path)) {
            return;
        }
        try {
            Map<String, VillagerEntry> parsed = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), TYPE);
            if (parsed != null) {
                ENTRIES.putAll(parsed);
            }
        } catch (IOException | RuntimeException error) {
            com.blockfinder.BlockFinder.LOGGER.debug("[BlockFinder] trade cache load failed", error);
        }
    }

    private static void save() {
        try {
            Path path = file();
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, GSON.toJson(ENTRIES, TYPE), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException error) {
            com.blockfinder.BlockFinder.LOGGER.debug("[BlockFinder] trade cache save failed", error);
        }
    }
}
