package com.blockfinder.search;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PinyinTest {

    @Test
    void convertsChineseNameToPinyin() {
        assertEquals("zuanshikuangshi", Pinyin.toPinyin("钻石矿石"));
        assertEquals("jiangshi", Pinyin.toPinyin("僵尸"));
    }

    @Test
    void buildsInitials() {
        assertEquals("zsks", Pinyin.initials("钻石矿石"));
        assertEquals("js", Pinyin.initials("僵尸"));
    }

    @Test
    void keepsAsciiAndDigitsButDropsPunctuation() {
        assertEquals("diamondore", Pinyin.toPinyin("diamond-ore"));
        assertEquals("abc123", Pinyin.toPinyin("ABC-123"));
        assertEquals("zombie", Pinyin.toPinyin("zombie"));
    }

    @Test
    void emptyInputStaysEmpty() {
        assertEquals("", Pinyin.toPinyin(""));
        assertEquals("", Pinyin.initials(""));
    }

    @Test
    void splitsIntoSyllables() {
        java.util.List<String> syllables = Pinyin.syllables("钻石矿石");
        assertEquals(4, syllables.size());
        assertEquals("zuan", syllables.get(0));
        assertEquals(java.util.List.of("d", "i", "a"), Pinyin.syllables("dia"));
    }

    @Test
    void polyphonicCharacterHasAReading() {
        // 石 is both "shi" and "dan"; only the first reading is used.
        assertTrue(Pinyin.toPinyin("石").startsWith("shi"));
    }
}
