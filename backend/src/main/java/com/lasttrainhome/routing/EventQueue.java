package com.lasttrainhome.routing;

import java.util.Arrays;

/**
 * A priority queue for searches, implemented as a binary heap of numbers.
 *
 * <p>An entry's elapsed time, rank and vertex are packed into one long, in this order from the
 * highest bits. So comparing two numbers compares the elapsed times first, then the ranks and then
 * the vertices, and an entry needs no object of its own.
 */
final class EventQueue {

    /** Enough for the 172,800 seconds of the longest time window, which is two days. */
    static final int TIME_BITS = 18;
    /** Boardings and time to spare, see {@link Dijkstra}. */
    private static final int RANK_BITS = TIME_BITS + 3;
    private static final int VERTEX_BITS = 63 - TIME_BITS - RANK_BITS;

    static final int MOST_VERTICES = 1 << VERTEX_BITS;

    private long[] heap = new long[1024];
    private int size;

    static long entry(int elapsed, int rank, int vertex) {
        return (long) elapsed << RANK_BITS + VERTEX_BITS | (long) rank << VERTEX_BITS | vertex;
    }

    static int elapsed(long entry) {
        return (int) (entry >>> RANK_BITS + VERTEX_BITS);
    }

    static int rank(long entry) {
        return (int) (entry >>> VERTEX_BITS) & (1 << RANK_BITS) - 1;
    }

    static int vertex(long entry) {
        return (int) entry & MOST_VERTICES - 1;
    }

    boolean isEmpty() {
        return size == 0;
    }

    void clear() {
        size = 0;
    }

    void add(long entry) {
        if (size == heap.length) {
            heap = Arrays.copyOf(heap, 2 * size);
        }
        int position = size++;
        while (position > 0) {
            int parent = (position - 1) / 2;
            if (heap[parent] <= entry) {
                break;
            }
            heap[position] = heap[parent];
            position = parent;
        }
        heap[position] = entry;
    }

    /** Removes the smallest entry. The queue must not be empty. */
    long remove() {
        long smallest = heap[0];
        long last = heap[--size];
        int position = 0;
        while (2 * position + 1 < size) {
            int child = 2 * position + 1;
            if (child + 1 < size && heap[child + 1] < heap[child]) {
                child++;
            }
            if (last <= heap[child]) {
                break;
            }
            heap[position] = heap[child];
            position = child;
        }
        heap[position] = last;
        return smallest;
    }
}
