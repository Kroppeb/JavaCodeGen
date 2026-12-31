package org.vineflower.javacodegen.types;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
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

	private static final class Declaration {
		private final String name;
		private final List<TypeVariable> typeParameters;
		private final boolean explicit;
		private final List<Type> permitted = new ArrayList<>();
		private @Nullable Method method;

		private Declaration(String name, List<TypeVariable> typeParameters, boolean explicit) {
			this.name = name;
			this.typeParameters = typeParameters;
			this.explicit = explicit;
		}
	}

	private final Declaration declaration;
	private final List<Type> typeArguments;

	/**
	 * With the type parameters themselves as type arguments.
	 *
	 * @param typeParameters without bounds
	 * @param explicit       whether to write the permits clause, which can be left out as everything is in one file
	 */
	public SealedType(String name, List<TypeVariable> typeParameters, boolean explicit) {
		this(new Declaration(name, typeParameters, explicit), List.copyOf(typeParameters));
	}

	private SealedType(Declaration declaration, List<Type> typeArguments) {
		this.declaration = declaration;
		this.typeArguments = typeArguments;
	}

	public static @Nullable SealedType parentOf(Type type) {
		return type instanceof RecordType record ? record.parent() : type instanceof EnumType declared ? declared.parent() : null;
	}

	String name() {
		return this.declaration.name;
	}

	public boolean isGeneric() {
		return !this.typeArguments.isEmpty();
	}

	public List<TypeVariable> typeParameters() {
		return this.declaration.typeParameters;
	}

	public List<Type> typeArguments() {
		return this.typeArguments;
	}

	public SealedType withTypeArguments(List<Type> arguments) {
		return new SealedType(this.declaration, arguments);
	}

	public void permit(Type type) {
		this.declaration.permitted.add(type);
	}

	/**
	 * The declarations of the records and enums that implement it, for any type arguments.
	 */
	public List<Type> declaredPermitted() {
		return List.copyOf(this.declaration.permitted);
	}

	/**
	 * The records and enums that a value of this type can be. With a type variable as type argument they aren't all subtypes of it.
	 */
	public List<Type> permitted() {
		return this.isGeneric() ? this.declaration.permitted.stream().map(this::asPermitted).flatMap(Stream::ofNullable).toList() : this.declaredPermitted();
	}

	/**
	 * Those that are subtypes of it.
	 */
	public List<Type> implementations() {
		return this.permitted().stream().filter(type -> this.equals(parentOf(type))).toList();
	}

	/**
	 * Those that a value of this type can be tested for. Not a generic record that fixes a type argument that is a type
	 * variable here: that test would be an unchecked cast.
	 */
	public List<Type> testable() {
		return this.permitted().stream().filter(type -> this.equals(parentOf(type)) || !(type instanceof RecordType record && record.isGeneric())).toList();
	}

	/**
	 * @return null when the type arguments of this type are never those that it implements the interface with
	 */
	private @Nullable Type asPermitted(Type type) {
		List<Type> implemented = parentOf(type).typeArguments;
		Map<TypeVariable, Type> values = new HashMap<>();
		for (int i = 0; i < implemented.size(); i++) {
			Type argument = this.typeArguments.get(i);
			if (implemented.get(i) instanceof TypeVariable variable) {
				values.put(variable, argument);
			} else if (!argument.equals(implemented.get(i)) && !(argument instanceof TypeVariable variable && variable.accepts(implemented.get(i)))) {
				return null;
			}
		}
		return TypeVariable.substitute(type, values);
	}

	/**
	 * The method they all have, or null.
	 */
	public @Nullable Method method() {
		Method method = this.declaration.method;
		return method == null ? null : new Method(method.name(), this.returnTypeOf(method));
	}

	/**
	 * What this method of the declaration returns with these type arguments.
	 */
	public Type returnTypeOf(Method method) {
		Map<TypeVariable, Type> values = new HashMap<>();
		for (int i = 0; i < this.typeArguments.size(); i++) {
			values.put(this.typeParameters().get(i), this.typeArguments.get(i));
		}
		return TypeVariable.substitute(method.returnType(), values);
	}

	public void setMethod(Method method) {
		this.declaration.method = method;
	}

	/**
	 * Whether creating a value of this type can take a value of a sealed interface, and with that one of any of its records.
	 */
	public static boolean isNeededFor(Type type) {
		return type instanceof SealedType
			|| type instanceof RecordType record && record.components().stream().anyMatch(component -> isNeededFor(component.type()));
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.declaration.name);
		if (this.isGeneric()) {
			builder.append('<').append(this.typeArguments.stream().map(Type::toJava).collect(Collectors.joining(", "))).append('>');
		}
	}

	public void declarationJavaLike(StringBuilder builder, String indentation) {
		builder.append(indentation).append("sealed interface ").append(this.declaration.name);
		if (this.isGeneric()) {
			builder.append(TypeVariable.declaration(this.typeParameters()));
		}
		if (this.declaration.explicit) {
			builder.append(" permits ").append(this.declaration.permitted.stream()
				.map(type -> type instanceof RecordType record ? record.name() : type.toJava()).collect(Collectors.joining(", ")));
		}
		builder.append(" {\n");
		Method method = this.declaration.method;
		if (method != null) {
			builder.append(indentation).append('\t').append(method.returnType().toJava()).append(' ').append(method.name()).append("();\n");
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
		Method method = parent.method();
		builder.append(indentation).append("public ").append(method.returnType().toJava()).append(' ').append(method.name()).append("() {\n")
			.append(indentation).append("\treturn ").append(result).append(";\n")
			.append(indentation).append("}\n");
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof SealedType type && type.declaration == this.declaration && type.typeArguments.equals(this.typeArguments);
	}

	@Override
	public int hashCode() {
		return 31 * this.declaration.name.hashCode() + this.typeArguments.hashCode();
	}

	@Override
	public String toString() {
		return this.toJava();
	}
}
