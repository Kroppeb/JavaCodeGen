package org.vineflower.javacodegen.config;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A construct the generator is currently inside of. Rules and limits match on these.
 */
public enum Frame {
	LABEL("label"),
	IF("if"),
	ELSE("else"),
	WHILE("while"),
	FOR("for"),
	FOREACH("foreach"),
	SWITCH("switch"),
	TRY("try"),
	CATCH("catch"),
	FINALLY("finally"),
	SYNC("sync"),
	LAMBDA("lambda"),
	SWITCH_EXPRESSION("switchExpr"),
	;

	private static final Map<String, Frame> BY_KEY = Arrays.stream(values())
		.collect(Collectors.toUnmodifiableMap(Frame::key, Function.identity()));

	private final String key;

	Frame(String key) {
		this.key = key;
	}

	public String key() {
		return this.key;
	}

	public static Frame byKey(String key) {
		Frame frame = BY_KEY.get(key);
		if (frame == null) {
			throw new IllegalArgumentException("Unknown frame: " + key + ", expected one of " + BY_KEY.keySet());
		}
		return frame;
	}
}
