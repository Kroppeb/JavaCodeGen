package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;

public record BooleanBinaryOperatorExpression(Expression left, Expression right, Operator op) implements Expression {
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
		AND("&"), OR("|"), XOR("^"), ANDAND("&&"), OROR("||");

		private final String symbol;

		Operator(String symbol) {
			this.symbol = symbol;
		}

		/**
		 * The operator whose left operand decides the result, without the right one, when it has this value.
		 */
		public static Operator deciding(boolean left) {
			return left ? OROR : ANDAND;
		}
	}
}
