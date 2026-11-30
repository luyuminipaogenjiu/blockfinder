package com.blockfinder.search;

import javax.annotation.Nullable;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Offline pinyin support for the name search.
 *
 * <p>The table ({@code assets/blockfinder/pinyin.txt}) maps every CJK ideograph to its plain
 * (toneless) readings, generated from the {@code pinyin-data} package. It is loaded lazily and
 * kept for the lifetime of the game.</p>
 */
public final class Pinyin {

    private static final String RESOURCE = "/assets/blockfinder/pinyin.txt";

    @Nullable
    private static Map<Character, String> table;

    private Pinyin() {
    }

    private static Map<Character, String> table() {
        if (table != null) {
            return table;
        }
        Map<Character, String> map = new HashMap<>(32768);
        try (InputStream stream = Pinyin.class.getResourceAsStream(RESOURCE)) {
            if (stream != null) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) {
                    int tab = line.indexOf('\t');
                    if (tab <= 0 || tab + 1 >= line.length()) {
                        continue;
                    }
                    String readings = line.substring(tab + 1);
                    int comma = readings.indexOf(',');
                    map.put(line.charAt(0), comma < 0 ? readings : readings.substring(0, comma));
                }
            }
        } catch (Exception ignored) {
            // Without the table the search simply falls back to id / name matching.
        }
        table = map;
        return map;
    }

    /** Pinyin split per character: CJK get their reading, ASCII letters stay single characters. */
    public static java.util.List<String> syllables(String text) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (text == null) {
            return out;
        }
        java.util.Map<Character, String> table = table();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= 'a' && ch <= 'z') {
                out.add(String.valueOf(ch));
            } else if (ch >= 'A' && ch <= 'Z') {
                out.add(String.valueOf(Character.toLowerCase(ch)));
            } else if (ch >= '0' && ch <= '9') {
                out.add(String.valueOf(ch));
            } else {
                String reading = table.get(ch);
                if (reading != null && !reading.isEmpty()) {
                    out.add(reading);
                }
            }
        }
        return out;
    }
    /** Loads the table early so the first search does not stall. */
    public static void warmUp() {
        table();
    }

    /** Full pinyin for the CJK characters in {@code text}; other letters are kept as-is. */
    public static String toPinyin(String text) {
        StringBuilder builder = new StringBuilder(text.length() * 2);
        Map<Character, String> map = table();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            String reading = map.get(ch);
            if (reading != null) {
                builder.append(reading);
            } else if (Character.isLetterOrDigit(ch)) {
                builder.append(Character.toLowerCase(ch));
            }
        }
        return builder.toString();
    }

    /** First letter of every syllable, e.g. 钻石矿 -> "zsk". */
    public static String initials(String text) {
        StringBuilder builder = new StringBuilder(text.length());
        Map<Character, String> map = table();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            String reading = map.get(ch);
            if (reading != null) {
                if (!reading.isEmpty()) {
                    builder.append(reading.charAt(0));
                }
            } else if (Character.isLetterOrDigit(ch)) {
                builder.append(Character.toLowerCase(ch));
            }
        }
        return builder.toString();
    }

    /** True when the query only contains ASCII letters (pinyin-shaped input). */
    public static boolean isAsciiLetters(String query) {
        if (query.isEmpty()) {
            return false;
        }
        for (int i = 0; i < query.length(); i++) {
            char ch = query.charAt(i);
            if (ch < 'a' || ch > 'z') {
                return false;
            }
        }
        return true;
    }

    public static String lower(String text) {
        return text.toLowerCase(Locale.ROOT);
    }
}
