package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;

public record UnaryOperatorExpression(Expression inner, Operator operator) implements Expression {
	@Override
	public Type type() {
		if (this.operator.changesValue()) {
			return this.inner.type();
		}
		return this.operator == Operator.NOT ? PrimitiveTypes.BOOLEAN : PrimitiveTypes.unboxed(this.inner.type()).promoted();
	}

	@Override
	public boolean isConstant() {
		return !this.operator.changesValue() && this.inner.isConstant();
	}

	@Override
	public void javaLike(StringBuilder builder) {
		if (this.operator.postfix) {
			Expression.nested(this.inner, builder);
			builder.append(this.operator.symbol);
		} else {
			builder.append(this.operator.symbol);
			Expression.nested(this.inner, builder);
		}
	}

	public enum Operator {
		NOT("!"),
		NEGATE("-"),
		BITWISE_NOT("~"),
		PRE_INCREMENT("++"),
		PRE_DECREMENT("--"),
		POST_INCREMENT("++", true),
		POST_DECREMENT("--", true);

		private final String symbol;
		private final boolean postfix;

		Operator(String symbol, boolean postfix) {
			this.symbol = symbol;
			this.postfix = postfix;
		}

		Operator(String symbol) {
			this(symbol, false);
		}

		public boolean changesValue() {
			return this.ordinal() >= PRE_INCREMENT.ordinal();
		}
	}
}
