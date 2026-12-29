package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.RecordType;

import java.util.List;

/**
 * @param diamond whether to leave out the type arguments of a generic record, for javac to infer
 */
public record NewRecordExpression(RecordType type, boolean diamond, List<Expression> arguments) implements Expression {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("new ");
		if (this.diamond) {
			builder.append(this.type.name()).append("<>");
		} else {
			this.type.javaLike(builder);
		}
		Expression.arguments(this.arguments, builder);
	}
}
