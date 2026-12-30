package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.statement.Scope;
import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;
import org.vineflower.javacodegen.vars.Var;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A static or inner class of the generated class. All of its members are declared before any gets its code.
 */
final class NestedClass {
	/**
	 * @param explicitCall the arguments of the {@code this(...)} it starts with, or null
	 */
	record Constructor(@Nullable List<Expression> explicitCall, List<? extends Statement> body) {
	}

	private final ClassType type;
	private final boolean isStatic;
	private final List<Var> fields = new ArrayList<>();
	private final Map<Var, Expression> initializers = new HashMap<>();
	private @Nullable Scope initializerBlock;
	private final List<Members.Method> constructors = new ArrayList<>();
	private final Map<Members.Method, Constructor> constructorBodies = new HashMap<>();
	private boolean creatable = false;
	private final List<Members.Method> methods = new ArrayList<>();
	private final Map<Members.Method, Scope> methodBodies = new HashMap<>();
	private final Set<Object> privateMembers = new HashSet<>();

	/**
	 * @param type with its type parameters as type arguments
	 */
	NestedClass(ClassType type, boolean isStatic) {
		this.type = type;
		this.isStatic = isStatic;
	}

	ClassType type() {
		return this.type;
	}

	/**
	 * Whether it has no instance of the outer class.
	 */
	boolean isStatic() {
		return this.isStatic;
	}

	void addField(Var field, boolean isPrivate) {
		this.fields.add(field);
		this.markPrivate(field, isPrivate);
	}

	void initialize(Var field, Expression value) {
		this.initializers.put(field, value);
	}

	boolean isInitialized(Var field) {
		return this.initializers.containsKey(field);
	}

	void setInitializerBlock(Scope block) {
		this.initializerBlock = block;
	}

	List<Var> fields() {
		return Collections.unmodifiableList(this.fields);
	}

	void addConstructor(Members.Method constructor, boolean isPrivate) {
		this.constructors.add(constructor);
		this.markPrivate(constructor, isPrivate);
	}

	void define(Members.Method constructor, Constructor body) {
		this.constructorBodies.put(constructor, body);
	}

	/**
	 * Whether it declares any.
	 */
	boolean hasConstructors() {
		return !this.constructors.isEmpty();
	}

	/**
	 * The ones it declares, or the implicit one.
	 */
	List<Members.Method> constructors() {
		return this.constructors.isEmpty()
			? List.of(new Members.Method(this.type, this.type.name(), false, this.type.typeParameters(), List.of(), false, this.type))
			: Collections.unmodifiableList(this.constructors);
	}

	/**
	 * Whether everything that runs when an instance is created has been generated.
	 */
	boolean isCreatable() {
		return this.creatable;
	}

	void setCreatable() {
		this.creatable = true;
	}

	void addMethod(Members.Method method, boolean isPrivate) {
		this.methods.add(method);
		this.markPrivate(method, isPrivate);
	}

	void define(Members.Method method, Scope body) {
		this.methodBodies.put(method, body);
	}

	List<Members.Method> methods() {
		return Collections.unmodifiableList(this.methods);
	}

	private void markPrivate(Object member, boolean isPrivate) {
		if (isPrivate) {
			this.privateMembers.add(member);
		}
	}

	private String modifier(Object member) {
		return this.privateMembers.contains(member) ? "private " : "";
	}

	/**
	 * Whether a field of the outer class needs a qualifier here.
	 */
	boolean hidesField(String name) {
		return this.fields.stream().anyMatch(field -> field.name().equals(name));
	}

	boolean hidesMethod(String name) {
		return this.methods.stream().anyMatch(method -> method.name().equals(name));
	}

	/**
	 * The fields of an instance of this type.
	 */
	List<Var> fieldsOf(ClassType instance) {
		Map<TypeVariable, Type> values = instance.values();
		return this.fields.stream()
			.map(field -> values.isEmpty() ? field : new Var(field.name(), TypeVariable.substitute(field.type(), values), field.finalType(), field.kind())).toList();
	}

	/**
	 * The methods that can be called on an instance of this type: only those with a body, so there's no recursion.
	 */
	List<Members.Method> callableOn(ClassType instance) {
		Map<TypeVariable, Type> values = instance.values();
		return this.methods.stream().filter(this.methodBodies::containsKey)
			.map(method -> values.isEmpty() || instance.equals(this.type) ? method : method.substitute(instance, values)).toList();
	}

	void javaLike(StringBuilder builder, String indentation) {
		builder.append(indentation).append(this.isStatic ? "static class " : "class ").append(this.type.name());
		if (this.type.isGeneric()) {
			builder.append(TypeVariable.declaration(this.type.typeParameters()));
		}
		builder.append(" {\n");
		String inner = indentation + "\t";
		for (Var field : this.fields) {
			builder.append(inner).append(this.modifier(field)).append(field.finalType().isDeclared() ? "final " : "").append(field.type().toJava()).append(' ').append(field.name());
			Expression value = this.initializers.get(field);
			if (value != null) {
				builder.append(" = ");
				value.javaLike(builder);
			}
			builder.append(";\n");
		}
		if (this.initializerBlock != null) {
			builder.append(inner).append("{\n");
			this.initializerBlock.statements().forEach(statement -> statement.javaLike(builder, inner + "\t"));
			builder.append(inner).append("}\n");
		}
		builder.append('\n');
		for (Members.Method constructor : this.constructors) {
			Constructor body = this.constructorBodies.get(constructor);
			builder.append(inner).append(this.modifier(constructor)).append(constructor.name());
			constructor.parametersJavaLike(builder);
			builder.append(" {\n");
			if (body.explicitCall() != null) {
				builder.append(inner).append("\tthis");
				Expression.arguments(body.explicitCall(), builder);
				builder.append(";\n");
			}
			body.body().forEach(statement -> statement.javaLike(builder, inner + "\t"));
			builder.append(inner).append("}\n\n");
		}
		this.methods.forEach(method -> method.javaLike(this.modifier(method), this.methodBodies.get(method).statements(), null, builder, inner));
		builder.append(indentation).append("}\n\n");
	}
}
