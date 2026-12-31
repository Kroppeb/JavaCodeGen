package org.vineflower.javacodegen.types;

import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * What a record or enum implements besides the sealed interface. That is decided after the type itself, as an interface
 * can have a method with the type in it.
 */
public final class Supertypes {
	private @Nullable ClassType type;

	/**
	 * @param type the record or enum as if it were a class
	 */
	public void set(ClassType type) {
		this.type = type;
	}

	@Nullable ClassType with(List<Type> typeArguments) {
		return this.type == null ? null : this.type.withTypeArguments(typeArguments);
	}
}
