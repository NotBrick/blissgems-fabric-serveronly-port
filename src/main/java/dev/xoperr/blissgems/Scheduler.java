package dev.xoperr.blissgems;

import java.util.Comparator;
import java.util.PriorityQueue;

/** Runs tasks a number of server ticks later. */
final class Scheduler {
    private record Task(long due, Runnable action) {}

    private static final PriorityQueue<Task> TASKS = new PriorityQueue<>(Comparator.comparingLong(Task::due));
    private static long now;

    static void later(int ticks, Runnable action) {
        TASKS.add(new Task(now + Math.max(1, ticks), action));
    }

    static void tick() {
        now++;
        while (!TASKS.isEmpty() && TASKS.peek().due() <= now) {
            TASKS.poll().action().run();
        }
    }

    static void clear() {
        TASKS.clear();
    }
}
