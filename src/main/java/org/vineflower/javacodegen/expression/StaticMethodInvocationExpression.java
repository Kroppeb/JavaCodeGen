package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

import java.util.List;
import java.util.stream.Collectors;

/**
 * @param typeArguments the ones to write out, mostly none
 * @param type the return type, null for void
 */
public record StaticMethodInvocationExpression(Type owner, List<Type> typeArguments, String name, List<? extends Expression> arguments, Type type) implements Expression {
	public StaticMethodInvocationExpression(Type owner, String name, List<? extends Expression> arguments, Type type) {
		this(owner, List.of(), name, arguments, type);
	}

	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		this.owner.javaLike(builder);
		builder.append('.');
		if (!this.typeArguments.isEmpty()) {
			builder.append('<').append(this.typeArguments.stream().map(Type::toJava).collect(Collectors.joining(", "))).append('>');
		}
		builder.append(this.name);
		Expression.arguments(this.arguments, builder);
	}
}
