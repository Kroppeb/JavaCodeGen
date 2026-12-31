package org.vineflower.javacodegen.types;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A class or interface declared in the generated class. Its members aren't here, as those can have the class itself as their type.
 *
 * @param name           with the classes it's in, like {@code Class1.Class2}
 * @param typeParameters empty for a class that isn't generic
 * @param typeArguments  the type parameters themselves for the declaration
 * @param parent         the class it extends, in terms of the type parameters, or null
 * @param interfaces     those it implements, or extends as an interface, likewise
 * @param libraryTypes   an exception that it extends, and interfaces: AutoCloseable, {@link BasicType#COMPARABLE} and {@link IterableType}
 */
public record ClassType(String name, List<TypeVariable> typeParameters, List<Type> typeArguments, @Nullable ClassType parent, List<ClassType> interfaces,
	List<Type> libraryTypes, boolean isInterface) implements Type {
	/**
	 * The name in its declaration, without the classes it's in.
	 */
	public String simpleName() {
		return this.name.substring(this.name.lastIndexOf('.') + 1);
	}

	public boolean isGeneric() {
		return !this.typeParameters.isEmpty();
	}

	/**
	 * This type itself when it's a class, or a record or enum with the interfaces it implements. Null when it has none, and for any other type.
	 */
	public static @Nullable ClassType of(Type type) {
		return type instanceof ClassType declared ? declared
			: type instanceof RecordType record ? record.supertypes().with(record.typeArguments())
			: type instanceof EnumType declared ? declared.supertypes().with(List.of()) : null;
	}

	/**
	 * Every interface that it implements directly, or extends as an interface.
	 */
	public List<Type> implemented() {
		return Stream.<Type>concat(this.libraryTypes.stream().filter(type -> !(type instanceof BasicType basic && basic.isException()))
			.map(type -> type == BasicType.COMPARABLE ? builder -> builder.append("Comparable<").append(this.toJava()).append('>') : type), this.interfaces.stream()).toList();
	}

	public ClassType withTypeArguments(List<Type> arguments) {
		return new ClassType(this.name, this.typeParameters, arguments, this.parent, this.interfaces, this.libraryTypes, this.isInterface);
	}

	/**
	 * The class it extends, with its type arguments filled in, or null.
	 */
	public @Nullable ClassType supertype() {
		return this.parent == null ? null : (ClassType) TypeVariable.substitute(this.parent, this.values());
	}

	/**
	 * That class and the interfaces.
	 */
	public List<ClassType> supertypes() {
		Map<TypeVariable, Type> values = this.values();
		return Stream.concat(Stream.ofNullable(this.parent), this.interfaces.stream()).map(type -> (ClassType) TypeVariable.substitute(type, values)).toList();
	}

	/**
	 * Also those of the supertypes themselves.
	 */
	public Stream<ClassType> allSupertypes() {
		return this.supertypes().stream().flatMap(type -> Stream.concat(Stream.of(type), type.allSupertypes()));
	}

	/**
	 * Whether this extends or implements the other type, not necessarily directly.
	 */
	public boolean isSubclassOf(Type other) {
		return this.allSupertypes().anyMatch(other::equals) || other instanceof BasicType basic && this.extendsLibraryType(basic);
	}

	private boolean extendsLibraryType(BasicType other) {
		return this.allLibraryTypes().anyMatch(type -> type == other || type.isSubclassOf(other));
	}

	private Stream<BasicType> allLibraryTypes() {
		return Stream.concat(Stream.of(this), this.allSupertypes()).flatMap(type -> type.libraryTypes.stream()).filter(BasicType.class::isInstance).map(BasicType.class::cast);
	}

	/**
	 * What it's an Iterator or Iterable of, or null.
	 */
	public @Nullable Type elementAs(boolean iterator) {
		return Stream.concat(Stream.of(this), this.allSupertypes())
			.flatMap(type -> type.libraryTypes.stream().filter(IterableType.class::isInstance).map(iterable -> (IterableType) TypeVariable.substitute(iterable, type.values())))
			.filter(iterable -> iterable.isIterator() == iterator).map(IterableType::element).findFirst().orElse(null);
	}

	public boolean isComparable() {
		return this.isSubclassOf(BasicType.COMPARABLE);
	}

	public boolean isException() {
		return this.isSubclassOf(BasicType.THROWABLE);
	}

	public boolean isCloseable() {
		return this.isSubclassOf(BasicType.AUTO_CLOSEABLE);
	}

	/**
	 * What the type parameters stand for.
	 */
	public Map<TypeVariable, Type> values() {
		Map<TypeVariable, Type> out = new HashMap<>();
		for (int i = 0; i < this.typeParameters.size(); i++) {
			out.put(this.typeParameters.get(i), this.typeArguments.get(i));
		}
		return out;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
		this.typeArgumentsJavaLike(builder);
	}

	public void typeArgumentsJavaLike(StringBuilder builder) {
		if (this.isGeneric()) {
			builder.append('<').append(this.typeArguments.stream().map(Type::toJava).collect(Collectors.joining(", "))).append('>');
		}
	}
}
