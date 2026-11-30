package com.blockfinder.search;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CountLedgerTest {

    private static Map<String, Integer> counts(String id, int value) {
        Map<String, Integer> map = new LinkedHashMap<>();
        map.put(id, value);
        return map;
    }

    @Test
    void rescanningTheSameChunkKeepsTheTotalsStable() {
        CountLedger ledger = new CountLedger();
        ledger.putChunk(1L, counts("minecraft:stone", 12));
        ledger.recompute();
        int before = ledger.total();

        // Every periodic mini-scan replaces the chunk with the same data.
        for (int i = 0; i < 10; i++) {
            ledger.updateChunk(1L, counts("minecraft:stone", 12));
        }

        assertEquals(before, ledger.total());
        assertEquals(12, ledger.counts().get("minecraft:stone"));
    }

    @Test
    void rescanWithFewerBlocksLowersTheTotal() {
        CountLedger ledger = new CountLedger();
        ledger.updateChunk(1L, counts("minecraft:stone", 12));
        ledger.updateChunk(1L, counts("minecraft:stone", 7));

        assertEquals(7, ledger.total());
        assertEquals(7, ledger.counts().get("minecraft:stone"));
    }

    @Test
    void droppingWithSubtractRemovesTheChunkFromTheTotals() {
        CountLedger ledger = new CountLedger();
        ledger.updateChunk(1L, counts("minecraft:stone", 5));
        ledger.updateChunk(2L, counts("minecraft:stone", 3));

        ledger.dropChunk(1L, true);

        assertEquals(3, ledger.total());
        assertEquals(3, ledger.counts().get("minecraft:stone"));
        assertEquals(1, ledger.chunkCount());
    }

    @Test
    void droppingWithoutSubtractKeepsTheCumulativeTotal() {
        CountLedger ledger = new CountLedger();
        ledger.updateChunk(1L, counts("minecraft:stone", 5));

        ledger.dropChunk(1L, false);

        assertEquals(5, ledger.total());
        assertEquals(0, ledger.chunkCount());
    }

    @Test
    void reEnteringADroppedChunkAddsItOnceAgain() {
        CountLedger ledger = new CountLedger();
        ledger.updateChunk(1L, counts("minecraft:stone", 5));
        ledger.dropChunk(1L, false);

        ledger.updateChunk(1L, counts("minecraft:stone", 5));

        assertEquals(10, ledger.total());
    }

    @Test
    void historyIsBoundedButTotalsSurvive() {
        CountLedger ledger = new CountLedger();
        for (int i = 0; i < 9000; i++) {
            ledger.putChunk(i, counts("minecraft:stone", 1));
        }
        ledger.recompute();

        assertTrue(ledger.chunkCount() < 9000, "chunk history should be capped");
        assertEquals(9000, ledger.total());
    }
    @Test
    void recomputeRebuildsTotalsFromChunks() {
        CountLedger ledger = new CountLedger();
        ledger.putChunk(1L, counts("minecraft:stone", 5));
        ledger.putChunk(2L, counts("minecraft:diamond_ore", 2));
        ledger.recompute();

        assertEquals(7, ledger.total());
        assertEquals(5, ledger.counts().get("minecraft:stone"));
        assertEquals(2, ledger.counts().get("minecraft:diamond_ore"));
    }

    @Test
    void totalsNeverGoNegative() {
        CountLedger ledger = new CountLedger();
        ledger.updateChunk(1L, counts("minecraft:stone", 1));
        ledger.dropChunk(1L, true);
        ledger.dropChunk(1L, true);

        assertEquals(0, ledger.total());
        assertEquals(0, ledger.counts().getOrDefault("minecraft:stone", 0));
    }

    @Test
    void clearResetsEverything() {
        CountLedger ledger = new CountLedger();
        ledger.updateChunk(1L, counts("minecraft:stone", 5));
        ledger.clear();

        assertEquals(0, ledger.total());
        assertEquals(0, ledger.chunkCount());
        assertEquals(0, ledger.counts().size());
    }
}
