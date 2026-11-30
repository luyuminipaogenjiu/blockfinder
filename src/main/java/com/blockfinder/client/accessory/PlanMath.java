package com.blockfinder.client.accessory;

import java.util.List;

/**
 * Pure attribute math for the accessory plan, kept free of Minecraft types so it can be unit tested
 * without starting the game.
 */
public final class PlanMath {

    /** One item's contribution split by attribute operation. Percent values are percentage points. */
    public record Contribution(double flat, double basePercent, double totalPercent) {
    }

    private PlanMath() {
    }

    /**
     * Remove all current contributions from {@code currentValue}, then apply all recommended ones.
     *
     * <p>Minecraft applies: {@code (base + flat) * (1 + basePercent) * product(1 + totalPercent)}.
     * Undo order is total-percent, base-percent, flat; apply order is the reverse.</p>
     */
    public static double maxValue(double currentValue, List<Contribution> current,
                                  List<Contribution> best) {
        double currentFlat = 0.0;
        double currentBase = 0.0;
        double currentTotal = 1.0;
        for (Contribution contribution : current) {
            currentFlat += contribution.flat();
            currentBase += contribution.basePercent() / 100.0;
            currentTotal *= 1.0 + contribution.totalPercent() / 100.0;
        }
        double value = currentTotal == 0.0 ? currentValue : currentValue / currentTotal;
        value /= 1.0 + currentBase;
        value -= currentFlat;

        double bestFlat = 0.0;
        double bestBase = 0.0;
        double bestTotal = 1.0;
        for (Contribution contribution : best) {
            bestFlat += contribution.flat();
            bestBase += contribution.basePercent() / 100.0;
            bestTotal *= 1.0 + contribution.totalPercent() / 100.0;
        }
        return (value + bestFlat) * (1.0 + bestBase) * bestTotal;
    }

    /** Convenience for a single replaced item. */
    public static double maxValue(double currentValue, Contribution current, Contribution best) {
        return maxValue(currentValue, List.of(current), List.of(best));
    }
}
