package com.lasttrainhome.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.PriorityQueue;
import java.util.Random;
import org.junit.jupiter.api.Test;

class EventQueueTest {

    @Test
    void keepsTheLargestValuesOfEveryPart() {
        int rank = (1 << 21) - 1;
        int vertex = EventQueue.MOST_VERTICES - 1;
        long entry = EventQueue.entry(2 * 86_400, rank, vertex);
        assertTrue(entry > 0);
        assertEquals(2 * 86_400, EventQueue.elapsed(entry));
        assertEquals(rank, EventQueue.rank(entry));
        assertEquals(vertex, EventQueue.vertex(entry));
    }

    @Test
    void comparesTheTimeThenTheRankThenTheVertex() {
        int rank = (1 << 21) - 1;
        int vertex = EventQueue.MOST_VERTICES - 1;
        assertTrue(EventQueue.entry(1, rank, vertex) < EventQueue.entry(2, 0, 0));
        assertTrue(EventQueue.entry(1, 1, vertex) < EventQueue.entry(1, 2, 0));
        assertTrue(EventQueue.entry(1, 1, 1) < EventQueue.entry(1, 1, 2));
    }

    @Test
    void givesTheSameOrderAsTheLibrarysQueue() {
        Random random = new Random(7);
        EventQueue queue = new EventQueue();
        PriorityQueue<Long> reference = new PriorityQueue<>();
        for (int step = 0; step < 50_000; step++) {
            // More is added than removed at first, so the heap has to grow. Few values give many ties.
            if (reference.isEmpty() || random.nextInt(50_000) > step) {
                long entry = EventQueue.entry(random.nextInt(200), random.nextInt(4), random.nextInt(50));
                queue.add(entry);
                reference.add(entry);
            } else {
                assertEquals(reference.remove(), queue.remove());
            }
        }
        while (!reference.isEmpty()) {
            assertEquals(reference.remove(), queue.remove());
        }
        assertTrue(queue.isEmpty());
    }
}
