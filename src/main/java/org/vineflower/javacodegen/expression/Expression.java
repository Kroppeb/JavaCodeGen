package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

public interface Expression {
	Type type();

	/**
	 * Renders without surrounding parentheses; use {@link #nested} for operands.
	 */
	void javaLike(StringBuilder builder);

	/**
	 * Whether this is a constant expression (JLS 15.29), which javac folds and treats specially,
	 * e.g. {@code while (1 < 2)} is an infinite loop for reachability.
	 */
	default boolean isConstant() {
		return false;
	}

	/**
	 * Whether this binds tighter than any operator, so it never needs parentheses as an operand.
	 */
	default boolean isAtomic() {
		return false;
	}

	/**
	 * Renders an operand. Parentheses don't change the bytecode, so anything non-atomic gets them.
	 */
	static void nested(Expression expression, StringBuilder builder) {
		if (expression.isAtomic()) {
			expression.javaLike(builder);
		} else {
			builder.append('(');
			expression.javaLike(builder);
			builder.append(')');
		}
	}

	static void arguments(Iterable<? extends Expression> arguments, StringBuilder builder) {
		builder.append('(');
		boolean first = true;
		for (Expression argument : arguments) {
			if (!first) {
				builder.append(", ");
			}
			first = false;
			argument.javaLike(builder);
		}
		builder.append(')');
	}

	default String toJava() {
		StringBuilder sb = new StringBuilder();
		javaLike(sb);
		return sb.toString();
	}
}
