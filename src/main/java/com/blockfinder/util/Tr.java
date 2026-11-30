package com.blockfinder.util;

import net.minecraft.client.resources.language.I18n;

/**
 * Runtime translation lookup. UI text is written in Chinese in the source and used as the lang key,
 * so a missing entry simply falls back to Chinese; the English file can be filled in over time.
 */
public final class Tr {

    private Tr() {
    }

    public static String get(String chinese) {
        return I18n.get(chinese);
    }
}