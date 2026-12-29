package org.vineflower.javacodegen.types;

import java.util.List;
import java.util.stream.Stream;

/**
 * A non-generic functional interface from {@code java.util.function} or {@code java.lang}.
 *
 * @param parameters the types of the lambda parameters
 * @param returnType null for void
 */
public record FunctionalType(String name, String method, List<PrimitiveTypes> parameters, PrimitiveTypes returnType) implements Type {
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

	/**
	 * Whether a value of this type is a function or has functions in it.
	 */
	public static boolean isIn(Type type) {
		return type instanceof FunctionalType || type instanceof ArrayType array && array.base() instanceof FunctionalType;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
	}
}
