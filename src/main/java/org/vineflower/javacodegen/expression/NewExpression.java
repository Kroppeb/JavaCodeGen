package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

import java.util.List;

public record NewExpression(Type type, List<? extends Expression> arguments) implements Expression {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("new ");
		this.type.javaLike(builder);
		Expression.arguments(this.arguments, builder);
	}
}
