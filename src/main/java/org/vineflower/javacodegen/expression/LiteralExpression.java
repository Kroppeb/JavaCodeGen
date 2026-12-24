package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;

/**
 * A literal of a primitive type or String, or {@code null} for any reference type.
 * byte and short have no literals; they render as a cast int literal.
 */
public record LiteralExpression(Type type, Object value) implements Expression {
	public LiteralExpression {
		assert value == null ? !(type instanceof PrimitiveTypes) : type instanceof PrimitiveTypes || type == BasicType.STRING;
	}

	@Override
	public boolean isConstant() {
		return this.value != null;
	}

	@Override
	public boolean isAtomic() {
		// a negative literal behind a unary minus would turn into a decrement
		return this.type != PrimitiveTypes.BYTE && this.type != PrimitiveTypes.SHORT && !String.valueOf(this.value).startsWith("-");
	}

	@Override
	public void javaLike(StringBuilder builder) {
		if (this.value == null) {
			builder.append("null");
		} else if (this.type == BasicType.STRING) {
			builder.append('"').append(this.value).append('"');
		} else if (this.type instanceof PrimitiveTypes primitive) {
			switch (primitive) {
				case BYTE -> builder.append("(byte) ").append(this.value);
				case SHORT -> builder.append("(short) ").append(this.value);
				case CHAR -> builder.append('\'').append(this.value).append('\'');
				case LONG -> builder.append(this.value).append('L');
				case FLOAT -> builder.append(this.value).append('F');
				default -> builder.append(this.value);
			}
		}
	}
}
