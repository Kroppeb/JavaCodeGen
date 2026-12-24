package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

import java.util.List;

/**
 * @param type the return type, null for void
 */
public record InstanceMethodInvocationExpression(Expression instance, String name, List<? extends Expression> arguments, Type type) implements Expression {
	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		Expression.nested(this.instance, builder);
		builder.append('.').append(this.name);
		Expression.arguments(this.arguments, builder);
	}
}
