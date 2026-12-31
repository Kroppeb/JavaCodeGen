package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.WildcardType;

import java.util.Objects;
import java.util.function.Predicate;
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
			? hasGenericResult(expression) || results(expression).allMatch(Boxing::isBoxed)
			: expression.type() instanceof PrimitiveTypes.Boxed;
	}

	/**
	 * For an argument of a method that is overloaded for both primitives and Object. The overload for a
	 * switch depends on each of its results, so it's ambiguous when only some are boxed.
	 */
	public static Expression overloadedArgument(PrimitiveTypes type, Expression argument) {
		boolean ambiguous = argument instanceof SwitchExpression && hasBoxedResult(argument) || isChoice(argument) && hasGenericResult(argument)
			|| hasBinding(argument) && hasBoxedResult(argument);
		if (!ambiguous) {
			return argument;
		}
		// javac doesn't cast a switch with only null as its results to a primitive
		boolean isNull = !anyResult(argument, result -> !(result instanceof LiteralExpression literal && literal.value() == null));
		return new CastExpression(isNull ? type.box() : type, argument);
	}

	/**
	 * For an argument of this type for the overload with Object. A ternary with a pattern variable can fit a primitive one too.
	 * A cast doesn't tell javac the type arguments of a {@code new ArrayList<>()} in it, so not to a list.
	 */
	public static Expression objectArgument(Type type, Expression argument) {
		return hasBinding(argument) ? new CastExpression(type instanceof PrimitiveTypes.Boxed ? type : BasicType.OBJECT, argument) : argument;
	}

	/**
	 * Whether a result is a call of a method that returns a type variable. javac goes by that declared type when it
	 * decides whether a ternary or switch is a primitive (JLS 15.25), so {@code b ? 1 : this.<Integer>method1()} isn't.
	 * An element of a {@code List<? extends Integer>} has a type variable for the wildcard.
	 */
	private static boolean hasGenericResult(Expression expression) {
		return anyResult(expression, result -> result instanceof MethodCallExpression call && call.returnsTypeVariable()
			// Collections.max and min
			|| result instanceof StaticMethodInvocationExpression library && library.owner() == BasicType.COLLECTIONS
			|| result instanceof InstanceMethodInvocationExpression member && WildcardType.isIn(member.instance().type()));
	}

	/**
	 * Whether this holds for the expression, or for a ternary or switch, for any of its results.
	 */
	public static boolean anyResult(Expression expression, Predicate<Expression> test) {
		return isChoice(expression) ? results(expression).anyMatch(result -> anyResult(result, test)) : test.test(expression);
	}

	/**
	 * Whether a result can read a pattern variable of the condition. javac doesn't know its type yet when it decides
	 * whether the ternary is a primitive, so {@code o instanceof Integer i ? i : 1} isn't.
	 */
	private static boolean hasBinding(Expression expression) {
		return isChoice(expression) && results(expression).anyMatch(Boxing::hasBinding)
			|| expression instanceof TernaryExpression ternary
			&& !(Bindings.when(true, ternary.condition()).isEmpty() && Bindings.when(false, ternary.condition()).isEmpty());
	}

	private static boolean hasBoxedResult(Expression expression) {
		return anyResult(expression, result -> result.type() instanceof PrimitiveTypes.Boxed);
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
