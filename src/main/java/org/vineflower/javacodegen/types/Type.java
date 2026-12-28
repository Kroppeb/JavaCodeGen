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
		return false;
	}
}
