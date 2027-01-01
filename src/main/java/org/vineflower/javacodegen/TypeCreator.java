package org.vineflower.javacodegen;

import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.EntryType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.IterableType;
import org.vineflower.javacodegen.types.ListType;
import org.vineflower.javacodegen.types.MapType;
import org.vineflower.javacodegen.types.OptionalType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.SealedType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;
import org.vineflower.javacodegen.types.WildcardType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;
import java.util.stream.Stream;

public final class TypeCreator {
	// each level can double the size of a value, and javac's time to infer the types in it grows faster than that
	private static final int MAX_NESTING = 1;

	private final Random random;
	private final FeatureSelector selector;
	private final Members members;
	private final List<RecordType> records;
	// the type parameters of the method being generated
	private List<TypeVariable> typeVariables = List.of();

	TypeCreator(Random random, FeatureSelector selector, Members members) {
		this.random = random;
		this.selector = selector;
		this.members = members;
		this.records = members.records();
	}


	void setTypeVariables(List<TypeVariable> typeVariables) {
		this.typeVariables = typeVariables;
	}

	List<TypeVariable> typeVariables() {
		return this.typeVariables;
	}

	public Type createType() {
		if (!this.typeVariables.isEmpty() && this.random.nextInt(4) == 0) {
			return this.pick(this.typeVariables);
		}
		if (this.selector.maybe(Feature.GENERIC)) {
			List<RecordType> generic = this.records.stream().filter(RecordType::isGeneric).toList();
			if (!generic.isEmpty() && this.random.nextInt(3) == 0) {
				return this.withTypeArguments(this.pick(generic));
			}
			SealedType sealed = this.members.genericSealed();
			if (sealed != null && this.random.nextInt(3) == 0) {
				return this.withTypeArguments(sealed);
			}
			List<ClassType> genericClasses = this.members.classes().stream().filter(declaration -> !declaration.isReifiable()).map(NestedClass::type).toList();
			if (!genericClasses.isEmpty() && this.random.nextInt(3) == 0) {
				return this.withTypeArguments(this.pick(genericClasses));
			}
			if (this.selector.canChoose(Feature.ITERATOR) && this.random.nextInt(8) == 0) {
				return IterableType.iterator(this.createValueTypeArgument());
			}
			if (this.selector.maybe(Feature.MAP)) {
				return this.createMapType();
			}
			if (this.selector.maybe(Feature.OPTIONAL)) {
				return new OptionalType(this.createValueTypeArgument());
			}
			boolean functions = this.selector.canChoose(Feature.LAMBDA_VALUE, Feature.METHOD_REFERENCE) && this.selector.canChoose(Feature.FUNCTIONAL);
			return functions && this.random.nextInt(3) == 0 ? this.createGenericFunctionalType() : this.createListType();
		}
		return this.createElementType();
	}

	public ListType createListType() {
		if (this.selector.maybe(Feature.GENERIC_WILDCARD)) {
			return new ListType(switch (this.random.nextInt(4)) {
				case 0 -> WildcardType.UNBOUNDED;
				case 1 -> this.createSuperWildcard();
				default -> this.createExtendsWildcard();
			});
		}
		return new ListType(this.createTypeArgument());
	}

	public MapType createMapType() {
		Type key = switch (this.random.nextInt(4)) {
			case 0, 1 -> BasicType.STRING;
			case 2 -> this.createEnumType();
			default -> this.selector.canChoose(Feature.BOXED) ? this.createPrimitiveType().box() : BasicType.STRING;
		};
		return new MapType(key, this.random.nextInt(4) == 0 ? new ListType(this.createValueTypeArgument()) : this.createValueTypeArgument());
	}

	private Type createSuperWildcard() {
		return new WildcardType(WildcardType.Kind.SUPER, this.createValueTypeArgument());
	}

	/**
	 * Not of a final class like Integer, so that what is read from it has exactly the type of the bound.
	 */
	private Type createExtendsWildcard() {
		List<Type> bounds = new ArrayList<>(this.typeVariables);
		if (this.selector.canChoose(Feature.NUMBER)) {
			bounds.add(BasicType.NUMBER);
		}
		return bounds.isEmpty() ? WildcardType.UNBOUNDED : new WildcardType(WildcardType.Kind.EXTENDS, this.pick(bounds));
	}

	/**
	 * A type that this type argument of a list can stand for, itself when it isn't a wildcard.
	 */
	Type createContained(Type argument) {
		if (!(argument instanceof WildcardType wildcard)) {
			return argument;
		}
		boolean same = this.random.nextBoolean();
		return switch (wildcard.kind()) {
			case UNBOUNDED -> this.createValueTypeArgument();
			case EXTENDS -> !same && wildcard.bound() == BasicType.NUMBER && this.selector.canChoose(Feature.BOXED)
				? this.createNumberType() : wildcard.bound();
			case SUPER -> same ? wildcard.bound()
				: Type.isNumber(wildcard.bound()) && this.random.nextBoolean() ? BasicType.NUMBER : BasicType.OBJECT;
		};
	}

	private Type createNumberType() {
		return this.createNumericalPrimitiveType().box();
	}

	private FunctionalType createGenericFunctionalType() {
		return switch (this.random.nextInt(7)) {
			case 0 -> FunctionalType.supplier(this.createResultTypeArgument());
			case 1 -> FunctionalType.consumer(this.createParameterTypeArgument());
			case 2 -> FunctionalType.predicate(this.createParameterTypeArgument());
			case 3 -> FunctionalType.unaryOperator(this.createTypeArgument());
			case 4 -> FunctionalType.function(this.createParameterTypeArgument(), this.createResultTypeArgument());
			case 5 -> FunctionalType.biFunction(this.createParameterTypeArgument(), this.createParameterTypeArgument(), this.createResultTypeArgument());
			default -> FunctionalType.toIntFunction(this.createParameterTypeArgument());
		};
	}

	private Type createParameterTypeArgument() {
		return this.selector.maybe(Feature.GENERIC_WILDCARD) ? this.createSuperWildcard() : this.createTypeArgument();
	}

	private Type createResultTypeArgument() {
		if (this.selector.maybe(Feature.GENERIC_WILDCARD) && this.createExtendsWildcard() instanceof WildcardType wildcard && wildcard.bound() != null) {
			return wildcard;
		}
		return this.createTypeArgument();
	}

	/**
	 * Without functions, as a function in a list could end up calling itself. A list in it has no wildcards, as javac
	 * can't always infer the type arguments of lists of those.
	 */
	private Type createTypeArgument() {
		return this.random.nextInt(12) == 0 ? new ListType(this.createTypeArgument()) : this.createValueTypeArgument();
	}

	/**
	 * Also without lists: a type argument of a record or method can end up in an Object, see {@link #createComponentType}.
	 */
	public Type createValueTypeArgument() {
		return this.createValueTypeArgument(MAX_NESTING);
	}

	/**
	 * @param nesting how many generic records and classes can still be nested in each other
	 */
	private Type createValueTypeArgument(int nesting) {
		if (!this.typeVariables.isEmpty() && this.random.nextInt(3) == 0) {
			return this.pick(this.typeVariables);
		}
		if (this.members.sealed() != null && this.random.nextInt(8) == 0) {
			return this.members.sealed();
		}
		if (this.members.genericSealed() != null && nesting > 0 && this.random.nextInt(8) == 0) {
			return this.withTypeArguments(this.members.genericSealed(), nesting - 1);
		}
		List<ClassType> classes = this.classes().filter(type -> nesting > 0 || !type.isGeneric()).toList();
		if (!classes.isEmpty() && this.random.nextInt(8) == 0) {
			return this.withTypeArguments(this.pick(classes), nesting - 1);
		}
		int kind = this.random.nextInt(11);
		if (kind < 6 && this.selector.canChoose(Feature.BOXED)) {
			return this.createPrimitiveType().box();
		} else if (kind < 8) {
			return BasicType.STRING;
		} else if (kind == 8) {
			return this.selector.canChoose(Feature.NUMBER) && this.random.nextBoolean() ? BasicType.NUMBER : BasicType.OBJECT;
		} else if (!this.records.isEmpty()) {
			List<RecordType> candidates = nesting > 0 ? this.records : this.plainRecords();
			if (!candidates.isEmpty()) {
				return this.withTypeArguments(this.pick(candidates), nesting - 1);
			}
		}
		return this.createEnumType();
	}

	/**
	 * A type argument for this type parameter, within its bound.
	 */
	Type createTypeArgumentFor(TypeVariable parameter) {
		return this.createTypeArgumentFor(parameter, MAX_NESTING);
	}

	private Type createTypeArgumentFor(TypeVariable parameter, int nesting) {
		if (parameter.bound() == TypeVariable.Bound.NONE) {
			return this.createValueTypeArgument(nesting);
		}
		List<TypeVariable> variables = this.typeVariables.stream().filter(parameter::accepts).toList();
		if (!variables.isEmpty() && this.random.nextInt(3) == 0) {
			return this.pick(variables);
		}
		return switch (parameter.bound()) {
			case NUMBER -> this.selector.canChoose(Feature.NUMBER) && this.random.nextInt(4) == 0 ? BasicType.NUMBER : this.createNumberType();
			case NUMBER_AND_COMPARABLE -> this.createNumberType();
			default -> this.random.nextInt(3) == 0 ? this.createEnumType()
				: this.selector.canChoose(Feature.BOXED) && this.random.nextBoolean() ? this.createPrimitiveType().box() : BasicType.STRING;
		};
	}

	static boolean isValueTypeArgument(Type type) {
		return !(type instanceof PrimitiveTypes || type instanceof ArrayType || type instanceof ListType || type instanceof MapType || type instanceof EntryType || type instanceof OptionalType || type instanceof IterableType || type instanceof FunctionalType
			|| type instanceof WildcardType);
	}

	/**
	 * A generic record with random type arguments, any other as it is.
	 */
	RecordType withTypeArguments(RecordType declaration) {
		return this.withTypeArguments(declaration, MAX_NESTING);
	}

	private RecordType withTypeArguments(RecordType declaration, int nesting) {
		return declaration.isGeneric()
			? declaration.withTypeArguments(declaration.typeArguments().stream().map(parameter -> this.createTypeArgumentFor((TypeVariable) parameter, nesting)).toList())
			: declaration;
	}

	ClassType withTypeArguments(ClassType declaration) {
		return this.withTypeArguments(declaration, MAX_NESTING);
	}

	private ClassType withTypeArguments(ClassType declaration, int nesting) {
		return declaration.withTypeArguments(declaration.typeParameters().stream().map(parameter -> this.createTypeArgumentFor(parameter, nesting)).toList());
	}

	SealedType withTypeArguments(SealedType declaration) {
		return this.withTypeArguments(declaration, MAX_NESTING);
	}

	/**
	 * Often one that a record or enum implements it with, as only those can have more than the generic records as their values.
	 */
	private SealedType withTypeArguments(SealedType declaration, int nesting) {
		List<Type> implementing = declaration.declaredPermitted();
		SealedType implemented = implementing.isEmpty() ? declaration : SealedType.parentOf(this.pick(implementing));
		List<Type> arguments = new ArrayList<>();
		for (Type argument : implemented.typeArguments()) {
			arguments.add(argument instanceof TypeVariable || this.random.nextInt(4) == 0 ? this.createValueTypeArgument(nesting) : argument);
		}
		return declaration.withTypeArguments(arguments);
	}

	/**
	 * The sealed interfaces of the class, a generic one with random type arguments.
	 */
	List<SealedType> createSealedTypes() {
		List<SealedType> out = new ArrayList<>(Stream.ofNullable(this.members.sealed()).toList());
		if (this.members.genericSealed() != null) {
			out.add(this.withTypeArguments(this.members.genericSealed()));
		}
		return out;
	}

	private Stream<ClassType> classes() {
		return this.members.classes().stream().map(NestedClass::type);
	}

	/**
	 * The classes that aren't generic, see {@link #plainRecords}.
	 */
	private List<ClassType> plainClasses() {
		return this.members.classes().stream().filter(NestedClass::isReifiable).map(NestedClass::type).toList();
	}

	/**
	 * Whether an array can have elements of this type.
	 */
	boolean isReifiable(Type type) {
		return !Type.isParameterized(type) && !(type instanceof ClassType declared && !this.members.declaration(declared).isReifiable());
	}

	/**
	 * The classes, records and enums that a value of this class can be tested for.
	 */
	List<Type> plainSubclasses(ClassType type) {
		return this.testableTypes().stream().filter(other -> ClassType.of(other) instanceof ClassType declared && declared.isSubclassOf(type)).toList();
	}

	public Type createEnumType() {
		List<EnumType> enums = this.members.enums();
		return enums.isEmpty() || this.random.nextInt(4) == 0 ? BasicType.ELEMENT_TYPE : this.pick(enums);
	}

	/**
	 * The types of the class that an Object can be tested for.
	 */
	List<Type> testableTypes() {
		List<Type> out = new ArrayList<>(this.plainRecords());
		out.addAll(this.members.enums());
		out.addAll(this.plainClasses());
		if (this.members.sealed() != null) {
			out.add(this.members.sealed());
		}
		return out;
	}

	/**
	 * Some of the {@link #testableTypes}, none of them a subtype of another.
	 */
	List<Type> disjointTypes() {
		List<Type> out = this.testableTypes();
		SealedType sealed = this.members.sealed();
		if (sealed != null) {
			out.removeAll(this.random.nextBoolean() ? sealed.permitted() : List.of(sealed));
		}
		for (Type type : this.testableTypes()) {
			if (out.stream().anyMatch(other -> Type.isSubtype(type, other) && !type.equals(other)) && out.contains(type)) {
				if (this.random.nextBoolean()) {
					out.remove(type);
				} else {
					out.removeIf(other -> Type.isSubtype(type, other) && !type.equals(other));
				}
			}
		}
		return out;
	}

	/**
	 * The records that aren't generic, so an array can have them as its elements and an Object can be tested for them.
	 */
	List<RecordType> plainRecords() {
		return this.records.stream().filter(record -> !record.isGeneric()).toList();
	}

	private <T> T pick(List<T> list) {
		return list.get(this.random.nextInt(list.size()));
	}

	/**
	 * For a parameter of a method that is overloaded: mostly a primitive or something it can be boxed to.
	 */
	Type createOverloadedType() {
		return switch (this.random.nextInt(10)) {
			case 0, 1, 2 -> this.createPrimitiveType();
			case 3, 4 -> this.maybeBox(this.createPrimitiveType());
			case 5, 6 -> BasicType.OBJECT;
			case 7 -> this.selector.canChoose(Feature.NUMBER) ? BasicType.NUMBER : BasicType.OBJECT;
			default -> this.createType(() -> this.createPrimitiveType());
		};
	}

	/**
	 * A type that an array can have as its elements.
	 */
	Type createElementType() {
		if (this.selector.canChoose(Feature.LAMBDA_VALUE, Feature.METHOD_REFERENCE) && this.selector.maybe(Feature.FUNCTIONAL)) {
			return FunctionalType.ALL.get(this.random.nextInt(FunctionalType.ALL.size()));
		}
		return this.createType(this::createElementType);
	}

	/**
	 * Without functions and lists: an Object can be a record, so a function in it could end up calling itself,
	 * and a list in it containing itself.
	 */
	Type createComponentType() {
		return this.createType(this::createComponentType);
	}

	/**
	 * The components of a generic record, at least one of them with one of its type parameters.
	 */
	List<Type> createGenericComponentTypes(List<TypeVariable> parameters, int count) {
		List<Type> out = new ArrayList<>(parameters);
		List<RecordType> generic = this.records.stream().filter(RecordType::isGeneric)
			.filter(record -> record.typeArguments().stream().allMatch(parameter -> parameters.stream().anyMatch(((TypeVariable) parameter)::accepts))).toList();
		SealedType sealed = this.members.genericSealed();
		while (out.size() < count) {
			if (!generic.isEmpty() && this.random.nextInt(4) == 0) {
				RecordType nested = this.pick(generic);
				out.add(nested.withTypeArguments(nested.typeArguments().stream().map(parameter -> (Type) this.pick(parameters.stream().filter(((TypeVariable) parameter)::accepts).toList())).toList()));
			} else {
				out.add(this.random.nextInt(3) == 0 ? this.pick(parameters) : sealed != null && this.random.nextInt(3) == 0
					? sealed.withTypeArguments(sealed.typeParameters().stream().map(parameter -> (Type) this.pick(parameters)).toList()) : this.createComponentType());
			}
		}
		Collections.shuffle(out, this.random);
		return out;
	}

	private Type createType(Supplier<Type> element) {
		if (this.members.sealed() != null && this.random.nextInt(6) == 0) {
			return this.members.sealed();
		}
		List<RecordType> plainRecords = this.plainRecords();
		if (!plainRecords.isEmpty() && this.random.nextInt(6) == 0) {
			return this.pick(plainRecords);
		}
		List<ClassType> plainClasses = this.plainClasses();
		if (!plainClasses.isEmpty() && this.random.nextInt(5) == 0) {
			return this.pick(plainClasses);
		}
		return switch (this.random.nextInt(23)) {
			case 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10 -> this.maybeBox(this.createPrimitiveType());
			case 11, 12 -> this.createArrayType(element.get());
			case 13, 14, 15 -> this.selector.canChoose(Feature.NUMBER) && this.random.nextBoolean() ? BasicType.NUMBER : BasicType.OBJECT;
			case 16, 17, 18, 19 -> BasicType.STRING;
			case 20, 21, 22 -> this.createEnumType();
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
			|| type instanceof ClassType
			|| type instanceof FunctionalType
			|| type instanceof ListType
			|| type instanceof MapType
			|| type instanceof OptionalType
			|| IterableType.isIterator(type)
			|| type instanceof TypeVariable
			|| type == BasicType.STRING
			|| type == BasicType.OBJECT
			|| type == BasicType.NUMBER
			|| EnumType.isEnum(type)
			|| type instanceof SealedType
			|| type instanceof BasicType basic && basic.isException();
	}

	public ArrayType createArrayType() {
		return this.createArrayType(this.createElementType());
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
