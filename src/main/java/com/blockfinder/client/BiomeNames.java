package com.blockfinder.client;

import com.blockfinder.util.Tr;

import java.util.HashMap;
import java.util.Map;

/** Chinese display names for vanilla biomes; modded biomes fall back to the id path. */
public final class BiomeNames {

    private static final Map<String, String> NAMES = new HashMap<>();

    static {
        NAMES.put("plains", Tr.get("平原"));
        NAMES.put("sunflower_plains", Tr.get("向日葵平原"));
        NAMES.put("snowy_plains", Tr.get("雪原"));
        NAMES.put("ice_spikes", Tr.get("冰刺之地"));
        NAMES.put("desert", Tr.get("沙漠"));
        NAMES.put("savanna", Tr.get("热带草原"));
        NAMES.put("savanna_plateau", Tr.get("热带高原"));
        NAMES.put("windswept_savanna", Tr.get("风袭热带草原"));
        NAMES.put("forest", Tr.get("森林"));
        NAMES.put("flower_forest", Tr.get("繁花森林"));
        NAMES.put("birch_forest", Tr.get("白桦森林"));
        NAMES.put("dark_forest", Tr.get("黑森林"));
        NAMES.put("old_growth_birch_forest", Tr.get("原始白桦森林"));
        NAMES.put("old_growth_pine_taiga", Tr.get("原始松林"));
        NAMES.put("old_growth_spruce_taiga", Tr.get("原始云杉林"));
        NAMES.put("taiga", Tr.get("针叶林"));
        NAMES.put("snowy_taiga", Tr.get("积雪针叶林"));
        NAMES.put("windswept_hills", Tr.get("风袭丘陵"));
        NAMES.put("windswept_gravelly_hills", Tr.get("风袭砂砾丘陵"));
        NAMES.put("windswept_forest", Tr.get("风袭森林"));
        NAMES.put("jungle", Tr.get("丛林"));
        NAMES.put("sparse_jungle", Tr.get("稀疏丛林"));
        NAMES.put("bamboo_jungle", Tr.get("竹林"));
        NAMES.put("beach", Tr.get("沙滩"));
        NAMES.put("snowy_beach", Tr.get("积雪沙滩"));
        NAMES.put("stony_shore", Tr.get("石岸"));
        NAMES.put("swamp", Tr.get("沼泽"));
        NAMES.put("mangrove_swamp", Tr.get("红树林沼泽"));
        NAMES.put("mushroom_fields", Tr.get("蘑菇岛"));
        NAMES.put("stony_peaks", Tr.get("裸岩山峰"));
        NAMES.put("jagged_peaks", Tr.get("尖峭山峰"));
        NAMES.put("frozen_peaks", Tr.get("冰封山峰"));
        NAMES.put("snowy_slopes", Tr.get("积雪山坡"));
        NAMES.put("grove", Tr.get("树林"));
        NAMES.put("cherry_grove", Tr.get("樱花树林"));
        NAMES.put("meadow", Tr.get("草甸"));
        NAMES.put("lush_caves", Tr.get("繁茂洞穴"));
        NAMES.put("dripstone_caves", Tr.get("溶洞"));
        NAMES.put("deep_dark", Tr.get("深暗之域"));
        NAMES.put("river", Tr.get("河流"));
        NAMES.put("frozen_river", Tr.get("冻河"));
        NAMES.put("ocean", Tr.get("海洋"));
        NAMES.put("deep_ocean", Tr.get("深海"));
        NAMES.put("warm_ocean", Tr.get("暖水海洋"));
        NAMES.put("lukewarm_ocean", Tr.get("温水海洋"));
        NAMES.put("cold_ocean", Tr.get("冷水海洋"));
        NAMES.put("deep_cold_ocean", Tr.get("深冷水海洋"));
        NAMES.put("deep_lukewarm_ocean", Tr.get("深温水海洋"));
        NAMES.put("deep_frozen_ocean", Tr.get("深冻洋"));
        NAMES.put("frozen_ocean", Tr.get("冻洋"));
        NAMES.put("the_void", Tr.get("虚空"));
        NAMES.put("nether_wastes", Tr.get("下界荒地"));
        NAMES.put("soul_sand_valley", Tr.get("灵魂沙峡谷"));
        NAMES.put("crimson_forest", Tr.get("绯红森林"));
        NAMES.put("warped_forest", Tr.get("诡异森林"));
        NAMES.put("basalt_deltas", Tr.get("玄武岩三角洲"));
        NAMES.put("the_end", Tr.get("末地"));
        NAMES.put("end_highlands", Tr.get("末地高地"));
        NAMES.put("end_midlands", Tr.get("末地内陆"));
        NAMES.put("small_end_islands", Tr.get("末地小岛"));
        NAMES.put("end_barrens", Tr.get("末地荒地"));
    }

    private BiomeNames() {
    }

    /** Chinese name for a biome id; modded ids are prettified from the path. */
    public static String name(String id) {
        if (id == null || id.isEmpty()) {
            return "?";
        }
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        String chinese = NAMES.get(path);
        if (chinese != null) {
            return chinese;
        }
        return path.replace('_', ' ');
    }

    public static String label(String id) {
        String name = name(id);
        return name.equals(id) ? id : name + "（" + id + "）";
    }
}
