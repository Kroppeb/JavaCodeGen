package org.vineflower.javacodegen.types;

/**
 * {@code java.util.Map} of reference types.
 *
 * @param key one that {@link #isKey} allows
 */
public record MapType(Type key, Type value) implements Type {
	/**
	 * Those that are Comparable and don't call generated code when they're compared.
	 */
	public static boolean isKey(Type type) {
		return isHashedByValue(type) || EnumType.isEnum(type);
	}

	/**
	 * Whether the hash codes are the same in every run, and with those the order in a HashMap.
	 */
	public static boolean isHashedByValue(Type type) {
		return type == BasicType.STRING || type instanceof PrimitiveTypes.Boxed;
	}

	public EntryType entry() {
		return new EntryType(this.key, this.value);
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("Map<");
		this.key.javaLike(builder);
		builder.append(", ");
		this.value.javaLike(builder);
		builder.append('>');
	}
}
