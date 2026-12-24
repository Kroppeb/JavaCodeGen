package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

public record TernaryExpression(Expression condition, Expression ifTrue, Expression ifFalse, Type type) implements Expression {
	@Override
	public boolean isConstant() {
		return this.condition.isConstant() && this.ifTrue.isConstant() && this.ifFalse.isConstant();
	}

	@Override
	public void javaLike(StringBuilder builder) {
		Expression.nested(this.condition, builder);
		builder.append(" ? ");
		Expression.nested(this.ifTrue, builder);
		builder.append(" : ");
		Expression.nested(this.ifFalse, builder);
	}
}
