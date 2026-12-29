package org.vineflower.javacodegen;

import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.Type;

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
	 * Methods to refer to on a value of this type, without an owner.
	 */
	static List<Target> instanceMethods(Type receiver) {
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
		} else if (receiver == BasicType.NUMBER) {
			return List.of(bound("intValue", INT), bound("longValue", LONG), bound("doubleValue", DOUBLE));
		} else if (receiver instanceof PrimitiveTypes.Boxed boxed) {
			return List.of(bound(boxed.type().toJava() + "Value", boxed.type()));
		} else if (receiver instanceof RecordType record) {
			return record.components().stream().map(component -> bound(component.name(), component.type())).toList();
		} else if (receiver instanceof FunctionalType functional) {
			return List.of(new Target(null, functional.method(), List.copyOf(functional.parameters()), functional.returnType()));
		}
		return List.of();
	}

	private static Target bound(String name, Type returnType) {
		return new Target(null, name, List.of(), returnType);
	}

	static boolean fits(FunctionalType type, Target target) {
		return fits(type, target.parameters(), false, target.returnType());
	}

	static boolean fits(FunctionalType type, Members.Method method) {
		return fits(type, method.parameters().stream().map(parameter -> parameter.type()).toList(), method.varargs(), method.returnType());
	}

	private static boolean fits(FunctionalType type, List<Type> parameters, boolean varargs, Type returnType) {
		// any result can be discarded
		return (type.returnType() == null || returnType != null && converts(PrimitiveTypes.unboxed(returnType), type.returnType()))
			&& acceptsArguments(type.parameters(), parameters, varargs);
	}

	private static boolean acceptsArguments(List<PrimitiveTypes> arguments, List<Type> parameters, boolean varargs) {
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
	 * Whether a primitive value can be assigned to this type, by widening or boxing.
	 */
	private static boolean converts(PrimitiveTypes from, Type to) {
		if (from == null) {
			return false;
		}
		return from == to
			|| to instanceof PrimitiveTypes primitive && ExpressionCreator.isWidening(from, primitive)
			|| to == from.box()
			|| to == BasicType.OBJECT
			|| to == BasicType.NUMBER && from.isNumeric() && from != PrimitiveTypes.CHAR;
	}
}
