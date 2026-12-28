package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.PrimitiveTypes;

import java.util.Objects;
import java.util.stream.Stream;

/**
 * An expression created for a primitive type can still have a boxed static type, as unboxing is implicit.
 */
public final class Boxing {
	private Boxing() {
	}

	/**
	 * Whether the static type is the boxed one. A ternary or switch only unboxes its results when
	 * one of them is primitive.
	 */
	public static boolean isBoxed(Expression expression) {
		return isChoice(expression)
			? results(expression).allMatch(Boxing::isBoxed)
			: expression.type() instanceof PrimitiveTypes.Boxed;
	}

	/**
	 * For an argument of a method that is overloaded for both primitives and Object. The overload for a
	 * switch depends on each of its results, so it's ambiguous when only some are boxed.
	 */
	public static Expression overloadedArgument(PrimitiveTypes type, Expression argument) {
		return argument instanceof SwitchExpression && hasBoxedResult(argument) ? new CastExpression(type, argument) : argument;
	}

	private static boolean hasBoxedResult(Expression expression) {
		return isChoice(expression)
			? results(expression).anyMatch(Boxing::hasBoxedResult)
			: expression.type() instanceof PrimitiveTypes.Boxed;
	}

	private static boolean isChoice(Expression expression) {
		return expression instanceof TernaryExpression || expression instanceof SwitchExpression;
	}

	private static Stream<Expression> results(Expression choice) {
		return choice instanceof TernaryExpression ternary
			? Stream.of(ternary.ifTrue(), ternary.ifFalse())
			: ((SwitchExpression) choice).cases().stream().map(SwitchExpression.Case::value).filter(Objects::nonNull);
	}
}
