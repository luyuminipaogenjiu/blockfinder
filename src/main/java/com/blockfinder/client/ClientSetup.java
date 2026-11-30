package com.blockfinder.client;

import com.blockfinder.BlockFinder;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Client-only registrations, skipped entirely on a dedicated server. */
@Mod.EventBusSubscriber(modid = BlockFinder.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientSetup {

    private ClientSetup() {
    }

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(KeyBinds.OPEN_SCREEN);
        event.register(KeyBinds.TOGGLE_HIGHLIGHTS);
        event.register(KeyBinds.QUICK_ADD);
        event.register(KeyBinds.LOOK_AT_TRACKED);
        event.register(KeyBinds.AUTO_LOOT);
        event.register(KeyBinds.REFRESH_RENDER);
        event.register(KeyBinds.STOP_TRACK);

        event.register(KeyBinds.TOGGLE_TRACK_MODE);
        event.register(KeyBinds.OPEN_ACCESSORY);
        event.register(KeyBinds.CAPTURE_STORAGE);
        event.register(KeyBinds.OPEN_STAR_MAP);

    }
}
