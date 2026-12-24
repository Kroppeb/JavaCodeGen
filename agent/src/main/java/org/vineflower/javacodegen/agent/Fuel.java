package org.vineflower.javacodegen.agent;

import java.util.ArrayList;
import java.util.List;

/**
 * Runtime side of {@link FuelAgent}: instrumented code calls into this. Single-threaded by design,
 * generated code doesn't start threads.
 */
public final class Fuel {
	// checking the clock on every tick would dominate the run time
	private static final int CLOCK_INTERVAL = 1024;
	private static long remaining;
	private static long used;
	private static long deadline;
	private static boolean exhausted;
	private static boolean tooSlow;
	private static final List<String> TRACE = new ArrayList<>();

	private Fuel() {
	}

	/**
	 * @param budget         ticks before the run counts as not terminating
	 * @param deadlineNanos  {@link System#nanoTime()} after which the run counts as too slow; fuel only
	 *                       counts iterations, not the work in them, like a string growing every iteration
	 */
	public static void reset(long budget, long deadlineNanos) {
		remaining = budget;
		used = 0;
		deadline = deadlineNanos;
		exhausted = false;
		tooSlow = false;
		TRACE.clear();
	}

	/**
	 * Called on every back-edge and method entry.
	 */
	public static void tick() {
		// stays exhausted: a finally or catch (Throwable) block that swallows the error can't keep looping
		if (exhausted || remaining-- <= 0) {
			exhausted = true;
			throw new FuelExhausted();
		}
		if (++used % CLOCK_INTERVAL == 0 && System.nanoTime() > deadline) {
			exhausted = true;
			tooSlow = true;
			throw new FuelExhausted();
		}
	}

	/**
	 * Called on entry of non-synthetic methods.
	 */
	public static void enter(String method) {
		tick();
		TRACE.add(method);
	}

	public static long used() {
		return used;
	}

	/**
	 * Whether the fuel ran out at some point, even if the error was caught afterwards.
	 */
	public static boolean exhausted() {
		return exhausted;
	}

	/**
	 * Whether the run was stopped by the deadline rather than by running out of fuel.
	 */
	public static boolean tooSlow() {
		return tooSlow;
	}

	public static List<String> trace() {
		return List.copyOf(TRACE);
	}
}
