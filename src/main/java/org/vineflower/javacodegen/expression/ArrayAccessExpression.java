package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.Type;

public record ArrayAccessExpression(Expression array, Expression index) implements Expression {
	@Override
	public Type type() {
		return ((ArrayType) this.array.type()).componentType();
	}

	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		Expression.nested(this.array, builder);
		builder.append('[');
		this.index.javaLike(builder);
		builder.append(']');
	}
}
