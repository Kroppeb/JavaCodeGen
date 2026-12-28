package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.ArrayType;

import java.util.List;

/**
 * {@code new T[]{a, b}}
 */
public record ArrayInitializerExpression(ArrayType type, List<Expression> elements) implements Expression {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("new ");
		this.type.javaLike(builder);
		builder.append('{');
		for (int i = 0; i < this.elements.size(); i++) {
			if (i > 0) {
				builder.append(", ");
			}
			this.elements.get(i).javaLike(builder);
		}
		builder.append('}');
	}
}
