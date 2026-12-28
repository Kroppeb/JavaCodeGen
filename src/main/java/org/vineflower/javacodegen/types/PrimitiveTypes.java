package org.vineflower.javacodegen.types;

import org.jetbrains.annotations.Nullable;

public enum PrimitiveTypes implements Type {
	BOOLEAN("boolean", "Boolean"),
	BYTE("byte", "Byte"),
	CHAR("char", "Character"),
	SHORT("short", "Short"),
	INT("int", "Integer"),
	LONG("long", "Long"),
	FLOAT("float", "Float"),
	DOUBLE("double", "Double"),
	;

	private final String primitiveName;
	private final Boxed boxed;

	PrimitiveTypes(String primitive, String boxed) {
		this.primitiveName = primitive;
		this.boxed = new Boxed(boxed, this);
	}

	public Boxed box() {
		return this.boxed;
	}

	/**
	 * @return the primitive type of a primitive or boxed type, null for any other
	 */
	public static @Nullable PrimitiveTypes unboxed(Type type) {
		return type instanceof Boxed boxed ? boxed.type : type instanceof PrimitiveTypes primitive ? primitive : null;
	}

	public boolean isNumeric() {
		return this != BOOLEAN;
	}

	/**
	 * Types the bitwise and shift operators accept.
	 */
	public boolean isIntegral() {
		return this == BYTE || this == CHAR || this == SHORT || this == INT || this == LONG;
	}

	/**
	 * Types usable as array index or as the selector of a non-pattern switch.
	 */
	public boolean promotesToInt() {
		return this == BYTE || this == CHAR || this == SHORT || this == INT;
	}

	/**
	 * The type of a unary or binary numeric operation on this type alone.
	 */
	public PrimitiveTypes promoted() {
		return this.promotesToInt() ? INT : this;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.primitiveName);
	}

	public record Boxed(String name, PrimitiveTypes type) implements Type {

		@Override
		public void javaLike(StringBuilder builder) {
			builder.append(this.name);
		}
	}
}
