package org.vineflower.javacodegen.config;

/**
 * At most {@code max} occurrences of {@code counter} anywhere inside a single {@code frame}.
 * The counter is a feature key or {@link Feature#JUMP_OUT} (any break, continue, return or throw).
 * Counting includes lambda bodies inside the frame, even though those compile to separate methods.
 * <p>
 * Written as {@code "finally.jumpOut" = 1}.
 */
public record Limit(Frame frame, String counter, int max) {
	public static Limit parse(String key, int max) {
		int dot = key.indexOf('.');
		if (dot < 0) {
			throw new IllegalArgumentException("Limit must look like <frame>.<counter>: " + key);
		}
		String counter = key.substring(dot + 1);
		if (!Feature.isCounter(counter)) {
			throw new IllegalArgumentException("Unknown limit counter: " + counter);
		}
		if (max < 0) {
			throw new IllegalArgumentException("Limit must not be negative: " + key);
		}
		return new Limit(Frame.byKey(key.substring(0, dot)), counter, max);
	}

	public boolean counts(Feature feature) {
		return this.counter.equals(feature.key()) || (this.counter.equals(Feature.JUMP_OUT) && feature.isJumpOut());
	}
}
