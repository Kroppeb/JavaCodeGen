package org.vineflower.javacodegen;

import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.EntryType;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.ListType;
import org.vineflower.javacodegen.types.MapType;
import org.vineflower.javacodegen.types.OptionalType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.SealedType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;

import java.util.ArrayList;
import java.util.List;

/**
 * Which methods fit a functional interface.
 */
final class MethodReferences {
	private static final Type INT = PrimitiveTypes.INT;
	private static final Type LONG = PrimitiveTypes.LONG;
	private static final Type DOUBLE = PrimitiveTypes.DOUBLE;
	private static final Type BOOLEAN = PrimitiveTypes.BOOLEAN;

	private MethodReferences() {
	}

	/**
	 * @param returnType null for void
	 */
	record Target(String owner, String name, List<Type> parameters, Type returnType) {
	}

	static final List<Target> LIBRARY_METHODS = List.of(
		new Target("Math", "abs", List.of(INT), INT),
		new Target("Math", "abs", List.of(LONG), LONG),
		new Target("Math", "abs", List.of(DOUBLE), DOUBLE),
		new Target("Math", "sqrt", List.of(DOUBLE), DOUBLE),
		new Target("Math", "max", List.of(INT, INT), INT),
		new Target("Integer", "sum", List.of(INT, INT), INT),
		new Target("Integer", "bitCount", List.of(INT), INT),
		new Target("Long", "bitCount", List.of(LONG), INT),
		new Target("Character", "isDigit", List.of(INT), BOOLEAN)
	);

	/**
	 * References by class name whose first parameter is the receiver, and constructors.
	 */
	static List<Target> classMethods(Type owner) {
		List<Target> out = new ArrayList<>();
		if (owner == BasicType.STRING || owner instanceof RecordType || owner instanceof SealedType || EnumType.isEnum(owner)) {
			for (Target target : instanceMethods(owner)) {
				List<Type> parameters = new ArrayList<>(List.of(owner));
				parameters.addAll(target.parameters());
				out.add(new Target(owner.toJava(), target.name(), parameters, target.returnType()));
			}
		}
		if (owner == BasicType.STRING) {
			out.add(new Target("String", "valueOf", List.of(BasicType.OBJECT), BasicType.STRING));
		} else if (owner instanceof RecordType record) {
			// javac infers the type arguments of a generic one
			out.add(new Target(record.name(), "new", record.components().stream().map(RecordType.Component::type).toList(), record));
		} else if (EnumType.isEnum(owner)) {
			out.add(new Target(owner.toJava(), "valueOf", List.of(BasicType.STRING), owner));
		} else if (owner instanceof ListType) {
			out.add(new Target("ArrayList", "new", List.of(), owner));
		} else if (owner instanceof MapType map) {
			out.add(new Target(MapType.isHashedByValue(map.key()) ? "HashMap" : "LinkedHashMap", "new", List.of(), owner));
			out.add(new Target("TreeMap", "new", List.of(), owner));
		} else if (owner instanceof EntryType entry) {
			out.add(new Target("Map.Entry", "getKey", List.of(owner), entry.key()));
			out.add(new Target("Map.Entry", "getValue", List.of(owner), entry.value()));
		} else if (owner instanceof OptionalType optional) {
			out.add(new Target("Optional", "of", List.of(optional.element()), owner));
			out.add(new Target("Optional", "ofNullable", List.of(optional.element()), owner));
		}
		return out;
	}

	/**
	 * Methods to refer to on a value of this type, without an owner.
	 */
	static List<Target> instanceMethods(Type receiver) {
		List<Target> out = new ArrayList<>(ownInstanceMethods(receiver));
		SealedType sealed = receiver instanceof SealedType type ? type : SealedType.parentOf(receiver);
		if (sealed != null && sealed.method() != null) {
			out.add(bound(sealed.method().name(), sealed.method().returnType()));
		}
		return out;
	}

	private static List<Target> ownInstanceMethods(Type receiver) {
		if (receiver == BasicType.STRING) {
			return List.of(
				bound("length", INT),
				bound("isEmpty", BOOLEAN),
				bound("hashCode", INT),
				new Target(null, "charAt", List.of(INT), PrimitiveTypes.CHAR));
		} else if (receiver == BasicType.RANDOM) {
			return List.of(
				bound("nextInt", INT),
				bound("nextLong", LONG),
				bound("nextDouble", DOUBLE),
				bound("nextBoolean", BOOLEAN),
				new Target(null, "nextInt", List.of(INT), INT));
		} else if (receiver == BasicType.NUMBER || receiver instanceof TypeVariable) {
			List<Target> out = new ArrayList<>();
			if (Type.isNumber(receiver)) {
				out.addAll(List.of(bound("intValue", INT), bound("longValue", LONG), bound("doubleValue", DOUBLE)));
			}
			if (receiver instanceof TypeVariable variable && variable.bound().isComparable()) {
				out.add(new Target(null, "compareTo", List.of(variable), INT));
			}
			return out;
		} else if (EnumType.isEnum(receiver)) {
			return List.of(bound("ordinal", INT), bound("name", BasicType.STRING), new Target(null, "compareTo", List.of(receiver), INT));
		} else if (receiver instanceof PrimitiveTypes.Boxed boxed) {
			return List.of(bound(boxed.type().toJava() + "Value", boxed.type()));
		} else if (receiver instanceof RecordType record) {
			return record.components().stream().map(component -> bound(component.name(), component.type())).toList();
		} else if (receiver instanceof ListType list) {
			List<Target> out = new ArrayList<>(List.of(
				bound("size", INT),
				bound("isEmpty", BOOLEAN),
				new Target(null, "get", List.of(INT), list.readType()),
				new Target(null, "contains", List.of(BasicType.OBJECT), BOOLEAN)));
			if (list.writeType() != null) {
				out.add(new Target(null, "add", List.of(list.writeType()), BOOLEAN));
			}
			return out;
		} else if (receiver instanceof MapType map) {
			return List.of(
				bound("size", INT),
				new Target(null, "get", List.of(BasicType.OBJECT), map.value()),
				new Target(null, "containsKey", List.of(BasicType.OBJECT), BOOLEAN),
				new Target(null, "put", List.of(map.key(), map.value()), map.value()));
		} else if (receiver instanceof EntryType entry) {
			return List.of(bound("getKey", entry.key()), bound("getValue", entry.value()));
		} else if (receiver instanceof OptionalType optional) {
			return List.of(
				bound("isPresent", BOOLEAN),
				bound("get", optional.element()),
				new Target(null, "orElse", List.of(optional.element()), optional.element()));
		} else if (receiver instanceof FunctionalType functional) {
			return List.of(new Target(null, functional.method(), functional.parameters(), functional.returnType()));
		}
		return List.of();
	}

	/**
	 * Varargs methods of a value of this type. Not for a reference by class name: there {@code String::formatted} is
	 * ambiguous, as the receiver can also be the first of the varargs.
	 */
	static List<Target> varargsMethods(Type receiver, int javaVersion) {
		return receiver == BasicType.STRING && javaVersion >= 15
			? List.of(bound("formatted", BasicType.STRING), new Target(null, "formatted", List.of(BasicType.OBJECT), BasicType.STRING))
			: List.of();
	}

	private static Target bound(String name, Type returnType) {
		return new Target(null, name, List.of(), returnType);
	}

	static boolean fits(FunctionalType type, Target target) {
		return fits(type, target.parameters(), false, target.returnType());
	}

	/**
	 * Some library methods are overloaded for several primitive types, so the arguments have to match exactly.
	 */
	static boolean fitsExactly(FunctionalType type, Target target) {
		return fits(type, target) && target.parameters().equals(type.parameters().stream().map(PrimitiveTypes::unboxed).toList());
	}

	static boolean fits(FunctionalType type, Members.Method method) {
		return fits(type, method.parameters().stream().map(parameter -> parameter.type()).toList(), method.varargs(), method.returnType()) && fitsThrown(type, method);
	}

	private static boolean fitsThrown(FunctionalType type, Members.Method method) {
		return method.thrown().stream().allMatch(thrown -> CheckedExceptions.covers(type.thrown(), thrown));
	}

	/**
	 * Whether a reference by class name does, with the receiver as the first argument.
	 */
	static boolean fitsUnbound(FunctionalType type, Type receiver, Members.Method method) {
		List<Type> parameters = new ArrayList<>(List.of(receiver));
		method.parameters().forEach(parameter -> parameters.add(parameter.type()));
		return fits(type, parameters, method.varargs(), method.returnType()) && fitsThrown(type, method);
	}

	private static boolean fits(FunctionalType type, List<Type> parameters, boolean varargs, Type returnType) {
		// any result can be discarded
		return (type.returnType() == null || returnType != null && converts(returnType, type.returnType()))
			&& acceptsArguments(type.parameters(), parameters, varargs);
	}

	private static boolean acceptsArguments(List<Type> arguments, List<Type> parameters, boolean varargs) {
		List<Type> expanded = new ArrayList<>(parameters);
		if (varargs) {
			ArrayType array = (ArrayType) expanded.remove(expanded.size() - 1);
			while (expanded.size() < arguments.size()) {
				expanded.add(array.componentType());
			}
		}
		if (expanded.size() != arguments.size()) {
			return false;
		}
		for (int i = 0; i < arguments.size(); i++) {
			if (!converts(arguments.get(i), expanded.get(i))) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Whether a value can be assigned to this type, by widening, boxing or unboxing.
	 */
	private static boolean converts(Type from, Type to) {
		if (from.equals(to) || Type.isSubtype(from, to) || to == BasicType.OBJECT) {
			return true;
		}
		PrimitiveTypes primitive = PrimitiveTypes.unboxed(from);
		if (primitive == null) {
			return false;
		}
		return to instanceof PrimitiveTypes target && (primitive == target || ExpressionCreator.isWidening(primitive, target))
			|| from == primitive && to == primitive.box()
			|| to == BasicType.NUMBER && primitive.isNumeric() && primitive != PrimitiveTypes.CHAR;
	}
}
