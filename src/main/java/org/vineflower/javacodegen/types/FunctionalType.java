package org.vineflower.javacodegen.types;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A functional interface from {@code java.util.function} or {@code java.lang}.
 *
 * @param typeArguments empty for an interface that isn't generic
 * @param parameters    the types of the lambda parameters
 * @param returnType    null for void
 */
public record FunctionalType(String name, List<Type> typeArguments, String method, List<Type> parameters, Type returnType) implements Type {
	private FunctionalType(String name, String method, List<Type> parameters, Type returnType) {
		this(name, List.of(), method, parameters, returnType);
	}

	public static final FunctionalType RUNNABLE = new FunctionalType("Runnable", "run", List.of(), null);
	public static final List<FunctionalType> VALUE_TYPES = List.of(
		new FunctionalType("IntSupplier", "getAsInt", List.of(), PrimitiveTypes.INT),
		new FunctionalType("IntUnaryOperator", "applyAsInt", List.of(PrimitiveTypes.INT), PrimitiveTypes.INT),
		new FunctionalType("IntBinaryOperator", "applyAsInt", List.of(PrimitiveTypes.INT, PrimitiveTypes.INT), PrimitiveTypes.INT),
		new FunctionalType("LongSupplier", "getAsLong", List.of(), PrimitiveTypes.LONG),
		new FunctionalType("LongUnaryOperator", "applyAsLong", List.of(PrimitiveTypes.LONG), PrimitiveTypes.LONG),
		new FunctionalType("DoubleSupplier", "getAsDouble", List.of(), PrimitiveTypes.DOUBLE),
		new FunctionalType("DoubleUnaryOperator", "applyAsDouble", List.of(PrimitiveTypes.DOUBLE), PrimitiveTypes.DOUBLE),
		new FunctionalType("BooleanSupplier", "getAsBoolean", List.of(), PrimitiveTypes.BOOLEAN),
		new FunctionalType("IntPredicate", "test", List.of(PrimitiveTypes.INT), PrimitiveTypes.BOOLEAN)
	);

	public static final List<FunctionalType> ALL = Stream.concat(Stream.of(RUNNABLE), VALUE_TYPES.stream()).toList();

	public static FunctionalType supplier(Type result) {
		return new FunctionalType("Supplier", List.of(result), "get", List.of(), result);
	}

	public static FunctionalType consumer(Type parameter) {
		return new FunctionalType("Consumer", List.of(parameter), "accept", List.of(parameter), null);
	}

	public static FunctionalType predicate(Type parameter) {
		return new FunctionalType("Predicate", List.of(parameter), "test", List.of(parameter), PrimitiveTypes.BOOLEAN);
	}

	public static FunctionalType unaryOperator(Type type) {
		return new FunctionalType("UnaryOperator", List.of(type), "apply", List.of(type), type);
	}

	public static FunctionalType function(Type parameter, Type result) {
		return new FunctionalType("Function", List.of(parameter, result), "apply", List.of(parameter), result);
	}

	public static FunctionalType biFunction(Type first, Type second, Type result) {
		return new FunctionalType("BiFunction", List.of(first, second, result), "apply", List.of(first, second), result);
	}

	public static FunctionalType toIntFunction(Type parameter) {
		return new FunctionalType("ToIntFunction", List.of(parameter), "applyAsInt", List.of(parameter), PrimitiveTypes.INT);
	}

	/**
	 * Whether a value of this type is a function or has functions in it.
	 */
	public static boolean isIn(Type type) {
		return type instanceof FunctionalType || type instanceof ArrayType array && array.base() instanceof FunctionalType;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
		if (!this.typeArguments.isEmpty()) {
			builder.append('<').append(this.typeArguments.stream().map(Type::toJava).collect(Collectors.joining(", "))).append('>');
		}
	}
}
