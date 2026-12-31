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
			builder.append('"');
			((String) this.value).chars().forEach(c -> builder.append(c == '\'' ? "'" : escape((char) c)));
			builder.append('"');
		} else if (this.type instanceof PrimitiveTypes primitive) {
			switch (primitive) {
				case BYTE -> builder.append("(byte) ").append(this.value);
				case SHORT -> builder.append("(short) ").append(this.value);
				case CHAR -> builder.append('\'').append((char) this.value == '"' ? "\"" : escape((char) this.value)).append('\'');
				case LONG -> builder.append(this.value).append('L');
				case FLOAT, DOUBLE -> {
					double number = ((Number) this.value).doubleValue();
					String name = Double.isNaN(number) ? "NaN" : number == Double.POSITIVE_INFINITY ? "POSITIVE_INFINITY" : number == Double.NEGATIVE_INFINITY ? "NEGATIVE_INFINITY" : null;
					if (name != null) {
						builder.append(primitive.box().toJava()).append('.').append(name);
					} else {
						builder.append(this.value).append(primitive == PrimitiveTypes.FLOAT ? "F" : "");
					}
				}
				default -> builder.append(this.value);
			}
		}
	}

	/**
	 * A character as it's written in a char, string or text block literal.
	 */
	static String escape(char c) {
		return switch (c) {
			case '\b' -> "\\b";
			case '\t' -> "\\t";
			case '\n' -> "\\n";
			case '\f' -> "\\f";
			case '\r' -> "\\r";
			case '"', '\'', '\\' -> "\\" + c;
			// always three digits, as the next character can be a digit too
			default -> c < ' ' ? String.format("\\%03o", (int) c) : c < 127 ? String.valueOf(c) : String.format("\\u%04x", (int) c);
		};
	}
}
