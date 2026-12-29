package org.vineflower.javacodegen;

import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.Type;

import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

public final class TypeCreator {
	private final Random random;
	private final FeatureSelector selector;
	private final List<RecordType> records;

	/**
	 * @param records a live view of the records declared so far
	 */
	public TypeCreator(Random random, FeatureSelector selector, List<RecordType> records) {
		this.random = random;
		this.selector = selector;
		this.records = records;
	}


	public Type createType() {
		if (this.selector.canChoose(Feature.LAMBDA_VALUE, Feature.METHOD_REFERENCE) && this.selector.maybe(Feature.FUNCTIONAL)) {
			return FunctionalType.ALL.get(this.random.nextInt(FunctionalType.ALL.size()));
		}
		return this.createType(this::createType);
	}

	/**
	 * Without functions: an Object field can hold a record, so a function in it could end up calling itself.
	 */
	Type createComponentType() {
		return this.createType(this::createComponentType);
	}

	private Type createType(Supplier<Type> element) {
		if (!this.records.isEmpty() && this.random.nextInt(6) == 0) {
			return this.records.get(this.random.nextInt(this.records.size()));
		}
		return switch (this.random.nextInt(23)) {
			case 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10 -> this.maybeBox(this.createPrimitiveType());
			case 11, 12 -> this.createArrayType(element.get());
			case 13, 14, 15 -> this.selector.canChoose(Feature.NUMBER) && this.random.nextBoolean() ? BasicType.NUMBER : BasicType.OBJECT;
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
			|| type instanceof RecordType
			|| type instanceof FunctionalType
			|| type == BasicType.STRING
			|| type == BasicType.OBJECT
			|| type == BasicType.NUMBER
			|| type == BasicType.ELEMENT_TYPE
			|| type instanceof BasicType basic && basic.isException();
	}

	public ArrayType createArrayType() {
		return this.createArrayType(this.createType());
	}

	private ArrayType createArrayType(Type element) {
		return (ArrayType) ArrayType.ofDepth(element, Math.max(1, this.random.nextInt(4)));
	}

	public Type createNumericalType() {
		this.random.nextInt(10); // keeps the programs of older seeds
		return this.maybeBox(this.createNumericalPrimitiveType());
	}

	private Type maybeBox(PrimitiveTypes type) {
		return this.selector.maybe(Feature.BOXED) ? type.box() : type;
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
