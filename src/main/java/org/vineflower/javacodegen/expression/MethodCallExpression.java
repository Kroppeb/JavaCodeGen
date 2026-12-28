package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

import java.util.List;

/**
 * A call of a method of the generated class itself.
 *
 * @param type the return type, null for void
 */
public record MethodCallExpression(String name, List<Expression> arguments, Type type) implements Expression {
	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
		Expression.arguments(this.arguments, builder);
	}
}
