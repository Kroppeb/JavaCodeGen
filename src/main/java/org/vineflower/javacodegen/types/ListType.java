package org.vineflower.javacodegen.types;

import org.jetbrains.annotations.Nullable;

/**
 * {@code java.util.List} of a reference type.
 *
 * @param element can be a {@link WildcardType}
 */
public record ListType(Type element) implements Type {
	public Type readType() {
		return WildcardType.readType(this.element);
	}

	/**
	 * The type of the elements that can be added, null when only {@code null} can.
	 */
	public @Nullable Type writeType() {
		return WildcardType.writeType(this.element);
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("List<");
		this.element.javaLike(builder);
		builder.append('>');
	}
}
