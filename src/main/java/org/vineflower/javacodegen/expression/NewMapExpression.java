package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.MapType;

import java.util.List;

/**
 * {@code new TreeMap<>(arguments)}.
 *
 * @param implementation the name of the class
 * @param explicit       whether to write the type arguments, which are needed where javac has no type to infer them from
 */
public record NewMapExpression(MapType type, String implementation, boolean explicit, List<? extends Expression> arguments) implements Expression {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("new ").append(this.implementation).append('<');
		if (this.explicit) {
			this.type.key().javaLike(builder);
			builder.append(", ");
			this.type.value().javaLike(builder);
		}
		builder.append('>');
		Expression.arguments(this.arguments, builder);
	}
}
