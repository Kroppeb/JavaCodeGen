package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

public record StaticFieldAccessExpression(Type target, String fieldName, Type type) implements Expression {
	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		this.target.javaLike(builder);
		builder.append('.').append(this.fieldName);
	}
}
