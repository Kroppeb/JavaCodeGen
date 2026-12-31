package org.vineflower.javacodegen.types;

/**
 * {@code java.util.Iterator} or {@code Iterable} of a reference type. Variables only have the first one as their type.
 */
public record IterableType(boolean isIterator, Type element) implements Type {
	public static IterableType iterator(Type element) {
		return new IterableType(true, element);
	}

	public static IterableType iterable(Type element) {
		return new IterableType(false, element);
	}

	public static boolean isIterator(Type type) {
		return type instanceof IterableType iterable && iterable.isIterator;
	}

	String name() {
		return this.isIterator ? "Iterator" : "Iterable";
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name()).append('<');
		this.element.javaLike(builder);
		builder.append('>');
	}
}
