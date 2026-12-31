package org.vineflower.javacodegen;

import org.vineflower.javacodegen.expression.CastExpression;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.LambdaExpression;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.expression.MethodCallExpression;
import org.vineflower.javacodegen.expression.MethodReferenceExpression;
import org.vineflower.javacodegen.expression.NewClassExpression;
import org.vineflower.javacodegen.expression.NewListExpression;
import org.vineflower.javacodegen.expression.NewRecordExpression;
import org.vineflower.javacodegen.expression.SwitchExpression;
import org.vineflower.javacodegen.expression.TernaryExpression;
import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.SealedType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

/**
 * Which of the methods with the same name a call selects (JLS 15.12.2), for the parameter types of {@link #isSupported}.
 */
final class Overloads {
	private Overloads() {
	}

	/**
	 * Whether a method with such a parameter can be overloaded. Lists, functions and generic records or classes can't be:
	 * for those the selection also depends on the lambdas and type arguments that are inferred.
	 */
	static boolean isSupported(Type parameter) {
		Type base = parameter instanceof ArrayType array ? array.base() : parameter;
		return base instanceof PrimitiveTypes || base instanceof PrimitiveTypes.Boxed || base instanceof BasicType || base instanceof EnumType || base instanceof SealedType sealed && !sealed.isGeneric()
			|| base instanceof RecordType record && !record.isGeneric() || base instanceof ClassType declared && !declared.isGeneric()
			|| parameter instanceof TypeVariable;
	}

	static boolean isSupported(Members.Method method) {
		return method.parameters().stream().allMatch(parameter -> isSupported(parameter.type()));
	}

	/**
	 * Whether the methods can't be in the same class, because their parameters are the same after erasure.
	 */
	static boolean clash(List<Type> parameters, List<Type> other) {
		return erased(parameters).equals(erased(other));
	}

	private static List<Type> erased(List<Type> parameters) {
		return parameters.stream().map(type -> type instanceof TypeVariable variable ? erased(variable) : type).toList();
	}

	private static Type erased(TypeVariable variable) {
		return switch (variable.bound()) {
			case NONE -> BasicType.OBJECT;
			case NUMBER, NUMBER_AND_COMPARABLE -> BasicType.NUMBER;
			// different from all other parameter types
			case COMPARABLE -> new BasicType("Comparable");
		};
	}

	/**
	 * The type of an expression, or null when it depends on where the expression is used or on the types of its
	 * operands, so the caller has to cast it.
	 */
	static Type standaloneType(Expression argument) {
		boolean unknown = argument instanceof LiteralExpression literal && literal.value() == null
			|| argument instanceof TernaryExpression || argument instanceof SwitchExpression
			|| argument instanceof LambdaExpression || argument instanceof MethodReferenceExpression
			|| argument instanceof NewListExpression || argument instanceof NewRecordExpression record && record.type().isGeneric()
			|| argument instanceof NewClassExpression instance && instance.type().isGeneric();
		return unknown ? null : argument.type();
	}

	/**
	 * Casts arguments until the call selects this method. That can fail only for separate arguments of a varargs parameter.
	 *
	 * @param parameters the type each argument is for
	 * @param arguments  receives the casts
	 * @param order      the arguments in the order to cast them in
	 */
	static void castArguments(List<Members.Method> overloads, Members.Method target, List<Type> typeArguments, List<Type> parameters,
		List<Expression> arguments, List<Integer> order) {
		if (overloads.stream().filter(method -> acceptsCount(method, arguments.size())).count() == 1) {
			return;
		}
		List<Type> types = new ArrayList<>();
		for (int i = 0; i < arguments.size(); i++) {
			if (standaloneType(arguments.get(i)) == null) {
				arguments.set(i, new CastExpression(parameters.get(i), arguments.get(i)));
			}
			types.add(arguments.get(i).type());
		}
		for (int i : order) {
			if (selects(overloads, target, typeArguments, types)) {
				return;
			}
			if (!types.get(i).equals(parameters.get(i))) {
				arguments.set(i, new CastExpression(parameters.get(i), arguments.get(i)));
				types.set(i, parameters.get(i));
			}
		}
	}

	private static boolean acceptsCount(Members.Method method, int count) {
		return count == method.parameters().size() || method.varargs() && count >= method.parameters().size() - 1;
	}

	/**
	 * Whether a call with exactly the types of the parameters selects this method.
	 *
	 * @param typeArguments the ones written in the call
	 */
	static boolean isSelectable(List<Members.Method> overloads, MethodInstance instance, List<Type> typeArguments) {
		// a type argument can still be a generic record, and a cast to one keeps javac from inferring its type arguments
		return overloads.size() == 1 || instance.parameters().stream().allMatch(Overloads::isSupported)
			&& selects(overloads, instance.method(), typeArguments, instance.parameters());
	}

	/**
	 * @param overloads     every method of the class with this name, also the ones that can't be called here
	 * @param typeArguments the ones written in the call
	 */
	static boolean selects(List<Members.Method> overloads, Members.Method target, List<Type> typeArguments, List<Type> arguments) {
		if (overloads.size() == 1) {
			return true;
		}
		for (Phase phase : Phase.values()) {
			List<Members.Method> applicable = overloads.stream().filter(method -> phase.isApplicable(method, typeArguments, arguments)).toList();
			if (!applicable.isEmpty()) {
				return applicable.contains(target)
					&& applicable.stream().allMatch(other -> other == target || phase != Phase.VARIABLE_ARITY
						&& isMoreSpecific(target, other, typeArguments) && !isMoreSpecific(other, target, typeArguments));
			}
		}
		return false;
	}

	/**
	 * @param typeArguments only matter for constructors: those of a class are known here, those of a method aren't used
	 */
	private static boolean isMoreSpecific(Members.Method method, Members.Method other, List<Type> typeArguments) {
		List<Type> known = method.owner() instanceof ClassType && !method.isStatic() ? typeArguments : List.of();
		List<Type> from = parameters(method, known);
		List<Type> to = parameters(other, known);
		return allMatch(from, to, Overloads::isSubtype) && isInferable(from, to);
	}

	private enum Phase {
		STRICT,
		LOOSE,
		// two methods that are only applicable this way are taken as ambiguous
		VARIABLE_ARITY;

		boolean isApplicable(Members.Method method, List<Type> typeArguments, List<Type> arguments) {
			// a method that isn't generic ignores the type arguments
			if (!typeArguments.isEmpty() && !method.typeParameters().isEmpty()
				&& !Overloads.allMatch(method.typeParameters(), typeArguments, TypeVariable::isWithinBound)) {
				return false;
			}
			List<Type> parameters = parameters(method, typeArguments);
			if (this == VARIABLE_ARITY) {
				if (!method.varargs() || arguments.size() < parameters.size() - 1) {
					return false;
				}
				ArrayType last = (ArrayType) parameters.remove(parameters.size() - 1);
				while (parameters.size() < arguments.size()) {
					parameters.add(last.componentType());
				}
			}
			return allMatch(arguments, parameters, this == STRICT ? Overloads::isSubtype : Overloads::isLooseSubtype) && isInferable(arguments, parameters);
		}
	}

	/**
	 * The parameters with the type arguments filled in. Without those a type variable is one that is still to be
	 * inferred, named so it differs from the type variables of the calling method.
	 */
	private static List<Type> parameters(Members.Method method, List<Type> typeArguments) {
		Map<TypeVariable, Type> values = new HashMap<>();
		for (int i = 0; i < method.typeParameters().size(); i++) {
			TypeVariable variable = method.typeParameters().get(i);
			values.put(variable, typeArguments.isEmpty() ? new TypeVariable(INFERRED + variable.name(), variable.bound()) : typeArguments.get(i));
		}
		return new ArrayList<>(method.parameters().stream().map(parameter -> TypeVariable.substitute(parameter.type(), values)).toList());
	}

	private static final String INFERRED = "inferred ";

	/**
	 * Whether the types for each type variable still to be inferred have a common supertype within its bound: two
	 * different ones never have one that is comparable to itself.
	 */
	private static boolean isInferable(List<Type> from, List<Type> to) {
		Map<TypeVariable, Type> comparable = new HashMap<>();
		for (int i = 0; i < from.size(); i++) {
			if (to.get(i) instanceof TypeVariable variable && variable.name().startsWith(INFERRED) && variable.bound().isComparable()) {
				Type type = from.get(i) instanceof PrimitiveTypes primitive ? primitive.box() : from.get(i);
				Type other = comparable.putIfAbsent(variable, type);
				if (other != null && !other.equals(type)) {
					return false;
				}
			}
		}
		return true;
	}

	private static <T> boolean allMatch(List<T> from, List<Type> to, BiPredicate<T, Type> test) {
		if (from.size() != to.size()) {
			return false;
		}
		for (int i = 0; i < from.size(); i++) {
			if (!test.test(from.get(i), to.get(i))) {
				return false;
			}
		}
		return true;
	}

	private static boolean isSubtype(Type from, Type to) {
		if (from.equals(to)) {
			return true;
		} else if (from instanceof PrimitiveTypes primitive) {
			return to instanceof PrimitiveTypes wider && ExpressionCreator.isWidening(primitive, wider);
		} else if (to instanceof TypeVariable variable && variable.name().startsWith(INFERRED)) {
			// a class can be comparable to a supertype, so it isn't always a type argument itself
			return variable.accepts(from) || variable.bound() == TypeVariable.Bound.COMPARABLE && ClassType.of(from) instanceof ClassType declared && declared.isComparable();
		}
		return Type.isSubtype(from, to) || from instanceof ArrayType array && to instanceof ArrayType wider && isSubtype(array.componentType(), wider.componentType())
			// an int[] isn't a long[]
			&& !(array.componentType() instanceof PrimitiveTypes);
	}

	private static boolean isLooseSubtype(Type from, Type to) {
		Type converted = from instanceof PrimitiveTypes primitive ? primitive.box() : from instanceof PrimitiveTypes.Boxed boxed ? boxed.type() : from;
		return isSubtype(from, to) || isSubtype(converted, to);
	}
}
