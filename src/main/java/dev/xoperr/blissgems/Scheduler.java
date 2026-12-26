package dev.xoperr.blissgems;

import java.util.ArrayList;
import java.util.List;

/** Runs tasks a number of server ticks later. */
final class Scheduler {
    private record Task(long due, Runnable action) {}

    private static final List<Task> TASKS = new ArrayList<>();
    private static long now;

    static void later(int ticks, Runnable action) {
        TASKS.add(new Task(now + Math.max(1, ticks), action));
    }

    static void tick() {
        now++;
        List<Task> due = TASKS.stream().filter(task -> task.due() <= now).toList();
        TASKS.removeAll(due);
        due.forEach(task -> task.action().run());
    }

    static void clear() {
        TASKS.clear();
    }
}
