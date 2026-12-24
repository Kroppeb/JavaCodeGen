package org.vineflower.javacodegen.config;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Multiplies the weight of a feature in a given context. Written as {@code "finally > switch > throw" = 0}:
 * <ul>
 *     <li>{@code >} separates nesting: each part is a construct inside the one before it, not
 *     necessarily directly. The last part is what's being chosen.</li>
 *     <li>{@code &} combines what has to hold for one construct: its kind ({@link Frame} or chosen
 *     {@link Feature}) and the options decided for it. {@code "switch.enum & switch.empty"} is an
 *     empty enum switch, whichever of the two is decided last.</li>
 * </ul>
 *
 * @param ancestors for each enclosing part, the keys its construct needs
 * @param last      the keys of the last part; the rule applies to choosing one of them when the
 *                  others are already decided for the same construct
 */
public record Rule(List<Set<String>> ancestors, Set<String> last, double multiplier) {
	public static Rule parse(String selector, double multiplier) {
		if (multiplier < 0) {
			throw new IllegalArgumentException("Rule multiplier must not be negative: " + selector);
		}
		List<Set<String>> parts = Arrays.stream(selector.split(">"))
			.map(part -> Set.of(Arrays.stream(part.split("&")).map(String::trim).toArray(String[]::new)))
			.toList();
		for (Set<String> part : parts) {
			for (String key : part) {
				if (!Frame.isKey(key) && !Feature.isKey(key)) {
					throw new IllegalArgumentException("Unknown frame or feature in rule " + selector + ": '" + key + "'");
				}
			}
		}
		Set<String> last = parts.get(parts.size() - 1);
		if (!last.stream().allMatch(Feature::isKey)) {
			// it describes the construct being chosen: the feature and its options
			throw new IllegalArgumentException("The last part of a rule can only name features: " + selector);
		}
		return new Rule(parts.subList(0, parts.size() - 1), last, multiplier);
	}

	/**
	 * @param frames for each frame, outermost first, its key and the options decided for it
	 */
	public boolean matches(Feature feature, List<Set<String>> frames) {
		if (!this.last.contains(feature.key())) {
			return false;
		}
		if (this.last.size() > 1) {
			// the other options have to be on the construct the feature is chosen for
			if (frames.isEmpty()) {
				return false;
			}
			Set<String> current = frames.get(frames.size() - 1);
			for (String key : this.last) {
				if (!key.equals(feature.key()) && !current.contains(key)) {
					return false;
				}
			}
		}
		int next = 0;
		for (Set<String> frame : frames) {
			if (next < this.ancestors.size() && frame.containsAll(this.ancestors.get(next))) {
				next++;
			}
		}
		return next == this.ancestors.size();
	}
}
