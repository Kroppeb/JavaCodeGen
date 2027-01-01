package org.vineflower.javacodegen.types;

/**
 * {@code java.util.Map.Entry}, of a {@link MapType}.
 */
public record EntryType(Type key, Type value) implements Type {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("Map.Entry<");
		this.key.javaLike(builder);
		builder.append(", ");
		this.value.javaLike(builder);
		builder.append('>');
	}
}
