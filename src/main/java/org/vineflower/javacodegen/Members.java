package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.statement.Scope;
import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.SealedType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the class being generated has besides its test method, in the order of declaration.
 */
public final class Members {
	private final List<RecordType> records = new ArrayList<>();
	private final List<Enum> enums = new ArrayList<>();
	private final List<NestedClass> classes = new ArrayList<>();
	private final List<NestedClass> interfaceMembers = new ArrayList<>();
	private final Map<String, Integer> typeNumbers = new HashMap<>();
	private final List<Field> fields = new ArrayList<>();
	private final List<Method> methods = new ArrayList<>();
	private final Map<Method, Scope> bodies = new HashMap<>();
	private final Map<RecordType, RecordBody> recordBodies = new HashMap<>();
	private @Nullable SealedType sealed;
	private @Nullable SealedType genericSealed;
	private boolean sealedUsable = false;
	private final Map<Type, Expression> implementations = new HashMap<>();

	/**
	 * @param arguments for each constant, the values of the fields
	 */
	public record Enum(EnumType type, List<List<Expression>> arguments, EnumMethods methods) {
		void javaLike(@Nullable String result, StringBuilder builder, String indentation) {
			List<String> suffixes = new ArrayList<>();
			for (int i = 0; i < this.arguments.size(); i++) {
				StringBuilder rendered = new StringBuilder();
				if (!this.arguments.get(i).isEmpty()) {
					Expression.arguments(this.arguments.get(i), rendered);
				}
				suffixes.add(rendered + this.methods.constantBody(this.type.constants().get(i), indentation + "\t"));
			}
			StringBuilder body = new StringBuilder();
			this.methods.javaLike(body, indentation + "\t");
			this.type.declarationJavaLike(suffixes, result, body.toString(), builder, indentation);
		}
	}

	/**
	 * @param owner       the nested class it's a static field of, null for the generated class itself
	 * @param name        without the owner, which the variable does have
	 * @param initializer null for the default value
	 */
	public record Field(@Nullable Type owner, String name, Var var, Expression initializer) {
		Field(Var var, Expression initializer) {
			this(null, var.name(), var, initializer);
		}

		public void javaLike(StringBuilder builder, String indentation) {
			builder.append(indentation);
			if (this.var.kind() == Var.Kind.STATIC_FIELD) {
				builder.append("static ");
			}
			if (this.var.finalType().isDeclared()) {
				builder.append("final ");
			}
			this.var.type().javaLike(builder);
			builder.append(' ').append(this.name);
			if (this.initializer != null) {
				builder.append(" = ");
				this.initializer.javaLike(builder);
			}
			builder.append(";\n");
		}
	}

	/**
	 * What a record has besides its static methods.
	 *
	 * @param constructor the body of its compact constructor, or null
	 * @param accessors   the ones it declares itself
	 */
	public record RecordBody(@Nullable Scope constructor, Map<Method, Scope> accessors) {
		void javaLike(RecordType type, StringBuilder builder, String indentation) {
			if (this.constructor != null) {
				builder.append(indentation).append(type.name()).append(" {\n");
				this.constructor.statements().forEach(statement -> statement.javaLike(builder, indentation + "\t"));
				builder.append(indentation).append("}\n\n");
			}
			this.accessors.forEach((method, body) -> method.javaLike("public ", body.statements(), null, builder, indentation));
		}
	}

	/**
	 * Also a constructor of a class, which returns that class and has its type parameters.
	 *
	 * @param owner      the record, class or interface it's declared in, null for the generated class itself
	 * @param typeParameters empty for a method that isn't generic
	 * @param varargs    whether the last parameter, an array, is declared as {@code T...}
	 * @param returnType null for void
	 * @param thrown     the checked exceptions it declares
	 */
	public record Method(@Nullable Type owner, String name, boolean isStatic, List<TypeVariable> typeParameters, List<Var> parameters, boolean varargs, Type returnType, List<Type> thrown) {
		Method(@Nullable Type owner, String name, boolean isStatic, List<TypeVariable> typeParameters, List<Var> parameters, boolean varargs, Type returnType) {
			this(owner, name, isStatic, typeParameters, parameters, varargs, returnType, List.of());
		}

		/**
		 * @param result returned after the body, or null
		 */
		public void javaLike(String modifiers, List<? extends Statement> body, @Nullable Expression result, StringBuilder builder, String indentation) {
			this.signatureJavaLike(modifiers, builder, indentation);
			builder.append(" {\n");
			body.forEach(statement -> statement.javaLike(builder, indentation + "\t"));
			if (result != null) {
				builder.append(indentation).append("\treturn ");
				result.javaLike(builder);
				builder.append(";\n");
			}
			builder.append(indentation).append("}\n\n");
		}

		void abstractJavaLike(String modifiers, StringBuilder builder, String indentation) {
			this.signatureJavaLike(modifiers, builder, indentation);
			builder.append(";\n\n");
		}

		private void signatureJavaLike(String modifiers, StringBuilder builder, String indentation) {
			builder.append(indentation).append(modifiers).append(this.isStatic ? "static " : "");
			if (!this.typeParameters.isEmpty()) {
				builder.append(TypeVariable.declaration(this.typeParameters)).append(' ');
			}
			if (this.returnType == null) {
				builder.append("void");
			} else {
				this.returnType.javaLike(builder);
			}
			builder.append(' ').append(this.name);
			this.parametersJavaLike(builder);
		}

		/**
		 * And what it throws.
		 */
		void parametersJavaLike(StringBuilder builder) {
			builder.append('(');
			for (int i = 0; i < this.parameters.size(); i++) {
				Var parameter = this.parameters.get(i);
				if (i > 0) {
					builder.append(", ");
				}
				if (parameter.finalType().isDeclared()) {
					builder.append("final ");
				}
				if (this.varargs && i == this.parameters.size() - 1) {
					((ArrayType) parameter.type()).componentType().javaLike(builder);
					builder.append("...");
				} else {
					parameter.type().javaLike(builder);
				}
				builder.append(' ').append(parameter.name());
			}
			builder.append(')');
			if (!this.thrown.isEmpty()) {
				builder.append(" throws ").append(this.thrown.stream().map(Type::toJava).collect(Collectors.joining(", ")));
			}
		}

		/**
		 * As a member of a class with these values for its type parameters.
		 */
		Method substitute(Type owner, Map<TypeVariable, Type> values) {
			return new Method(owner, this.name, this.isStatic, this.typeParameters, this.parameters.stream()
				.map(parameter -> new Var(parameter.name(), TypeVariable.substitute(parameter.type(), values), parameter.finalType())).toList(),
				this.varargs, this.returnType == null ? null : TypeVariable.substitute(this.returnType, values), this.thrown);
		}
	}

	/**
	 * How many types of each kind there are, to remove those of a block again after it.
	 */
	record TypeCounts(int records, int enums, int classes, int implementations) {
	}

	TypeCounts typeCounts() {
		return new TypeCounts(this.records.size(), this.enums.size(), this.classes.size(), this.interfaceMembers.size());
	}

	/**
	 * {@code Class3}: not the name of a type around it, also when code can't use that one there.
	 */
	String nextTypeName(String prefix) {
		return prefix + this.typeNumbers.merge(prefix, 1, Integer::sum);
	}

	Map<String, Integer> typeNumbers() {
		return Map.copyOf(this.typeNumbers);
	}

	/**
	 * After the code of a member, so that the local types of the next one can have the same names.
	 */
	void resetTypeNumbers(Map<String, Integer> numbers) {
		this.typeNumbers.clear();
		this.typeNumbers.putAll(numbers);
	}

	void removeTypesSince(TypeCounts counts) {
		this.records.subList(counts.records(), this.records.size()).clear();
		this.enums.subList(counts.enums(), this.enums.size()).clear();
		this.classes.subList(counts.classes(), this.classes.size()).clear();
		this.interfaceMembers.subList(counts.implementations(), this.interfaceMembers.size()).clear();
	}

	/**
	 * Removes the local classes until {@link #restoreClasses}, for code in a static context. That can use a local interface.
	 *
	 * @return the classes with those
	 */
	List<NestedClass> removeLocalClasses() {
		List<NestedClass> out = List.copyOf(this.classes);
		this.classes.removeIf(declaration -> declaration.isLocal() && !declaration.isInterface());
		return out;
	}

	void restoreClasses(List<NestedClass> classes) {
		this.classes.clear();
		this.classes.addAll(classes);
	}

	void add(RecordType type) {
		this.records.add(type);
	}

	/**
	 * Removes the records until they are added again, to define each while only the ones before it exist.
	 */
	List<RecordType> removeRecords() {
		List<RecordType> out = List.copyOf(this.records);
		this.records.clear();
		return out;
	}

	void define(RecordType type, RecordBody body) {
		this.recordBodies.put(type, body);
	}

	/**
	 * The records declared so far, generic ones with their type parameters as type arguments.
	 */
	List<RecordType> records() {
		return Collections.unmodifiableList(this.records);
	}

	void add(Enum declaration) {
		this.enums.add(declaration);
	}

	/**
	 * The enums declared so far.
	 */
	List<EnumType> enums() {
		return this.enums.stream().map(Enum::type).toList();
	}

	List<EnumMethods> enumMethods() {
		return this.enums.stream().map(Enum::methods).toList();
	}

	void setSealed(@Nullable SealedType type, @Nullable SealedType generic) {
		this.sealed = type;
		this.genericSealed = generic;
		this.sealedUsable = true;
	}

	void setSealedUsable(boolean usable) {
		this.sealedUsable = usable;
	}

	/**
	 * Whether the code being generated can use the sealed interfaces, if there are any.
	 */
	boolean isSealedUsable() {
		return this.sealedUsable;
	}

	/**
	 * The sealed interface that some of the records and enums implement, or null.
	 */
	@Nullable SealedType sealed() {
		return this.sealedUsable ? this.sealed : null;
	}

	/**
	 * The declaration of the one with type parameters, or null.
	 */
	@Nullable SealedType genericSealed() {
		return this.sealedUsable ? this.genericSealed : null;
	}

	/**
	 * @param result what the method of the sealed interface returns for this record or enum
	 */
	void implement(Type type, Expression result) {
		this.implementations.put(type, result);
	}

	private @Nullable String implementation(Type type) {
		Expression result = this.implementations.get(type);
		return result == null ? null : result.toJava();
	}

	void add(NestedClass declaration) {
		this.classes.add(declaration);
	}

	/**
	 * The classes and interfaces declared so far.
	 */
	List<NestedClass> classes() {
		return Collections.unmodifiableList(this.classes);
	}

	/**
	 * Also for a record or enum as a class.
	 */
	NestedClass declaration(ClassType type) {
		return Stream.concat(this.classes.stream(), this.interfaceMembers.stream()).filter(declaration -> declaration.type().name().equals(type.name())).findFirst().orElseThrow();
	}

	void addImplementation(NestedClass declaration) {
		this.interfaceMembers.add(declaration);
	}

	/**
	 * The records and enums declared so far that implement interfaces besides the sealed one.
	 */
	List<NestedClass> implementations() {
		return Collections.unmodifiableList(this.interfaceMembers);
	}

	private void implementationJavaLike(Type type, StringBuilder builder, String indentation) {
		ClassType declared = ClassType.of(type);
		if (declared != null) {
			this.declaration(declared).methodsJavaLike(builder, indentation);
		}
	}

	int fieldCount() {
		return this.fields.size();
	}

	void add(Field field) {
		this.fields.add(field);
	}

	int methodCount() {
		return this.methods.size();
	}

	/**
	 * Adds a method without a body, which can't be called yet.
	 */
	void declare(Method method) {
		this.methods.add(method);
	}

	void define(Method method, Scope body) {
		this.bodies.put(method, body);
	}

	/**
	 * The declared methods, also those without a body yet.
	 */
	List<Method> methods() {
		return Collections.unmodifiableList(this.methods);
	}

	/**
	 * Every declared method with this name. A call can select any of them, so code can only be generated once they're all declared.
	 */
	List<Method> overloads(String name) {
		return this.methods.stream().filter(method -> method.name().equals(name)).toList();
	}

	/**
	 * The methods with a body that code in a static or instance member can call. A method only
	 * calls earlier ones, so there's no recursion. The recursive ones can call each other, so those count as one.
	 */
	List<Method> callable(boolean fromStatic) {
		boolean recursiveComplete = this.recursive(false).stream().allMatch(this.bodies::containsKey);
		return this.methods.stream().filter(method -> this.bodies.containsKey(method) && (!fromStatic || method.isStatic()))
			.filter(method -> recursiveComplete || Recursion.depthOf(method) == null).toList();
	}

	/**
	 * The methods that a recursive one can call, also those without a body yet.
	 */
	List<Method> recursive(boolean fromStatic) {
		return this.methods.stream().filter(method -> Recursion.depthOf(method) != null && (!fromStatic || method.isStatic())).toList();
	}

	/**
	 * Whether it's one of the generated class, or a static one of a nested class.
	 */
	boolean isField(Var var) {
		return this.fields.stream().anyMatch(field -> field.var() == var);
	}

	/**
	 * The fields declared so far that code in a static or instance member can use.
	 */
	VarsEntry visibleFields(boolean isStatic) {
		return this.visibleFields(isStatic, UnaryOperator.identity());
	}

	/**
	 * @param access how code refers to a field
	 */
	VarsEntry visibleFields(boolean isStatic, UnaryOperator<Var> access) {
		VarsEntry out = new VarsEntry();
		for (Field field : this.fields) {
			if (!isStatic || field.var().kind() == Var.Kind.STATIC_FIELD) {
				// a field without an initializer has its default value
				out.create(access.apply(field.var()), true);
			}
		}
		return out;
	}

	void javaLike(StringBuilder builder, String indentation) {
		if (this.sealed != null) {
			this.sealed.declarationJavaLike(builder, indentation);
		}
		if (this.genericSealed != null) {
			this.genericSealed.declarationJavaLike(builder, indentation);
		}
		this.enums.forEach(declaration -> declaration.javaLike(this.implementation(declaration.type()), builder, indentation));
		for (RecordType type : this.records) {
			StringBuilder body = new StringBuilder();
			this.recordBodies.get(type).javaLike(type, body, indentation + "\t");
			this.implementationJavaLike(type, body, indentation + "\t");
			this.methodsJavaLike(type, body, indentation + "\t");
			type.declarationJavaLike(this.implementation(type), body.toString(), builder, indentation);
		}
		this.classesJavaLike(null, builder, indentation);
		this.fieldsJavaLike(null, builder, indentation);
		this.methodsJavaLike(null, builder, indentation);
	}

	/**
	 * @param outer the class they are members of, null for the generated class itself
	 */
	private void classesJavaLike(@Nullable NestedClass outer, StringBuilder builder, String indentation) {
		for (NestedClass declaration : this.classes) {
			if (declaration.outer() == outer) {
				StringBuilder members = new StringBuilder();
				this.fieldsJavaLike(declaration.type(), members, indentation + "\t");
				this.methodsJavaLike(declaration.type(), members, indentation + "\t");
				this.classesJavaLike(declaration, members, indentation + "\t");
				declaration.javaLike(members.toString(), builder, indentation);
			}
		}
	}

	private void fieldsJavaLike(@Nullable Type owner, StringBuilder builder, String indentation) {
		List<Field> declared = this.fields.stream().filter(field -> Objects.equals(field.owner(), owner)).toList();
		declared.forEach(field -> field.javaLike(builder, indentation));
		if (!declared.isEmpty()) {
			builder.append('\n');
		}
	}

	private void methodsJavaLike(@Nullable Type owner, StringBuilder builder, String indentation) {
		this.methods.stream().filter(method -> Objects.equals(method.owner(), owner))
			.forEach(method -> method.javaLike("", this.bodies.get(method).statements(), null, builder, indentation));
	}
}
