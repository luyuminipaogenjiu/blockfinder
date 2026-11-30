package com.blockfinder.util;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Keeps only the {@code capacity} nearest items seen so far.
 *
 * <p>Used by the chunk scanner so a sweep no longer collects (and then fully sorts) tens of
 * thousands of positions: inserting is O(log k) and the final sort is O(k log k).</p>
 */
public final class NearestSelector<T> {

    private static final class Item<T> {
        final T value;
        final double distance;
        final long sequence;

        Item(T value, double distance, long sequence) {
            this.value = value;
            this.distance = distance;
            this.sequence = sequence;
        }
    }

    private final int capacity;
    private final PriorityQueue<Item<T>> heap;
    private long sequence;
    private int offered;

    public NearestSelector(int capacity) {
        this.capacity = Math.max(1, capacity);
        // Max-heap by distance: the farthest kept item is on top and gets evicted first.
        this.heap = new PriorityQueue<>((a, b) -> {
            int byDistance = Double.compare(b.distance, a.distance);
            return byDistance != 0 ? byDistance : Long.compare(b.sequence, a.sequence);
        });
    }

    public void offer(T value, double distance) {
        this.offered++;
        if (this.heap.size() < this.capacity) {
            this.heap.add(new Item<>(value, distance, this.sequence++));
            return;
        }
        Item<T> farthest = this.heap.peek();
        if (farthest != null && distance < farthest.distance) {
            this.heap.poll();
            this.heap.add(new Item<>(value, distance, this.sequence++));
        }
    }

    /** Nearest first. */
    public List<T> toSortedList() {
        List<Item<T>> items = new ArrayList<>(this.heap);
        items.sort((a, b) -> {
            int byDistance = Double.compare(a.distance, b.distance);
            return byDistance != 0 ? byDistance : Long.compare(a.sequence, b.sequence);
        });
        List<T> values = new ArrayList<>(items.size());
        for (Item<T> item : items) {
            values.add(item.value);
        }
        return values;
    }

    public int size() {
        return this.heap.size();
    }

    /** How many items were offered in total, including the ones that were dropped. */
    public int offered() {
        return this.offered;
    }

    public int capacity() {
        return this.capacity;
    }
}
