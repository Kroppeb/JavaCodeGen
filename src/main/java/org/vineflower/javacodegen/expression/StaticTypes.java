package org.vineflower.javacodegen.expression;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.ListType;
import org.vineflower.javacodegen.types.MapType;
import org.vineflower.javacodegen.types.OptionalType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.WildcardType;
import org.vineflower.javacodegen.vars.FinalType;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The type javac gives an expression that isn't assigned to anything with a type, as in {@code var x = expression}.
 */
public final class StaticTypes {
	private static final List<Type> BY_PROMOTION = List.of(PrimitiveTypes.INT, PrimitiveTypes.LONG, PrimitiveTypes.FLOAT, PrimitiveTypes.DOUBLE);

	// javac rejects a var when there's a lambda or method reference in a block of a switch in its initializer:
	// "lambda expression needs an explicit target-type"
	private static final Pattern FUNCTION_IN_SWITCH = Pattern.compile("(?s)switch \\(.*(\\) -> |::)");

	private StaticTypes() {
	}

	/**
	 * @return null when it isn't known, or when there is none, like for a lambda
	 */
	public static @Nullable Type ofInitializer(Expression expression) {
		return FUNCTION_IN_SWITCH.matcher(expression.toJava()).find() ? null : of(expression);
	}

	private static @Nullable Type of(Expression expression) {
		if (expression instanceof LambdaExpression || expression instanceof AnonymousClassExpression || expression instanceof MethodReferenceExpression) {
			return null;
		} else if (expression instanceof IntersectionCastExpression) {
			// the intersection
			return null;
		} else if (expression instanceof LiteralExpression literal) {
			return literal.value() == null ? null : literal.type();
		} else if (expression instanceof VariableExpression variable) {
			return variable.var().finalType() == FinalType.IMPLICIT_FINAL && !variable.var().isField() ? null : variable.type();
		} else if (expression instanceof NewRecordExpression record) {
			return record.diamond() ? null : record.type();
		} else if (expression instanceof NewClassExpression instance) {
			return instance.diamond() ? null : instance.type();
		} else if (expression instanceof NewListExpression) {
			// an ArrayList
			return null;
		} else if (expression instanceof NewMapExpression) {
			// the class
			return null;
		} else if (expression instanceof StaticMethodInvocationExpression call && call.typeArguments().isEmpty()
			&& (call.type() instanceof ListType || call.type() instanceof MapType || call.type() instanceof OptionalType)) {
			// List.of, Map.of and Optional.of infer it from their arguments
			return null;
		} else if (expression instanceof AssignExpression assignment && assignment.type() instanceof FunctionalType) {
			// javac rejects x = y = () -> 3 for a var too
			return null;
		} else if (expression instanceof TernaryExpression ternary) {
			return ofTernary(of(ternary.ifTrue()), of(ternary.ifFalse()));
		} else if (expression instanceof SwitchExpression choice) {
			List<Type> types = choice.cases().stream().map(SwitchExpression.Case::value).filter(Objects::nonNull).map(StaticTypes::of).distinct().toList();
			return types.size() == 1 && types.get(0) != null && !WildcardType.isIn(types.get(0)) ? types.get(0) : null;
		}
		return expression.type();
	}

	private static @Nullable Type ofTernary(@Nullable Type ifTrue, @Nullable Type ifFalse) {
		if (ifTrue == null || ifFalse == null) {
			return null;
		} else if (ifTrue.equals(ifFalse)) {
			// two captured types have a least upper bound of their own
			return WildcardType.isIn(ifTrue) ? null : ifTrue;
		}
		// of the smaller types, a constant can fit in the other one
		int promoted = Math.max(BY_PROMOTION.indexOf(ifTrue), BY_PROMOTION.indexOf(ifFalse));
		return BY_PROMOTION.contains(ifTrue) && BY_PROMOTION.contains(ifFalse) ? BY_PROMOTION.get(promoted) : null;
	}
}
