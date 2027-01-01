package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.vars.Var;

/**
 * The calls of recursive methods in the body of one. Each has a smaller depth than the body itself, and is only reached
 * when that is positive. Not in a function or class in the body: another call could still have that one, with its larger depth.
 */
final class Recursion {
	static final String DEPTH_PARAMETER = "depth";
	static final int MAX_DEPTH = 3;
	// more would make the number of calls explode, as they can be in loops
	private static final int MAX_CALLS = 2;

	private final Var depth;
	private final boolean guarded;
	private int calls = 0;

	/**
	 * @param guarded whether the body starts with a check of the depth, so the calls don't need one
	 */
	Recursion(Var depth, boolean guarded) {
		this.depth = depth;
		this.guarded = guarded;
	}

	/**
	 * The parameter for how deep a method can still call itself, null for a method that isn't recursive.
	 */
	static @Nullable Var depthOf(Members.Method method) {
		return method.parameters().stream().filter(parameter -> parameter.name().equals(DEPTH_PARAMETER)).findFirst().orElse(null);
	}

	Var depth() {
		return this.depth;
	}

	boolean isGuarded() {
		return this.guarded;
	}

	boolean canCall() {
		return this.calls < MAX_CALLS;
	}

	void addCall() {
		this.calls++;
	}
}
