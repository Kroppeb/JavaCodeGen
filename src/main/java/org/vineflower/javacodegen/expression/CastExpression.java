package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;

public record CastExpression(Type type, Expression expression) implements Expression {
	@Override
	public boolean isConstant() {
		return (this.type instanceof PrimitiveTypes || this.type == BasicType.STRING) && this.expression.isConstant();
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append('(');
		this.type.javaLike(builder);
		builder.append(") ");
		Expression.nested(this.expression, builder);
	}
}
