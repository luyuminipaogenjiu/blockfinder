package com.blockfinder.client.accessory;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlanMathTest {

    private static final double EPS = 1.0e-6;

    @Test
    void flatOnly() {
        assertEquals(105.0, PlanMath.maxValue(100.0,
                List.of(new PlanMath.Contribution(10, 0, 0)),
                List.of(new PlanMath.Contribution(15, 0, 0))), EPS);
    }

    @Test
    void totalPercentIsRemovedBeforeAddingOld() {
        // 100 is 110% of 90.909..., then +20% again.
        assertEquals(109.0909090909, PlanMath.maxValue(100.0,
                List.of(new PlanMath.Contribution(0, 0, 10)),
                List.of(new PlanMath.Contribution(0, 0, 20))), EPS);
    }

    @Test
    void basePercentScalesOnlyBaseValue() {
        assertEquals(110.0, PlanMath.maxValue(100.0,
                List.of(new PlanMath.Contribution(0, 0, 0)),
                List.of(new PlanMath.Contribution(0, 10, 0))), EPS);
    }

    @Test
    void mixedSlotsRemoveAllThenAddAll() {
        // Undo 10% total: 100 / 1.1; undo flat 5; then add flat 5 and 20% total.
        assertEquals(109.0909090909, PlanMath.maxValue(100.0,
                List.of(new PlanMath.Contribution(5, 0, 0), new PlanMath.Contribution(0, 0, 10)),
                List.of(new PlanMath.Contribution(5, 0, 0), new PlanMath.Contribution(0, 0, 20))), EPS);
    }

    @Test
    void noChangeKeepsValue() {
        assertEquals(100.0, PlanMath.maxValue(100.0, List.of(), List.of()), EPS);
        assertEquals(100.0, PlanMath.maxValue(100.0,
                List.of(new PlanMath.Contribution(5, 0, 10)),
                List.of(new PlanMath.Contribution(5, 0, 10))), EPS);
    }

    @Test
    void flatAndPercentOnSameItem() {
        // 100 = (90 + 10) * 1.0; best (15 flat, 10% total) => (80 + 15) * 1.1 = 104.5.
        assertEquals(115.5, PlanMath.maxValue(100.0,
                List.of(new PlanMath.Contribution(10, 0, 0)),
                List.of(new PlanMath.Contribution(15, 0, 10))), EPS);
    }

    @Test
    void singleItemOverloadMatchesList() {
        PlanMath.Contribution current = new PlanMath.Contribution(5, 0, 10);
        PlanMath.Contribution best = new PlanMath.Contribution(8, 0, 15);
        assertEquals(PlanMath.maxValue(120.0, List.of(current), List.of(best)),
                PlanMath.maxValue(120.0, current, best), EPS);
    }
}
