package com.blockfinder.search;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the "Chinese text is the lang key" scheme: a key that only exists in en_us.json leaks
 * English into the Chinese UI, because English is the fallback language layer.
 */
class LangConsistencyTest {

    private static final Type TYPE = new TypeToken<LinkedHashMap<String, String>>() {
    }.getType();
    private static final Pattern CHINESE = Pattern.compile("[\\u4e00-\\u9fa5]");

    private static Path langFile(String name) {
        return Path.of("src", "main", "resources", "assets", "blockfinder", "lang", name);
    }

    private static Map<String, String> read(String name) throws IOException {
        String json = Files.readString(langFile(name), StandardCharsets.UTF_8);
        Map<String, String> map = new Gson().fromJson(json, TYPE);
        assertFalse(map.isEmpty(), name + " is empty");
        return map;
    }

    @Test
    void everyEnglishKeyAlsoExistsInChinese() throws IOException {
        Map<String, String> en = read("en_us.json");
        Map<String, String> zh = read("zh_cn.json");

        for (String key : en.keySet()) {
            assertTrue(zh.containsKey(key),
                    "zh_cn.json is missing the key \"" + key + "\"; the Chinese UI would fall back to English");
        }
    }

    @Test
    void keyBindingNamesAreTranslatedInChinese() throws IOException {
        Map<String, String> en = read("en_us.json");
        Map<String, String> zh = read("zh_cn.json");

        for (Map.Entry<String, String> entry : en.entrySet()) {
            if (!entry.getKey().startsWith("key.")) {
                continue;
            }
            String translated = zh.get(entry.getKey());
            assertNotNull(translated, "zh_cn.json is missing " + entry.getKey());
            assertTrue(CHINESE.matcher(translated).find(),
                    entry.getKey() + " must be translated to Chinese, found \"" + translated + "\"");
            assertNotEquals(entry.getValue(), translated,
                    entry.getKey() + " still shows the English key binding name \"" + translated + "\"");
        }
    }

    @Test
    void chineseKeysMapToThemselves() throws IOException {
        Map<String, String> zh = read("zh_cn.json");
        for (Map.Entry<String, String> entry : zh.entrySet()) {
            if (entry.getKey().startsWith("key.")) {
                continue;
            }
            assertTrue(CHINESE.matcher(entry.getKey()).find(), "unexpected non-Chinese key: " + entry.getKey());
            assertTrue(entry.getKey().equals(entry.getValue()),
                    "zh_cn.json must map \"" + entry.getKey() + "\" to itself, found \"" + entry.getValue() + "\"");
        }
    }
}
