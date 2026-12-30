package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A method to call, with types for its type parameters.
 *
 * @param parameters    with the type arguments filled in
 * @param returnType    likewise, null for void
 */
record MethodInstance(Members.Method method, List<Type> typeArguments, List<Type> parameters, @Nullable Type returnType) {
	/**
	 * @param known    the type arguments that are decided already
	 * @param argument gives the others
	 */
	static MethodInstance of(Members.Method method, Map<TypeVariable, Type> known, Function<TypeVariable, Type> argument) {
		Map<TypeVariable, Type> values = new HashMap<>(known);
		method.typeParameters().forEach(variable -> values.computeIfAbsent(variable, argument));
		return new MethodInstance(
			method,
			method.typeParameters().stream().map(values::get).toList(),
			method.parameters().stream().map(parameter -> TypeVariable.substitute(parameter.type(), values)).toList(),
			method.returnType() == null ? null : TypeVariable.substitute(method.returnType(), values));
	}

	/**
	 * A constructor of this class.
	 */
	static MethodInstance of(Members.Method constructor, ClassType type) {
		return of(constructor, type.values(), variable -> {
			throw new IllegalStateException("No value for " + variable);
		});
	}

	/**
	 * Whether javac infers exactly these type arguments when the result is assigned to something of this type.
	 * In {@code Number n = method(1, x -> x)} it infers Integer from the argument, which the lambda may not fit.
	 */
	boolean isInferredFrom(Type target) {
		if (this.typeArguments.isEmpty() || !target.equals(this.returnType)) {
			return false;
		}
		Type generic = this.method.returnType();
		for (int i = 0; i < this.typeArguments.size(); i++) {
			TypeVariable variable = this.method.typeParameters().get(i);
			boolean decided = generic.equals(variable) ? hasNoSubtypes(this.typeArguments.get(i)) : TypeVariable.isDecidedBy(generic, variable);
			if (!decided) {
				return false;
			}
		}
		return true;
	}

	private static boolean hasNoSubtypes(Type type) {
		return type instanceof PrimitiveTypes.Boxed || type == BasicType.STRING || EnumType.isEnum(type)
			|| type instanceof RecordType record && !record.isGeneric();
	}
}
