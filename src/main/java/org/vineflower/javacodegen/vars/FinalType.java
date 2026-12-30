package org.vineflower.javacodegen.vars;

public enum FinalType {
	FINAL(true),
	/**
	 * Declared final with a constant initializer, which makes reading it a constant expression (JLS 4.12.4).
	 */
	CONSTANT(true),
	NOT_FINAL(false),
	/**
	 * Never assigned. It can also have a narrower static type than the one of the {@link Var}: a multi-catch
	 * parameter, or a {@code var} for a new ArrayList.
	 */
	IMPLICIT_FINAL(true);

	private final boolean isFinal;

	FinalType(boolean isFinal) {
		this.isFinal = isFinal;
	}

	public boolean isFinal() {
		return isFinal;
	}

	/**
	 * Whether the declaration has the modifier.
	 */
	public boolean isDeclared() {
		return this == FINAL || this == CONSTANT;
	}
}
