package org.vineflower.javacodegen.types;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * A type parameter of a generated method or record.
 */
public record TypeVariable(String name) implements Type {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
	}

	public static boolean isIn(Type type, TypeVariable variable) {
		return type.equals(variable) || arguments(type).stream().anyMatch(argument -> isIn(argument, variable));
	}

	public static Type substitute(Type type, Map<TypeVariable, Type> values) {
		if (type instanceof TypeVariable variable) {
			return values.getOrDefault(variable, variable);
		} else if (type instanceof ListType list) {
			return new ListType(substitute(list.element(), values));
		} else if (type instanceof ArrayType array) {
			return ArrayType.ofDepth(substitute(array.base(), values), array.depth());
		} else if (type instanceof RecordType record && record.isGeneric()) {
			return new RecordType(record.name(), substitute(record.typeArguments(), values), record.components().stream()
				.map(component -> new RecordType.Component(component.name(), substitute(component.type(), values))).toList());
		} else if (type instanceof FunctionalType function && !function.typeArguments().isEmpty()) {
			return new FunctionalType(function.name(), substitute(function.typeArguments(), values), function.method(),
				substitute(function.parameters(), values), function.returnType() == null ? null : substitute(function.returnType(), values));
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
			return known == null ? allowed.test(type) : known.equals(type);
		}
		List<Type> from = arguments(generic);
		List<Type> to = arguments(type);
		if (from.isEmpty()) {
			return generic.equals(type);
		}
		if (from.size() != to.size() || !erasedName(generic).equals(erasedName(type))) {
			return false;
		}
		for (int i = 0; i < from.size(); i++) {
			if (!match(from.get(i), to.get(i), allowed, values)) {
				return false;
			}
		}
		return true;
	}

	private static List<Type> arguments(Type type) {
		if (type instanceof ListType list) {
			return List.of(list.element());
		} else if (type instanceof RecordType record) {
			return record.typeArguments();
		}
		return type instanceof FunctionalType function ? function.typeArguments() : List.of();
	}

	private static String erasedName(Type type) {
		if (type instanceof RecordType record) {
			return record.name();
		}
		return type instanceof FunctionalType function ? function.name() : "List";
	}
}
