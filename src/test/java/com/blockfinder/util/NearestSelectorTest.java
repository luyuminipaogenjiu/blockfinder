package com.blockfinder.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NearestSelectorTest {

    @Test
    void keepsOnlyTheNearestItems() {
        NearestSelector<String> selector = new NearestSelector<>(3);
        selector.offer("e", 5.0);
        selector.offer("b", 1.0);
        selector.offer("i", 9.0);
        selector.offer("c", 2.0);
        selector.offer("g", 7.0);

        assertEquals(3, selector.size());
        assertEquals(5, selector.offered());
        assertEquals(List.of("b", "c", "e"), selector.toSortedList());
    }

    @Test
    void smallerCapacityWorks() {
        NearestSelector<Integer> selector = new NearestSelector<>(1);
        selector.offer(1, 10.0);
        selector.offer(2, 4.0);
        selector.offer(3, 8.0);
        assertEquals(List.of(2), selector.toSortedList());
    }

    @Test
    void equalDistanceKeepsTheEarlierItem() {
        NearestSelector<String> selector = new NearestSelector<>(1);
        selector.offer("first", 3.0);
        selector.offer("second", 3.0);
        assertEquals(List.of("first"), selector.toSortedList());
    }

    @Test
    void returnsNearestFirst() {
        NearestSelector<Integer> selector = new NearestSelector<>(10);
        for (int i = 0; i < 10; i++) {
            selector.offer(i, 10.0 - i);
        }
        List<Integer> sorted = selector.toSortedList();
        assertEquals(10, sorted.size());
        assertEquals(List.of(9, 8, 7, 6, 5, 4, 3, 2, 1, 0), sorted);
    }

    @Test
    void capacityIsAtLeastOne() {
        NearestSelector<String> selector = new NearestSelector<>(0);
        selector.offer("only", 1.0);
        assertEquals(1, selector.capacity());
        assertEquals(List.of("only"), selector.toSortedList());
    }

    @Test
    void handlesLargeInputWithoutDuplicates() {
        NearestSelector<Integer> selector = new NearestSelector<>(50);
        for (int i = 0; i < 5000; i++) {
            selector.offer(i, i);
        }
        List<Integer> sorted = selector.toSortedList();
        assertEquals(50, sorted.size());
        assertEquals(0, sorted.get(0));
        assertEquals(49, sorted.get(49));
        assertTrue(sorted.get(0) < sorted.get(49));
    }
}
