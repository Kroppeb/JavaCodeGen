package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.vars.Var;

import java.util.List;
import java.util.stream.Stream;

/**
 * The pattern variables that a condition introduces where it's known to be true, or false (JLS 6.3.1).
 */
public final class Bindings {
	private Bindings() {
	}

	public static List<Var> when(boolean result, Expression condition) {
		return find(result, condition).toList();
	}

	private static Stream<Var> find(boolean result, Expression condition) {
		if (condition instanceof InstanceofExpression test && test.pattern() != null) {
			return result ? declaredBy(test.pattern()) : Stream.of();
		} else if (condition instanceof UnaryOperatorExpression unary && unary.operator() == UnaryOperatorExpression.Operator.NOT) {
			return find(!result, unary.inner());
		} else if (condition instanceof BooleanBinaryOperatorExpression binary && binary.op() == BooleanBinaryOperatorExpression.Operator.deciding(!result)) {
			return Stream.concat(find(result, binary.left()), find(result, binary.right()));
		}
		return Stream.of();
	}

	private static Stream<Var> declaredBy(Pattern pattern) {
		if (pattern instanceof Pattern.Binding binding) {
			return binding.var().name().equals(Var.UNNAMED) ? Stream.of() : Stream.of(binding.var());
		}
		return pattern instanceof Pattern.Deconstruction record ? record.components().stream().flatMap(Bindings::declaredBy) : Stream.of();
	}
}
