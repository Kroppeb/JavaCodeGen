package org.vineflower.javacodegen.types;

public interface Type {
	Type NULL = sb -> sb.append("null");

	void javaLike(StringBuilder builder);

	default String toJava() {
		StringBuilder sb = new StringBuilder();
		javaLike(sb);
		return sb.toString();
	}

	/**
	 * Whether printing a value of this type gives the same text in every run, i.e. no identity hash codes.
	 */
	static boolean isPrintable(Type type) {
		if (type instanceof PrimitiveTypes || type instanceof PrimitiveTypes.Boxed) {
			return true;
		} else if (type instanceof BasicType basic) {
			return basic == BasicType.STRING || basic == BasicType.NUMBER || basic == BasicType.ELEMENT_TYPE || basic.isException();
		} else if (type instanceof ArrayType array) {
			return isPrintable(array.base());
		} else if (type instanceof RecordType record) {
			// its text has the components, and that of an array is an identity hash code
			return record.components().stream().allMatch(component -> !(component.type() instanceof ArrayType) && isPrintable(component.type()));
		}
		return type instanceof ListType list && isPrintable(list.readType())
			|| type instanceof TypeVariable variable && variable.bound() != TypeVariable.Bound.NONE;
	}

	/**
	 * Whether every value of this reference type is one of the other, as far as the types here can tell.
	 */
	static boolean isSubtype(Type from, Type to) {
		return !(from instanceof PrimitiveTypes) && (from.equals(to) || to == BasicType.OBJECT || to == BasicType.NUMBER && isNumber(from));
	}

	/**
	 * Whether this is Number or a subtype of it.
	 */
	static boolean isNumber(Type type) {
		return type == BasicType.NUMBER
			|| type instanceof PrimitiveTypes.Boxed boxed && boxed.type().isNumeric() && boxed.type() != PrimitiveTypes.CHAR
			|| type instanceof TypeVariable variable && variable.bound().isNumber();
	}

	/**
	 * Whether this is a different type that differs from the other only in type arguments, and can be assigned to it.
	 */
	static boolean isContainedIn(Type from, Type to) {
		return !from.equals(to) && TypeVariable.allArgumentsMatch(to, from, WildcardType::contains);
	}

	/**
	 * Whether this is a parameterized type or a type variable, which an array can't have as its elements.
	 */
	static boolean isParameterized(Type type) {
		return type instanceof ListType || type instanceof TypeVariable || type instanceof RecordType record && record.isGeneric()
			|| type instanceof FunctionalType functional && !functional.typeArguments().isEmpty();
	}
}
