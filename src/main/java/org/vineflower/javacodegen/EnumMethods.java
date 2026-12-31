package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.statement.Scope;
import org.vineflower.javacodegen.types.EnumType;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The methods of an enum, and the constants with a body that overrides some of them.
 */
final class EnumMethods {
	private final EnumType type;
	private final List<Members.Method> methods = new ArrayList<>();
	private final List<Members.Method> abstractMethods = new ArrayList<>();
	private final Map<String, List<Members.Method>> overrides = new LinkedHashMap<>();
	// two overrides without parameters are equal
	private final Map<Members.Method, Scope> bodies = new IdentityHashMap<>();

	// of its interfaces, null without any
	private @Nullable NestedClass implementation;

	EnumMethods(EnumType type) {
		this.type = type;
	}

	EnumType type() {
		return this.type;
	}

	@Nullable NestedClass implementation() {
		return this.implementation;
	}

	void setImplementation(NestedClass implementation) {
		this.implementation = implementation;
		implementation.addOverrides(this::areOverridesComplete);
	}

	/**
	 * Whether it has this method from one of its interfaces.
	 */
	boolean isInterfaceMethod(String name) {
		return this.implementation != null && this.implementation.hidesMethod(name);
	}

	/**
	 * Those of the enum itself.
	 */
	List<Members.Method> methods() {
		return this.methods;
	}

	void add(Members.Method method, boolean isAbstract) {
		this.methods.add(method);
		if (isAbstract) {
			this.abstractMethods.add(method);
		}
	}

	boolean isAbstract(Members.Method method) {
		return this.abstractMethods.contains(method);
	}

	void addConstantBody(String constant, List<Members.Method> overriding) {
		this.overrides.put(constant, overriding);
	}

	/**
	 * For each constant with a body, the methods in it.
	 */
	Map<String, List<Members.Method>> overrides() {
		return this.overrides;
	}

	void define(Members.Method method, Scope body) {
		this.bodies.put(method, body);
	}

	/**
	 * The methods that have all of their code, for every constant.
	 */
	List<Members.Method> callable() {
		return this.methods.stream().filter(method -> (this.isAbstract(method) || this.bodies.containsKey(method)) && this.areOverridesComplete(method.name())).toList();
	}

	private boolean areOverridesComplete(String name) {
		return this.overrides.values().stream().flatMap(List::stream).filter(override -> override.name().equals(name)).allMatch(this.bodies::containsKey);
	}

	/**
	 * The methods that the body of a constant can call with {@code super}.
	 */
	List<Members.Method> callableBySuper() {
		return this.methods.stream().filter(this.bodies::containsKey).toList();
	}

	/**
	 * @return what comes after the arguments of this constant
	 */
	String constantBody(String constant, String indentation) {
		List<Members.Method> overriding = this.overrides.get(constant);
		if (overriding == null) {
			return "";
		}
		StringBuilder out = new StringBuilder(" {\n");
		overriding.forEach(method -> method.javaLike(this.isInterfaceMethod(method.name()) ? "public " : "", Objects.requireNonNull(this.bodies.get(method)).statements(), null, out, indentation + "\t"));
		return out.append(indentation).append('}').toString();
	}

	void javaLike(StringBuilder builder, String indentation) {
		for (Members.Method method : this.methods) {
			if (this.isAbstract(method)) {
				method.abstractJavaLike("abstract ", builder, indentation);
			} else {
				method.javaLike("", this.bodies.get(method).statements(), null, builder, indentation);
			}
		}
		if (this.implementation != null) {
			this.implementation.methodsJavaLike(builder, indentation);
		}
	}
}
