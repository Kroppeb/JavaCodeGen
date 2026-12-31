package org.vineflower.javacodegen.types;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * A sealed interface declared in the generated class. Its records can have components of the interface itself, so
 * it exists before they do.
 */
public final class SealedType implements Type {
	/**
	 * A method without parameters.
	 */
	public record Method(String name, Type returnType) {
	}

	private final String name;
	private final boolean explicit;
	private final List<Type> permitted = new ArrayList<>();
	private @Nullable Method method;

	/**
	 * @param explicit whether to write the permits clause, which can be left out as everything is in one file
	 */
	public SealedType(String name, boolean explicit) {
		this.name = name;
		this.explicit = explicit;
	}

	public static @Nullable SealedType parentOf(Type type) {
		return type instanceof RecordType record ? record.parent() : type instanceof EnumType declared ? declared.parent() : null;
	}

	public void permit(Type type) {
		this.permitted.add(type);
	}

	/**
	 * The records and enums that implement it.
	 */
	public List<Type> permitted() {
		return Collections.unmodifiableList(this.permitted);
	}

	/**
	 * The method they all have, or null.
	 */
	public @Nullable Method method() {
		return this.method;
	}

	public void setMethod(Method method) {
		this.method = method;
	}

	/**
	 * Whether creating a value of this type can take a value of the interface.
	 */
	public boolean isNeededFor(Type type) {
		return this.isNeededFor(type, new HashSet<>());
	}

	private boolean isNeededFor(Type type, Set<Type> seen) {
		return type.equals(this) || type instanceof RecordType record && seen.add(type)
			&& record.components().stream().anyMatch(component -> this.isNeededFor(component.type(), seen));
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
	}

	public void declarationJavaLike(StringBuilder builder, String indentation) {
		builder.append(indentation).append("sealed interface ").append(this.name);
		if (this.explicit) {
			builder.append(" permits ").append(String.join(", ", this.permitted.stream().map(Type::toJava).toList()));
		}
		builder.append(" {\n");
		if (this.method != null) {
			builder.append(indentation).append('\t').append(this.method.returnType().toJava()).append(' ').append(this.method.name()).append("();\n");
		}
		builder.append(indentation).append("}\n\n");
	}

	/**
	 * The {@code implements} clause of a declaration of this type, empty when it has none.
	 */
	static String implementsClause(Type type) {
		ClassType declared = ClassType.of(type);
		List<String> interfaces = Stream.concat(Stream.ofNullable(parentOf(type)), declared == null ? Stream.of() : declared.implemented().stream())
			.map(Type::toJava).toList();
		return interfaces.isEmpty() ? "" : " implements " + String.join(", ", interfaces);
	}

	/**
	 * The method of the interface in a type that implements it.
	 *
	 * @param result what it returns
	 */
	static void implementationJavaLike(SealedType parent, String result, StringBuilder builder, String indentation) {
		builder.append(indentation).append("public ").append(parent.method.returnType().toJava()).append(' ').append(parent.method.name()).append("() {\n")
			.append(indentation).append("\treturn ").append(result).append(";\n")
			.append(indentation).append("}\n");
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof SealedType type && type.name.equals(this.name);
	}

	@Override
	public int hashCode() {
		return this.name.hashCode();
	}

	@Override
	public String toString() {
		return this.name;
	}
}
