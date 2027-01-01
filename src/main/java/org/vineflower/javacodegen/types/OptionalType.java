package org.vineflower.javacodegen.types;

/**
 * {@code java.util.Optional} of a reference type.
 */
public record OptionalType(Type element) implements Type {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("Optional<");
		this.element.javaLike(builder);
		builder.append('>');
	}
}
