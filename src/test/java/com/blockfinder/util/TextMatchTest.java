package com.blockfinder.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextMatchTest {

    private static final String ID = "minecraft:diamond_ore";
    private static final String NAME = "钻石矿石";
    private static final String PINYIN = "zuanshikuangshi";
    private static final String INITIALS = "zsks";

    @Test
    void exactIdAndNameWin() {
        assertEquals(0, TextMatch.score(ID, ID, NAME, PINYIN, INITIALS));
        assertEquals(0, TextMatch.score(NAME, ID, NAME, PINYIN, INITIALS));
    }

    @Test
    void idPrefixBeatsNamePrefix() {
        assertEquals(1, TextMatch.score("minecraft:dia", ID, NAME, PINYIN, INITIALS));
    }

    @Test
    void chineseNamePrefixIsMatched() {
        assertEquals(2, TextMatch.score("钻石", ID, NAME, PINYIN, INITIALS));
        assertEquals(4, TextMatch.score("矿石", ID, NAME, PINYIN, INITIALS));
    }

    @Test
    void fullPinyinMatches() {
        assertEquals(2, TextMatch.score("zuanshi", ID, NAME, PINYIN, INITIALS));
    }

    @Test
    void pinyinInitialsMatch() {
        assertEquals(2, TextMatch.score("zs", ID, NAME, PINYIN, INITIALS));
    }

    @Test
    void fuzzySubsequenceFallsBack() {
        assertEquals(6, TextMatch.score("dore", ID, NAME, PINYIN, INITIALS));
    }

    @Test
    void unrelatedQueryDoesNotMatch() {
        assertEquals(-1, TextMatch.score("zzzzz", ID, NAME, PINYIN, INITIALS));
    }

    @Test
    void subsequenceHelper() {
        assertTrue(TextMatch.subsequence("diamond_ore", "dore"));
        assertFalse(TextMatch.subsequence("diamond_ore", "droe"));
        assertFalse(TextMatch.subsequence("anything", ""));
    }

    @Test
    void asciiDetection() {
        assertTrue(TextMatch.isAsciiLetters("abc"));
        assertFalse(TextMatch.isAsciiLetters("abc1"));
        assertFalse(TextMatch.isAsciiLetters("ABC"));
        assertFalse(TextMatch.isAsciiLetters(""));
    }

    @Test
    void partialPinyinMatchesAcrossSyllables() {
        java.util.List<String> syllables = java.util.List.of("zuan", "shi", "kuang", "shi");
        assertTrue(TextMatch.partialPinyin(syllables, "zuansh"));
        assertTrue(TextMatch.partialPinyin(syllables, "zs"));
        assertTrue(TextMatch.partialPinyin(syllables, "shikuang"));
        assertFalse(TextMatch.partialPinyin(syllables, "xyz"));
    }

    @Test
    void emptyQueryNeverMatches() {
        assertEquals(-1, TextMatch.score("", ID, NAME, PINYIN, INITIALS));
    }
}
