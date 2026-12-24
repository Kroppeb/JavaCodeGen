package org.vineflower.javacodegen.statement;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Numbers labels in order of first use, so the same seed always renders the same source.
 */
public final class LabelIds {
	private static final Map<Breakable, Integer> IDS = new IdentityHashMap<>();

	private LabelIds() {
	}

	public static void reset() {
		IDS.clear();
	}

	static int of(Breakable breakable) {
		return IDS.computeIfAbsent(breakable, b -> IDS.size() + 1);
	}
}
