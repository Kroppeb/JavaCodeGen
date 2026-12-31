package org.vineflower.javacodegen.expression;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.types.ClassType;

import java.util.List;

/**
 * @param outer   the instance to create an inner class in, null to leave it out
 * @param diamond whether to leave out the type arguments of a generic class, for javac to infer
 */
public record NewClassExpression(ClassType type, @Nullable String outer, boolean diamond, List<Expression> arguments) implements Expression {
	@Override
	public void javaLike(StringBuilder builder) {
		if (this.outer != null) {
			builder.append(this.outer).append('.');
		}
		builder.append("new ");
		builder.append(this.outer == null ? this.type.name() : this.type.simpleName());
		if (this.diamond) {
			builder.append("<>");
		} else {
			this.type.typeArgumentsJavaLike(builder);
		}
		Expression.arguments(this.arguments, builder);
	}
}
