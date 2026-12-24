package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

/**
 * An arithmetic, bitwise or shift operation, or string concatenation.
 */
public record BinaryOperatorExpression(Expression left, Expression right, Operator op, Type type) implements Expression {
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
		ADD("+"), SUB("-"), MUL("*"), DIV("/"), MOD("%"),
		AND("&"), OR("|"), XOR("^"),
		SHL("<<"), SHR(">>"), USHR(">>>");

		private final String symbol;

		Operator(String symbol) {
			this.symbol = symbol;
		}

		public String symbol() {
			return this.symbol;
		}

		public boolean isArithmetic() {
			return this.ordinal() <= MOD.ordinal();
		}

		public boolean isShift() {
			return this == SHL || this == SHR || this == USHR;
		}
	}
}
