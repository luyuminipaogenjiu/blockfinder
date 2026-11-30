package com.blockfinder.util;

import java.util.Locale;

/**
 * Pure string matching used by the search box. Kept free of Minecraft types so it can be unit
 * tested without starting the game.
 */
public final class TextMatch {

    private TextMatch() {
    }

    /** True when the query only contains ASCII lowercase letters (pinyin-shaped input). */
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

    /**
     * Lower is better; {@code -1} means no match.
     *
     * <p>0 exact, 1/2 id-or-name prefix, 3/4 contains, 5/6 fuzzy subsequence.</p>
     */
    public static int score(String query, String lowerId, String lowerName, String pinyin, String initials) {
        if (query.isEmpty()) {
            return -1;
        }
        if (lowerId.equals(query) || lowerName.equals(query)) {
            return 0;
        }
        if (lowerId.startsWith(query)) {
            return 1;
        }
        if (lowerName.startsWith(query)) {
            return 2;
        }
        if (lowerId.contains(query)) {
            return 3;
        }
        if (lowerName.contains(query)) {
            return 4;
        }
        if (isAsciiLetters(query)) {
            if (initials.startsWith(query) || pinyin.startsWith(query)) {
                return 2;
            }
            if (pinyin.contains(query) || initials.contains(query)) {
                return 4;
            }
        }
        if (subsequence(lowerName, query)) {
            return 5;
        }
        if (subsequence(lowerId, query)) {
            return 6;
        }
        return -1;
    }

    /** Matches a query against consecutive pinyin syllables, partial syllables allowed. */
    public static boolean partialPinyin(java.util.List<String> syllables, String query) {
        if (query == null || query.isEmpty() || syllables == null || syllables.isEmpty()) {
            return false;
        }
        for (int start = 0; start < syllables.size(); start++) {
            int qi = 0;
            int si = start;
            while (si < syllables.size() && qi < query.length()) {
                String syllable = syllables.get(si);
                int take = 0;
                while (take < syllable.length() && qi + take < query.length()
                        && syllable.charAt(take) == query.charAt(qi + take)) {
                    take++;
                }
                if (take == 0) {
                    break;
                }
                qi += take;
                si++;
            }
            if (qi == query.length()) {
                return true;
            }
        }
        return false;
    }
    /** All characters of {@code needle} appear in {@code haystack} in order. */
    public static boolean subsequence(String haystack, String needle) {
        if (needle.isEmpty()) {
            return false;
        }
        int index = 0;
        for (int i = 0; i < haystack.length() && index < needle.length(); i++) {
            if (haystack.charAt(i) == needle.charAt(index)) {
                index++;
            }
        }
        return index == needle.length();
    }

    public static String lower(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT);
    }

    /** Name search shared by every list: substring, full pinyin, partial syllables and initials. */
    public static boolean matchesName(String name, String query) {
        String q = lower(query).trim();
        if (q.isEmpty()) {
            return true;
        }
        String text = lower(name);
        if (text.contains(q) || text.replace(" ", "").contains(q)) {
            return true;
        }
        if (!isAsciiLetters(q)) {
            return false;
        }
        java.util.List<String> syllables = com.blockfinder.search.Pinyin.syllables(name);
        if (partialPinyin(syllables, q)) {
            return true;
        }
        StringBuilder initials = new StringBuilder();
        for (String syllable : syllables) {
            if (!syllable.isEmpty()) {
                initials.append(syllable.charAt(0));
            }
        }
        return initials.toString().contains(q) || com.blockfinder.search.Pinyin.toPinyin(name).contains(q);
    }
}
