package com.blockfinder;

import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/**
 * Mod entry point.
 *
 * <p>Everything interesting happens on the client: this mod never talks to a server and
 * registers no content, so the class itself stays tiny.</p>
 */
@Mod(BlockFinder.MODID)
public final class BlockFinder {

    public static final String MODID = "blockfinder";
    public static final Logger LOGGER = LogUtils.getLogger();

    /** Single shared config instance; loaded as soon as the mod is constructed. */
    public static final BlockFinderConfig CONFIG = new BlockFinderConfig();

    public BlockFinder() {
        CONFIG.load();
        LOGGER.info("[BlockFinder] loaded, config = {}", CONFIG.file());
    }
}
