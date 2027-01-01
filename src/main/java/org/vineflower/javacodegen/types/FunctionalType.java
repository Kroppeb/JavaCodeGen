package org.vineflower.javacodegen.types;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A functional interface from {@code java.util} or {@code java.lang}.
 *
 * @param typeArguments empty for an interface that isn't generic
 * @param parameters    the types of the lambda parameters, for a wildcard its bound (JLS 9.9)
 * @param returnType    likewise, null for void
 * @param thrown        the checked exceptions that the method declares, none for an interface of the library
 */
public record FunctionalType(String name, List<Type> typeArguments, String method, List<Type> parameters, Type returnType, List<Type> thrown) implements Type {
	public FunctionalType(String name, List<Type> typeArguments, String method, List<Type> parameters, Type returnType) {
		this(name, typeArguments, method, parameters, returnType, List.of());
	}

	private FunctionalType(String name, String method, List<Type> parameters, Type returnType) {
		this(name, List.of(), method, parameters, returnType);
	}

	public static final FunctionalType RUNNABLE = new FunctionalType("Runnable", "run", List.of(), null);
	public static final FunctionalType INT_UNARY_OPERATOR = new FunctionalType("IntUnaryOperator", "applyAsInt", List.of(PrimitiveTypes.INT), PrimitiveTypes.INT);
	public static final FunctionalType INT_BINARY_OPERATOR = new FunctionalType("IntBinaryOperator", "applyAsInt", List.of(PrimitiveTypes.INT, PrimitiveTypes.INT), PrimitiveTypes.INT);
	public static final FunctionalType INT_PREDICATE = new FunctionalType("IntPredicate", "test", List.of(PrimitiveTypes.INT), PrimitiveTypes.BOOLEAN);
	public static final FunctionalType INT_CONSUMER = new FunctionalType("IntConsumer", "accept", List.of(PrimitiveTypes.INT), null);
	public static final List<FunctionalType> VALUE_TYPES = List.of(
		new FunctionalType("IntSupplier", "getAsInt", List.of(), PrimitiveTypes.INT),
		INT_UNARY_OPERATOR,
		INT_BINARY_OPERATOR,
		new FunctionalType("LongSupplier", "getAsLong", List.of(), PrimitiveTypes.LONG),
		new FunctionalType("LongUnaryOperator", "applyAsLong", List.of(PrimitiveTypes.LONG), PrimitiveTypes.LONG),
		new FunctionalType("DoubleSupplier", "getAsDouble", List.of(), PrimitiveTypes.DOUBLE),
		new FunctionalType("DoubleUnaryOperator", "applyAsDouble", List.of(PrimitiveTypes.DOUBLE), PrimitiveTypes.DOUBLE),
		new FunctionalType("BooleanSupplier", "getAsBoolean", List.of(), PrimitiveTypes.BOOLEAN),
		INT_PREDICATE
	);

	public static final List<FunctionalType> ALL = Stream.concat(Stream.of(RUNNABLE), VALUE_TYPES.stream()).toList();

	/**
	 * An Object with a method of its own, which only an anonymous class can have.
	 */
	public static FunctionalType object(String method, List<Type> parameters, Type returnType, List<Type> thrown) {
		return new FunctionalType("Object", List.of(), method, parameters, returnType, thrown);
	}

	public static FunctionalType supplier(Type result) {
		return new FunctionalType("Supplier", List.of(result), "get", List.of(), bound(result));
	}

	public static FunctionalType consumer(Type parameter) {
		return new FunctionalType("Consumer", List.of(parameter), "accept", List.of(bound(parameter)), null);
	}

	public static FunctionalType predicate(Type parameter) {
		return new FunctionalType("Predicate", List.of(parameter), "test", List.of(bound(parameter)), PrimitiveTypes.BOOLEAN);
	}

	public static FunctionalType unaryOperator(Type type) {
		return new FunctionalType("UnaryOperator", List.of(type), "apply", List.of(type), type);
	}

	public static FunctionalType function(Type parameter, Type result) {
		return new FunctionalType("Function", List.of(parameter, result), "apply", List.of(bound(parameter)), bound(result));
	}

	public static FunctionalType biFunction(Type first, Type second, Type result) {
		return new FunctionalType("BiFunction", List.of(first, second, result), "apply", List.of(bound(first), bound(second)), bound(result));
	}

	public static FunctionalType biConsumer(Type first, Type second) {
		return new FunctionalType("BiConsumer", List.of(first, second), "accept", List.of(bound(first), bound(second)), null);
	}

	public static FunctionalType toIntFunction(Type parameter) {
		return new FunctionalType("ToIntFunction", List.of(parameter), "applyAsInt", List.of(bound(parameter)), PrimitiveTypes.INT);
	}

	public static FunctionalType binaryOperator(Type type) {
		return new FunctionalType("BinaryOperator", List.of(type), "apply", List.of(type, type), type);
	}

	public static FunctionalType intFunction(Type result) {
		return new FunctionalType("IntFunction", List.of(result), "apply", List.of(PrimitiveTypes.INT), bound(result));
	}

	public static FunctionalType comparator(Type type) {
		return new FunctionalType("Comparator", List.of(type), "compare", List.of(type, type), PrimitiveTypes.INT);
	}

	private static Type bound(Type argument) {
		return argument instanceof WildcardType wildcard && wildcard.bound() != null ? wildcard.bound() : argument;
	}

	/**
	 * Whether a value of this type is a function or has functions in it. An iterator counts as one, as it can be an instance of a generated class.
	 */
	public static boolean isIn(Type type) {
		return type instanceof FunctionalType || IterableType.isIterator(type) || type instanceof ArrayType array && array.base() instanceof FunctionalType;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
		if (!this.typeArguments.isEmpty()) {
			builder.append('<').append(this.typeArguments.stream().map(Type::toJava).collect(Collectors.joining(", "))).append('>');
		}
	}
}
