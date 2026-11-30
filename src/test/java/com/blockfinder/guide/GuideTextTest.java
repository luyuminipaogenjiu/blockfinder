package com.blockfinder.guide;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuideTextTest {

    @Test
    void cleanRemovesPatchouliMacros() {
        assertEquals("充能合金锭 由 充能合金粉 烧炼得到",
                GuideText.clean("$(l:items)充能合金锭$(/l) $(br)由 充能合金粉 烧炼得到"));
    }

    @Test
    void cleanRemovesColourCodes() {
        assertEquals("基础材料", GuideText.clean("\u00a7e基础材料\u00a7r"));
    }

    @Test
    void sentencesSplitsOnChinesePunctuation() {
        List<String> sentences = GuideText.sentences(
                "充能合金锭由充能合金粉烧炼得到。它也可以在工作台合成！");
        assertEquals(2, sentences.size());
        assertTrue(sentences.get(0).contains("烧炼"));
    }

    @Test
    void bestPrefersFullItemId() {
        List<String> sentences = List.of(
                "很多机器都需要能量。",
                "充能合金锭可以作为高级材料。",
                "mod:charged_alloy_ingot 由充能合金粉烧炼得到。");
        assertEquals("mod:charged_alloy_ingot 由充能合金粉烧炼得到。",
                GuideText.best(sentences, "mod:charged_alloy_ingot", "充能合金锭"));
    }

    @Test
    void bestFallsBackToDisplayName() {
        List<String> sentences = List.of("无关的一句话。", "充能合金锭可以用来制作线圈。");
        assertEquals("充能合金锭可以用来制作线圈。",
                GuideText.best(sentences, "mod:charged_alloy_ingot", "充能合金锭"));
    }

    @Test
    void bestReturnsNullWithoutMatch() {
        assertNull(GuideText.best(List.of("完全无关的文字。"), "mod:x", "物品"));
    }

    @Test
    void shortenKeepsBudget() {
        String shortened = GuideText.shorten("充能合金锭由充能合金粉在熔炉里烧炼得到，也可以在工作台合成。", 12);
        assertTrue(shortened.length() <= 13);
        assertTrue(shortened.endsWith("…"));
    }
}
