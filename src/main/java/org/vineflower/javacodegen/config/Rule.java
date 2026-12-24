package org.vineflower.javacodegen.config;

import java.util.Arrays;
import java.util.List;

/**
 * Multiplies the weight of {@code feature} while the generator is inside all of {@code ancestors},
 * in that order, with any number of other frames in between.
 * <p>
 * Written as {@code "finally > switch > throw" = 0}.
 */
public record Rule(List<Frame> ancestors, Feature feature, double multiplier) {
	public static Rule parse(String selector, double multiplier) {
		if (multiplier < 0) {
			throw new IllegalArgumentException("Rule multiplier must not be negative: " + selector);
		}
		List<String> parts = Arrays.stream(selector.split(">")).map(String::trim).toList();
		if (parts.stream().anyMatch(String::isEmpty)) {
			throw new IllegalArgumentException("Malformed rule: " + selector);
		}
		List<Frame> ancestors = parts.subList(0, parts.size() - 1).stream().map(Frame::byKey).toList();
		return new Rule(ancestors, Feature.byKey(parts.get(parts.size() - 1)), multiplier);
	}

	/**
	 * @param stack the frames from outermost to innermost
	 */
	public boolean matches(Feature feature, List<Frame> stack) {
		if (feature != this.feature) {
			return false;
		}
		int next = 0;
		for (Frame frame : stack) {
			if (next < this.ancestors.size() && this.ancestors.get(next) == frame) {
				next++;
			}
		}
		return next == this.ancestors.size();
	}
}
