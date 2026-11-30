package com.blockfinder.guide;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure text helpers for the "hover for a guide sentence" feature. Kept free of Minecraft types so
 * it can be unit tested without starting the game.
 */
public final class GuideText {

    private GuideText() {
    }

    /** Removes Patchouli macros, colour codes and simple markup, then trims. */
    public static String clean(String text) {
        if (text == null) {
            return "";
        }
        String value = text;
        // Patchouli macros: $(l:path)text(/l), $(br), $(item)... ; drop the macro, keep the text.
        value = value.replaceAll("\\$\\([^)]*\\)", " ");
        value = value.replaceAll("\\$\\([^)]*\\)", " ");
        // Colour codes and HTML-ish tags.
        value = value.replaceAll("\u00a7.", " ");
        value = value.replaceAll("<[^>]{1,40}>", " ");
        value = value.replace("**", " ").replace("__", " ");
        return value.replaceAll("\\s+", " ").trim();
    }

    /** Splits prose into sentences, dropping fragments that are too short to be useful. */
    public static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        String cleaned = clean(text);
        if (cleaned.isEmpty()) {
            return out;
        }
        for (String part : cleaned.split("[\\u3002\\uff01\\uff1f.!?\\n]+")) {
            String sentence = part.trim();
            if (sentence.length() >= 8 && sentence.length() <= 220) {
                out.add(sentence);
            }
        }
        return out;
    }

    /**
     * Picks the sentence most likely to explain how to obtain the item. Matching is intentionally
     * conservative: id/path matches win over display-name matches, and long sentences lose points.
     */
    public static String best(List<String> sentences, String itemId, String itemName) {
        if (sentences == null || sentences.isEmpty()) {
            return null;
        }
        String id = itemId == null ? "" : itemId.toLowerCase(Locale.ROOT);
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        String pathWords = path.replace('_', ' ');
        String name = itemName == null ? "" : itemName.toLowerCase(Locale.ROOT).trim();

        String best = null;
        int bestScore = 0;
        for (String raw : sentences) {
            String sentence = raw.toLowerCase(Locale.ROOT);
            int score = 0;
            if (!id.isEmpty() && sentence.contains(id)) {
                score += 100;
            }
            if (!name.isEmpty() && name.length() >= 2 && sentence.contains(name)) {
                score += 60;
            }
            if (pathWords.length() >= 4 && sentence.contains(pathWords)) {
                score += 40;
            }
            if (score == 0) {
                continue;
            }
            String lower = raw.toLowerCase(Locale.ROOT);
            if (lower.contains("由") || lower.contains("通过") || lower.contains("制作")
                    || lower.contains("合成") || lower.contains("获得") || lower.contains("烧炼")
                    || lower.contains("挖掘") || lower.contains("掉落") || lower.contains("击杀")
                    || lower.contains("种植") || lower.contains("crafted") || lower.contains("obtained")
                    || lower.contains("smelt")) {
                score += 15;
            }
            int separators = 0;
            for (int i = 0; i < lower.length(); i++) {
                char c = lower.charAt(i);
                if (c == '\u3001' || c == ',' || c == '\uff0c' || c == '/') {
                    separators++;
                }
            }
            if (separators > 4) {
                score -= 10;
            }
            // Prefer compact sentences: a short line fits a tooltip.
            score -= Math.min(20, raw.length() / 12);
            if (score > bestScore) {
                bestScore = score;
                best = raw;
            }
        }
        return best;
    }

    /** Trims a sentence to the tooltip budget without cutting a word in half. */
    public static String shorten(String sentence, int maxChars) {
        if (sentence == null || sentence.length() <= maxChars) {
            return sentence;
        }
        int cut = sentence.lastIndexOf(' ', maxChars);
        if (cut < maxChars / 2) {
            cut = maxChars;
        }
        return sentence.substring(0, cut).trim() + "…";
    }
}
