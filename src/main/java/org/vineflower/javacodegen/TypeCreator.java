package org.vineflower.javacodegen;

import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;

import java.util.Random;

public final class TypeCreator {
	private final Random random;

	public TypeCreator(Random random) {
		this.random = random;
	}


	public Type createType() {
		return switch (this.random.nextInt(23)) {
			case 0, 1, 2, 3, 4, 5, 6, 7, 8, 9 -> this.createPrimitiveType();
			case 10 -> this.createPrimitiveType(); //.Box();
			case 11, 12 -> this.createArrayType();
			case 13, 14, 15 -> BasicType.OBJECT;
			case 16, 17, 18, 19 -> BasicType.STRING;
			case 20, 21, 22 -> BasicType.ELEMENT_TYPE;
			default -> throw new IllegalStateException();
		};
	}

	/**
	 * Whether {@link ExpressionCreator} can create values of this type other than {@code null}.
	 */
	boolean isCreatable(Type type) {
		if (type instanceof ArrayType array) {
			return this.isCreatable(array.base());
		}
		return type instanceof PrimitiveTypes
			|| type instanceof PrimitiveTypes.Boxed
			|| type == BasicType.STRING
			|| type == BasicType.OBJECT
			|| type == BasicType.ELEMENT_TYPE
			|| type instanceof BasicType basic && basic.isException();
	}

	public ArrayType createArrayType() {
		return (ArrayType) ArrayType.ofDepth(this.createType(), Math.max(1, this.random.nextInt(4)));
	}

	public Type createNumericalType() {
		return switch (this.random.nextInt(10)) {
			case 0, 1, 2, 3, 4, 5, 6, 7, 9 -> this.createNumericalPrimitiveType();
			case 8 -> this.createNumericalPrimitiveType();// .Box();
			default -> throw new IllegalStateException();
		};
	}


	public PrimitiveTypes createPrimitiveType() {
		return switch (this.random.nextInt(20)) {
			case 0, 1, 2, 3, 4, 5 -> PrimitiveTypes.INT;
			case 6, 7, 8, 9 -> PrimitiveTypes.LONG;
			case 10, 11, 12, 13 -> PrimitiveTypes.FLOAT;
			case 14, 15 -> PrimitiveTypes.DOUBLE;
			case 16 -> PrimitiveTypes.BOOLEAN;
			case 17 -> PrimitiveTypes.BYTE;
			case 18 -> PrimitiveTypes.CHAR;
			case 19 -> PrimitiveTypes.SHORT;
			default -> throw new IllegalStateException();
		};
	}

	PrimitiveTypes createNumericalPrimitiveType() {
		return switch (this.random.nextInt(20)) {
			case 0, 1, 2, 3, 4, 5 -> PrimitiveTypes.INT;
			case 6, 7, 8, 9 -> PrimitiveTypes.LONG;
			case 10, 11, 12, 13 -> PrimitiveTypes.FLOAT;
			case 14, 15, 16, 17 -> PrimitiveTypes.DOUBLE;
			case 18, 19 -> PrimitiveTypes.SHORT;
			default -> throw new IllegalStateException();
		};
	}
}
