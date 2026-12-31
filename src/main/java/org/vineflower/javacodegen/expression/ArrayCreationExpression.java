package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.ArrayType;

import java.util.List;

/**
 * {@code new T[length][]...}
 *
 * @param lengths of the first dimensions, at least one
 */
public record ArrayCreationExpression(ArrayType type, List<Expression> lengths) implements Expression {
	public ArrayCreationExpression(ArrayType type, Expression length) {
		this(type, List.of(length));
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("new ");
		this.type.base().javaLike(builder);
		for (Expression length : this.lengths) {
			builder.append('[');
			length.javaLike(builder);
			builder.append(']');
		}
		builder.append("[]".repeat(this.type.depth() - this.lengths.size()));
	}
}
