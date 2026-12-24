package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.ArrayType;

/**
 * {@code new T[length][]...}
 */
public record ArrayCreationExpression(ArrayType type, Expression length) implements Expression {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("new ");
		this.type.base().javaLike(builder);
		builder.append('[');
		this.length.javaLike(builder);
		builder.append(']');
		builder.append("[]".repeat(this.type.depth() - 1));
	}
}
