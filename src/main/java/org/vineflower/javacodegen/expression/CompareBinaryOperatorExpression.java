package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;

public record CompareBinaryOperatorExpression(Expression left, Expression right, Operator op) implements Expression {
	@Override
	public Type type() {
		return PrimitiveTypes.BOOLEAN;
	}

	@Override
	public boolean isConstant() {
		return this.left.isConstant() && this.right.isConstant();
	}

	@Override
	public void javaLike(StringBuilder builder) {
		Expression.nested(this.left, builder);
		builder.append(' ').append(this.op.symbol).append(' ');
		Expression.nested(this.right, builder);
	}

	public enum Operator {
		GE(">="), GT(">"), LE("<="), LT("<"), EQ("=="), NE("!=");

		private final String symbol;

		Operator(String symbol) {
			this.symbol = symbol;
		}

		public boolean isEquality() {
			return this == EQ || this == NE;
		}
	}
}
