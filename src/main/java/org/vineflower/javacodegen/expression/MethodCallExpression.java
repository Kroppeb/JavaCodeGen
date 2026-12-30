package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

import java.util.List;
import java.util.stream.Collectors;

/**
 * A call of a method of the generated class itself or one of its records.
 *
 * @param owner         {@code this} or a class name
 * @param qualified     whether the owner is needed without type arguments too
 * @param typeArguments the ones to write out, empty when javac infers them or the method isn't generic
 * @param type          the return type, null for void
 * @param returnsTypeVariable whether the method declares a type variable as its return type
 */
public record MethodCallExpression(String owner, boolean qualified, List<Type> typeArguments, String name, List<Expression> arguments, Type type, boolean returnsTypeVariable) implements Expression {
	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		if (!this.typeArguments.isEmpty()) {
			builder.append(this.owner).append(".<")
				.append(this.typeArguments.stream().map(Type::toJava).collect(Collectors.joining(", "))).append('>');
		} else if (this.qualified) {
			builder.append(this.owner).append('.');
		}
		builder.append(this.name);
		Expression.arguments(this.arguments, builder);
	}
}
