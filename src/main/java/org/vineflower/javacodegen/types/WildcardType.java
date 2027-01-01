package org.vineflower.javacodegen.types;

import org.jetbrains.annotations.Nullable;

/**
 * A type argument {@code ?}, {@code ? extends Number} or {@code ? super Integer}.
 *
 * @param bound null for an unbounded one
 */
public record WildcardType(Kind kind, @Nullable Type bound) implements Type {
	public enum Kind {
		UNBOUNDED("?"),
		EXTENDS("? extends "),
		SUPER("? super ");

		private final String java;

		Kind(String java) {
			this.java = java;
		}
	}

	public static final WildcardType UNBOUNDED = new WildcardType(Kind.UNBOUNDED, null);

	/**
	 * Whether the type has a wildcard as one of its type arguments.
	 */
	public static boolean isIn(Type type) {
		return TypeVariable.arguments(type).stream().anyMatch(WildcardType.class::isInstance);
	}

	/**
	 * Whether {@code argument} is this type argument or a type it can stand for. Not a list, map or function: its values
	 * could be read as Objects, and then end up in themselves.
	 */
	static boolean contains(Type generic, Type argument) {
		if (generic.equals(argument)) {
			return true;
		}
		return generic instanceof WildcardType wildcard && !(argument instanceof WildcardType)
			&& !(argument instanceof ListType || argument instanceof MapType || argument instanceof OptionalType || argument instanceof FunctionalType)
			&& switch (wildcard.kind) {
				case UNBOUNDED -> true;
				case EXTENDS -> Type.isSubtype(argument, wildcard.bound);
				case SUPER -> Type.isSubtype(wildcard.bound, argument);
			};
	}

	/**
	 * What values of this type argument can be used as.
	 */
	static Type readType(Type argument) {
		return !(argument instanceof WildcardType wildcard) ? argument
			: wildcard.kind == Kind.EXTENDS ? wildcard.bound : BasicType.OBJECT;
	}

	/**
	 * What can be passed as this type argument, null for only {@code null}.
	 */
	static @Nullable Type writeType(Type argument) {
		return !(argument instanceof WildcardType wildcard) ? argument
			: wildcard.kind == Kind.SUPER ? wildcard.bound : null;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.kind.java);
		if (this.bound != null) {
			this.bound.javaLike(builder);
		}
	}
}
