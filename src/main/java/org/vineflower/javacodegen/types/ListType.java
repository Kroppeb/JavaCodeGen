package org.vineflower.javacodegen.types;

/**
 * {@code java.util.List} of a reference type.
 */
public record ListType(Type element) implements Type {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("List<");
		this.element.javaLike(builder);
		builder.append('>');
	}
}
