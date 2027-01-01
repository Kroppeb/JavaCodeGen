package org.vineflower.javacodegen.types;

import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A type parameter of a generated method, record or class.
 */
public record TypeVariable(String name, Bound bound) implements Type {
	public enum Bound {
		NONE,
		NUMBER,
		COMPARABLE,
		// erased to Number, so a call of compareTo needs a cast in the bytecode
		NUMBER_AND_COMPARABLE;

		public boolean isNumber() {
			return this == NUMBER || this == NUMBER_AND_COMPARABLE;
		}

		public boolean isComparable() {
			return this == COMPARABLE || this == NUMBER_AND_COMPARABLE;
		}
	}

	public static List<TypeVariable> unbounded(String... names) {
		return Stream.of(names).map(name -> new TypeVariable(name, Bound.NONE)).toList();
	}

	/**
	 * With its bound, for the declaration.
	 */
	public String declaration() {
		return switch (this.bound) {
			case NONE -> this.name;
			case NUMBER -> this.name + " extends Number";
			case COMPARABLE -> this.name + " extends Comparable<" + this.name + ">";
			case NUMBER_AND_COMPARABLE -> this.name + " extends Number & Comparable<" + this.name + ">";
		};
	}

	/**
	 * {@code <T, U extends Number>}
	 */
	public static String declaration(List<TypeVariable> variables) {
		return variables.stream().map(TypeVariable::declaration).collect(Collectors.joining(", ", "<", ">"));
	}

	/**
	 * Whether javac takes this type as a type argument. Also a generated class with its own compareTo, which generic code
	 * could end up calling recursively.
	 */
	public boolean isWithinBound(Type type) {
		return this.accepts(type) || this.bound == Bound.COMPARABLE && ClassType.of(type) instanceof ClassType declared && declared.libraryTypes().contains(BasicType.COMPARABLE);
	}

	/**
	 * Whether it's within the bound, and generated code can use it as a type argument.
	 */
	public boolean accepts(Type type) {
		return (!this.bound.isNumber() || Type.isNumber(type)) && (!this.bound.isComparable() || isComparable(type));
	}

	private static boolean isComparable(Type type) {
		return type instanceof PrimitiveTypes.Boxed || type == BasicType.STRING || EnumType.isEnum(type)
			|| type instanceof TypeVariable variable && variable.bound.isComparable();
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
	}

	public static boolean isIn(Type type, TypeVariable variable) {
		return type.equals(variable) || arguments(type).stream().anyMatch(argument -> isIn(argument, variable));
	}

	/**
	 * Whether only one value of the variable gives a type that can be assigned to {@code type}, once that has a value for
	 * it. In a wildcard several can.
	 */
	public static boolean isDecidedBy(Type type, TypeVariable variable) {
		return arguments(type).stream().anyMatch(argument -> argument.equals(variable)
			|| !(argument instanceof WildcardType) && isDecidedBy(argument, variable));
	}

	public static Type substitute(Type type, Map<TypeVariable, Type> values) {
		if (type instanceof TypeVariable variable) {
			return values.getOrDefault(variable, variable);
		} else if (type instanceof ListType list) {
			return new ListType(substitute(list.element(), values));
		} else if (type instanceof MapType map) {
			return new MapType(map.key(), substitute(map.value(), values));
		} else if (type instanceof EntryType entry) {
			return new EntryType(entry.key(), substitute(entry.value(), values));
		} else if (type instanceof OptionalType optional) {
			return new OptionalType(substitute(optional.element(), values));
		} else if (type instanceof IterableType iterable) {
			return new IterableType(iterable.isIterator(), substitute(iterable.element(), values));
		} else if (type instanceof WildcardType wildcard && wildcard.bound() != null) {
			return new WildcardType(wildcard.kind(), substitute(wildcard.bound(), values));
		} else if (type instanceof ArrayType array) {
			return ArrayType.ofDepth(substitute(array.base(), values), array.depth());
		} else if (type instanceof RecordType record && record.isGeneric()) {
			return new RecordType(record.name(), substitute(record.typeArguments(), values), record.components().stream()
				.map(component -> new RecordType.Component(component.name(), substitute(component.type(), values))).toList(),
				record.parent() == null ? null : (SealedType) substitute(record.parent(), values), record.supertypes());
		} else if (type instanceof SealedType sealed && sealed.isGeneric()) {
			return sealed.withTypeArguments(substitute(sealed.typeArguments(), values));
		} else if (type instanceof ClassType declared && declared.isGeneric()) {
			return declared.withTypeArguments(substitute(declared.typeArguments(), values));
		} else if (type instanceof FunctionalType function && !function.typeArguments().isEmpty()) {
			return new FunctionalType(function.name(), substitute(function.typeArguments(), values), function.method(),
				substitute(function.parameters(), values), function.returnType() == null ? null : substitute(function.returnType(), values), function.thrown());
		}
		return type;
	}

	private static List<Type> substitute(List<Type> types, Map<TypeVariable, Type> values) {
		return types.stream().map(type -> substitute(type, values)).toList();
	}

	/**
	 * Finds the values of the variables that make {@code generic} equal to {@code type}.
	 *
	 * @param allowed what a variable can stand for
	 * @param values  receives them; may have some already, and is only complete when this returns true
	 */
	public static boolean match(Type generic, Type type, Predicate<Type> allowed, Map<TypeVariable, Type> values) {
		if (generic instanceof TypeVariable variable) {
			Type known = values.putIfAbsent(variable, type);
			return known == null ? variable.accepts(type) && allowed.test(type) : known.equals(type);
		}
		return arguments(generic).isEmpty()
			? generic.equals(type)
			: allArgumentsMatch(generic, type, (from, to) -> match(from, to, allowed, values));
	}

	/**
	 * Whether the types differ only in type arguments, and the test holds for each pair of those.
	 */
	static boolean allArgumentsMatch(Type type, Type other, BiPredicate<Type, Type> test) {
		List<Type> from = arguments(type);
		List<Type> to = arguments(other);
		if (from.isEmpty() || from.size() != to.size() || !erasedName(type).equals(erasedName(other))) {
			return false;
		}
		for (int i = 0; i < from.size(); i++) {
			if (!test.test(from.get(i), to.get(i))) {
				return false;
			}
		}
		return true;
	}

	static List<Type> arguments(Type type) {
		if (type instanceof ListType list) {
			return List.of(list.element());
		} else if (type instanceof MapType map) {
			return List.of(map.key(), map.value());
		} else if (type instanceof EntryType entry) {
			return List.of(entry.key(), entry.value());
		} else if (type instanceof OptionalType optional) {
			return List.of(optional.element());
		} else if (type instanceof IterableType iterable) {
			return List.of(iterable.element());
		} else if (type instanceof RecordType record) {
			return record.typeArguments();
		} else if (type instanceof ClassType declared) {
			return declared.typeArguments();
		} else if (type instanceof SealedType sealed) {
			return sealed.typeArguments();
		} else if (type instanceof WildcardType wildcard) {
			return wildcard.bound() == null ? List.of() : List.of(wildcard.bound());
		}
		return type instanceof FunctionalType function ? function.typeArguments() : List.of();
	}

	private static String erasedName(Type type) {
		if (type instanceof RecordType record) {
			return record.name();
		} else if (type instanceof ClassType declared) {
			return declared.name();
		} else if (type instanceof SealedType sealed) {
			return sealed.name();
		} else if (type instanceof IterableType iterable) {
			return iterable.name();
		} else if (type instanceof WildcardType wildcard) {
			return wildcard.kind().name();
		} else if (type instanceof MapType) {
			return "Map";
		} else if (type instanceof EntryType) {
			return "Map.Entry";
		} else if (type instanceof OptionalType) {
			return "Optional";
		}
		return type instanceof FunctionalType function ? function.name() : "List";
	}
}
