package com.notbrick.blissgems;

import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;

/** Runs tasks a number of server ticks later, once or repeatedly. */
final class Scheduler {
    static final class Task {
        private long due;
        private final int period;
        private final BooleanSupplier action;
        private boolean cancelled;

        private Task(long due, int period, BooleanSupplier action) {
            this.due = due;
            this.period = period;
            this.action = action;
        }

        void cancel() {
            cancelled = true;
        }
    }

    private static final PriorityQueue<Task> TASKS = new PriorityQueue<>(Comparator.comparingLong(task -> task.due));
    private static long now;

    static Task later(int ticks, Runnable action) {
        return add(new Task(now + Math.max(1, ticks), 0, () -> {
            action.run();
            return false;
        }));
    }

    /** Runs every period ticks until the action returns false or the task is cancelled. */
    static Task every(int period, BooleanSupplier action) {
        return add(new Task(now + 1, Math.max(1, period), action));
    }

    private static Task add(Task task) {
        TASKS.add(task);
        return task;
    }

    static void tick() {
        now++;
        while (!TASKS.isEmpty() && TASKS.peek().due <= now) {
            Task task = TASKS.poll();
            if (task.cancelled) {
                continue;
            }
            boolean again;
            try {
                again = task.action.getAsBoolean();
            } catch (RuntimeException e) {
                // One broken ability must not take the whole server down.
                BlissGems.LOG.error("A scheduled BlissGems task failed", e);
                continue;
            }
            if (again && task.period > 0 && !task.cancelled) {
                task.due = now + task.period;
                TASKS.add(task);
            }
        }
    }

    static void clear() {
        TASKS.clear();
    }
}
