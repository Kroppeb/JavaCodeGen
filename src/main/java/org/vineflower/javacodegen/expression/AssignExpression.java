package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

/**
 * {@code target = value}, or {@code target op= value} when {@code op} isn't null.
 */
public record AssignExpression(Expression target, BinaryOperatorExpression.Operator op, Expression value) implements Expression {
	@Override
	public Type type() {
		return this.target.type();
	}

	@Override
	public void javaLike(StringBuilder builder) {
		this.target.javaLike(builder);
		builder.append(' ');
		if (this.op != null) {
			builder.append(this.op.symbol());
		}
		builder.append("= ");
		Expression.nested(this.value, builder);
	}
}
