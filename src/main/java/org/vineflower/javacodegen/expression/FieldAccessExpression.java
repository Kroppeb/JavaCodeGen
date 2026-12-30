package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

/**
 * {@code instance.field}
 */
public record FieldAccessExpression(Expression instance, String fieldName, Type type) implements Expression {
	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		Expression.nested(this.instance, builder);
		builder.append('.').append(this.fieldName);
	}
}
