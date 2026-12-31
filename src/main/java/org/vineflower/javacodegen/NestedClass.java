package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.statement.Scope;
import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * A static or inner class of the generated class, a local class, or an interface. All of its members are declared before any gets its code.
 * Also the methods of a record or enum that implement interfaces.
 */
final class NestedClass {
	static final String CLOSE = "close";
	static final String COMPARE_TO = "compareTo";
	static final String ITERATOR = "iterator";
	static final String HAS_NEXT = "hasNext";
	static final String NEXT = "next";
	static final String TO_STRING = "toString";
	static final String EQUALS = "equals";
	static final String HASH_CODE = "hashCode";
	/**
	 * The methods of Object, which every class has, and which code can call without saying so: {@code "" + x}.
	 */
	static final Set<String> OBJECT_METHODS = Set.of(TO_STRING, EQUALS, HASH_CODE);
	private static final Set<String> LIBRARY_METHODS = Set.of(CLOSE, COMPARE_TO, ITERATOR, HAS_NEXT, NEXT, TO_STRING, EQUALS, HASH_CODE);

	/**
	 * @param prologue     the statements before the explicit call
	 * @param explicitCall the call of another constructor, or null
	 */
	record Constructor(List<? extends Statement> prologue, @Nullable ConstructorCall explicitCall, List<? extends Statement> body) {
	}

	/**
	 * @param keyword {@code this} or {@code super}
	 */
	record ConstructorCall(String keyword, List<Expression> arguments) {
	}

	/**
	 * Where a local class is declared.
	 *
	 * @param instance      the class it has an instance of besides the generated class itself, or null
	 * @param around        the innermost class around it, whose members it can hide; also without an instance of that
	 * @param vars          what its code can use, all of them effectively final locals or fields
	 * @param typeVariables those of the class and method around it
	 * @param reifiable     whether a value can be tested for it, not when it's in an instance of a generic class
	 * @param lambda        identifies the lambda directly around it, or null
	 * @param isolation     identifies the isolated code it's in, or null
	 */
	record Surroundings(@Nullable NestedClass instance, @Nullable NestedClass around, VarsEntry vars, List<TypeVariable> typeVariables, boolean reifiable, @Nullable Object lambda,
		@Nullable Object isolation) {
	}

	private final ClassType type;
	private final @Nullable Surroundings surroundings;
	private final @Nullable NestedClass outer;
	private final boolean isInner;
	private final @Nullable NestedClass parent;
	private final List<NestedClass> interfaces;
	private final List<NestedClass> children = new ArrayList<>();
	private final Type valueType;
	private final List<Var> implicitFields = new ArrayList<>();
	private final List<Predicate<String>> overridden = new ArrayList<>();
	private boolean isAbstract = false;
	private boolean created = false;
	private final Set<Members.Method> abstractMethods = new HashSet<>();
	private final boolean isStatic;
	private final List<Var> fields = new ArrayList<>();
	private final Map<Var, Expression> initializers = new HashMap<>();
	private @Nullable Scope initializerBlock;
	private @Nullable Scope staticBlock;
	private final List<Members.Method> constructors = new ArrayList<>();
	private final Map<Members.Method, Constructor> constructorBodies = new HashMap<>();
	private boolean initializable = false;
	private final List<Members.Method> methods = new ArrayList<>();
	private final Map<Members.Method, Scope> methodBodies = new HashMap<>();
	private final Set<Object> privateMembers = new HashSet<>();
	private final List<Members.Field> constants = new ArrayList<>();

	/**
	 * @param type         with its type parameters as type arguments
	 * @param parent       the class it extends, or null
	 * @param interfaces   in the same order as in the type
	 * @param isStatic     whether it has no instance of the generated class
	 * @param surroundings null for a class that isn't local
	 * @param outer        the nested class it's a member of, or null
	 * @param isInner      whether it has an instance of the class it's a member of
	 */
	NestedClass(ClassType type, @Nullable NestedClass parent, List<NestedClass> interfaces, boolean isStatic, @Nullable Surroundings surroundings, @Nullable NestedClass outer, boolean isInner) {
		this(type, type, parent, interfaces, isStatic, surroundings, outer, isInner);
	}

	/**
	 * @param valueType the record or enum
	 * @param type      that one as a class
	 */
	NestedClass(Type valueType, ClassType type, List<NestedClass> interfaces, @Nullable Surroundings surroundings) {
		this(valueType, type, null, interfaces, true, surroundings, null, false);
	}

	private NestedClass(Type valueType, ClassType type, @Nullable NestedClass parent, List<NestedClass> interfaces, boolean isStatic, @Nullable Surroundings surroundings, @Nullable NestedClass outer,
		boolean isInner) {
		this.valueType = valueType;
		this.surroundings = surroundings;
		this.outer = outer;
		this.isInner = isInner;
		this.type = type;
		this.parent = parent;
		this.interfaces = List.copyOf(interfaces);
		this.supertypes().forEach(supertype -> supertype.children.add(this));
		this.isStatic = isStatic;
	}

	ClassType type() {
		return this.type;
	}

	/**
	 * What an instance has as its type: this class, or the record or enum.
	 */
	Type valueType() {
		return this.valueType;
	}

	/**
	 * What code in it can use besides its fields: the components of a record, and a record or enum itself.
	 */
	List<Var> implicitFields() {
		return Collections.unmodifiableList(this.implicitFields);
	}

	void addImplicitField(Var field) {
		this.implicitFields.add(field);
	}

	@Nullable Surroundings surroundings() {
		return this.surroundings;
	}

	/**
	 * Whether code outside it creates an instance of it.
	 */
	boolean isCreated() {
		return this.created;
	}

	void markCreated() {
		this.created = true;
	}

	boolean isLocal() {
		return this.surroundings != null;
	}

	/**
	 * Whether an array can have it as its elements and an Object can be tested for it.
	 */
	boolean isReifiable() {
		return !this.type.isGeneric() && (this.surroundings == null || this.surroundings.reifiable());
	}

	/**
	 * The innermost class around this one, or null.
	 */
	@Nullable NestedClass around() {
		return this.surroundings == null ? this.outer : this.surroundings.around();
	}

	/**
	 * The innermost class around this one that it has an instance of besides the generated class itself, or null.
	 */
	@Nullable NestedClass enclosingInstance() {
		return this.surroundings == null ? this.isInner ? this.outer : null : this.surroundings.instance();
	}

	/**
	 * The nested class or interface it's a member of. Null for a member of the generated class itself, and for a local class.
	 */
	@Nullable NestedClass outer() {
		return this.outer;
	}

	/**
	 * Whether it's a member with an instance of the class it's in.
	 */
	boolean isInner() {
		return this.isInner;
	}

	/**
	 * Its own and those of the code around it.
	 */
	List<TypeVariable> visibleTypeVariables() {
		return this.surroundings == null ? this.type.typeParameters()
			: Stream.concat(this.surroundings.typeVariables().stream(), this.type.typeParameters().stream()).toList();
	}

	@Nullable NestedClass parent() {
		return this.parent;
	}

	boolean isInterface() {
		return this.type.isInterface();
	}

	/**
	 * What it extends and implements, in the same order as {@link ClassType#supertypes}.
	 */
	private List<NestedClass> supertypes() {
		return Stream.concat(Stream.ofNullable(this.parent), this.interfaces.stream()).toList();
	}

	/**
	 * Itself and everything it extends and implements, also indirectly.
	 */
	Stream<NestedClass> withSupertypes() {
		return Stream.concat(Stream.of(this), this.supertypes().stream().flatMap(NestedClass::withSupertypes));
	}

	/**
	 * The constants of an interface.
	 */
	List<Members.Field> constants() {
		return Collections.unmodifiableList(this.constants);
	}

	void addConstant(Members.Field constant) {
		this.constants.add(constant);
	}

	List<NestedClass> children() {
		return Collections.unmodifiableList(this.children);
	}

	boolean isAbstract() {
		return this.isAbstract;
	}

	void setAbstract() {
		this.isAbstract = true;
	}

	/**
	 * Whether it has no instance of the generated class itself. An inner class of a static one doesn't either.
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

	void setStaticBlock(Scope block) {
		this.staticBlock = block;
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
			? List.of(new Members.Method(this.type, this.type.simpleName(), false, this.type.typeParameters(), List.of(), false, this.type))
			: Collections.unmodifiableList(this.constructors);
	}

	/**
	 * Whether everything that runs when an instance is created has been generated.
	 */
	boolean isInitializable() {
		return this.initializable;
	}

	void setInitializable() {
		this.initializable = true;
	}

	void addMethod(Members.Method method, boolean isPrivate) {
		this.methods.add(method);
		this.markPrivate(method, isPrivate);
	}

	void setAbstract(Members.Method method) {
		this.abstractMethods.add(method);
	}

	boolean isAbstract(Members.Method method) {
		return this.abstractMethods.contains(method);
	}

	/**
	 * Whether a subclass that isn't abstract has to implement this method.
	 */
	boolean leavesAbstract(String name) {
		return this.declaresMethod(name)
			? this.abstractMethods.stream().anyMatch(method -> method.name().equals(name))
			: this.supertypes().stream().anyMatch(supertype -> supertype.leavesAbstract(name));
	}

	/**
	 * Whether it declares the method itself.
	 */
	boolean declaresMethod(String name) {
		return this.methods.stream().anyMatch(method -> method.name().equals(name));
	}

	boolean isOverriddenBelow(String name) {
		return this.children.stream().anyMatch(child -> child.declaresMethod(name) || child.isOverriddenBelow(name));
	}

	boolean isPrivate(Object member) {
		return this.privateMembers.contains(member);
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

	private String methodModifiers(Members.Method method) {
		String modifiers = this.modifier(method);
		if (this.isInterface()) {
			return this.isAbstract(method) || this.isPrivate(method) ? modifiers : "default ";
		}
		return (this.isDeclaredInInterface(method.name()) || LIBRARY_METHODS.contains(method.name()) ? "public " : modifiers) + (this.isAbstract(method) ? "abstract " : "");
	}

	private boolean isDeclaredInInterface(String name) {
		return this.withSupertypes().anyMatch(supertype -> supertype.isInterface() && supertype.declaresMethod(name));
	}

	/**
	 * Whether a field of the outer class needs a qualifier here.
	 */
	boolean hidesField(String name) {
		return this.fields.stream().anyMatch(field -> field.name().equals(name)) || this.parent != null && this.parent.hidesField(name);
	}

	boolean hidesMethod(String name) {
		return this.declaresMethod(name) || this.inheritsMethod(name);
	}

	boolean inheritsMethod(String name) {
		return this.supertypes().stream().anyMatch(supertype -> supertype.hidesMethod(name));
	}

	/**
	 * The fields of an instance of this type, also the inherited ones.
	 */
	List<Var> fieldsOf(ClassType instance) {
		Map<TypeVariable, Type> values = instance.values();
		List<Var> out = new ArrayList<>(this.fields.stream()
			.map(field -> values.isEmpty() ? field : new Var(field.name(), TypeVariable.substitute(field.type(), values), field.finalType(), field.kind()).withConstantValue(field.constantValue())).toList());
		out.addAll(this.inheritedFields(instance));
		return out;
	}

	List<Var> inheritedFields(ClassType instance) {
		return this.parent == null ? List.of() : this.parent.inheritableFields(instance.supertype()).stream()
			.filter(field -> this.fields.stream().noneMatch(own -> own.name().equals(field.name()))).toList();
	}

	/**
	 * The fields that a subclass of this type inherits.
	 */
	List<Var> inheritableFields(ClassType instance) {
		return this.fieldsOf(instance).stream().filter(field -> !this.isPrivateField(field.name())).toList();
	}

	private boolean isPrivateField(String name) {
		return this.fields.stream().anyMatch(field -> field.name().equals(name) && this.isPrivate(field));
	}

	/**
	 * The methods that a subclass of this type inherits.
	 */
	List<Members.Method> inheritableMethods(ClassType instance) {
		Map<TypeVariable, Type> values = instance.values();
		List<Members.Method> out = new ArrayList<>(this.methods.stream().filter(method -> !this.isPrivate(method)).map(method -> method.substitute(instance, values)).toList());
		out.addAll(this.inheritedMethods(instance));
		return out;
	}

	/**
	 * The methods of its supertypes that it doesn't override.
	 */
	List<Members.Method> inheritedMethods(ClassType instance) {
		return this.fromSupertypes(instance, NestedClass::inheritableMethods).filter(method -> !this.declaresMethod(method.name())).toList();
	}

	private Stream<Members.Method> fromSupertypes(ClassType instance, BiFunction<NestedClass, ClassType, List<Members.Method>> methods) {
		List<NestedClass> declarations = this.supertypes();
		List<ClassType> instances = instance.supertypes();
		return IntStream.range(0, declarations.size()).boxed().flatMap(i -> methods.apply(declarations.get(i), instances.get(i)).stream());
	}

	/**
	 * Whether it overrides a method of Object.
	 */
	boolean hasObjectMethods() {
		return this.methods.stream().anyMatch(method -> OBJECT_METHODS.contains(method.name()));
	}

	/**
	 * Whether each of those has its body.
	 */
	boolean areObjectMethodsComplete() {
		return this.methods.stream().filter(method -> OBJECT_METHODS.contains(method.name())).allMatch(this.methodBodies::containsKey);
	}

	/**
	 * Whether every method that a call of this one can end up in has its body.
	 */
	private boolean isComplete(Members.Method method) {
		return (this.methodBodies.containsKey(method) || this.isAbstract(method))
			&& (this.isPrivate(method) || this.areOverridesComplete(method.name()));
	}

	private boolean isCompleteBelow(String name) {
		return this.methods.stream().filter(method -> method.name().equals(name)).allMatch(this::isComplete) && this.areOverridesComplete(name);
	}

	private boolean areOverridesComplete(String name) {
		return this.overridden.stream().allMatch(test -> test.test(name)) && this.children.stream().allMatch(child -> child.isCompleteBelow(name));
	}

	/**
	 * @param isComplete whether every override of a method with this name has its body, in something other than a subclass
	 */
	void addOverrides(Predicate<String> isComplete) {
		this.overridden.add(isComplete);
	}

	/**
	 * The methods that {@code super} can call in a subclass, which don't end up in an override.
	 *
	 * @param instance this type as the superclass or an interface
	 */
	List<Members.Method> callableBySuper(ClassType instance) {
		return this.inheritableMethods(instance).stream().filter(method -> this.hasBody(method.name())).toList();
	}

	private boolean hasBody(String name) {
		return this.declaresMethod(name)
			? this.methodBodies.keySet().stream().anyMatch(method -> method.name().equals(name))
			: this.supertypes().stream().anyMatch(supertype -> supertype.hasBody(name));
	}

	/**
	 * The methods that can be called on an instance of this type: only those with all of their bodies, so there's no recursion.
	 */
	List<Members.Method> callableOn(ClassType instance) {
		Map<TypeVariable, Type> values = instance.values();
		List<Members.Method> out = new ArrayList<>(this.methods.stream().filter(this::isComplete)
			.map(method -> values.isEmpty() || instance.equals(this.type) ? method : method.substitute(instance, values)).toList());
		this.fromSupertypes(instance, (supertype, type) -> supertype.callableOn(type).stream().filter(method -> !supertype.isPrivateMethod(method.name())).toList())
			.filter(method -> !this.declaresMethod(method.name())).forEach(out::add);
		return out;
	}

	/**
	 * What a try statement here calls when it has an instance of this type as its resource. Null when it can't have one.
	 */
	@Nullable Members.Method closeMethod(ClassType instance) {
		return instance.isCloseable() ? this.callableOn(instance).stream().filter(method -> method.name().equals(CLOSE)).findFirst().orElse(null) : null;
	}

	private boolean isPrivateMethod(String name) {
		return this.methods.stream().anyMatch(method -> method.name().equals(name) && this.isPrivate(method));
	}

	/**
	 * @param staticMembers rendered already, as are the classes in it
	 */
	void javaLike(String staticMembers, StringBuilder builder, String indentation) {
		builder.append(indentation);
		if (this.isInterface()) {
			builder.append("interface ");
		} else {
			builder.append(!this.isInner && !this.isLocal() ? "static " : "").append(this.isAbstract ? "abstract " : "").append("class ");
		}
		builder.append(this.type.simpleName());
		if (this.type.isGeneric()) {
			builder.append(TypeVariable.declaration(this.type.typeParameters()));
		}
		if (this.parent != null) {
			builder.append(" extends ").append(this.type.supertype().toJava());
		}
		this.type.libraryTypes().stream().filter(type -> type instanceof BasicType basic && basic.isException()).forEach(type -> builder.append(" extends ").append(type.toJava()));
		List<Type> interfaces = this.type.implemented();
		if (!interfaces.isEmpty()) {
			builder.append(this.isInterface() ? " extends " : " implements ").append(interfaces.stream().map(Type::toJava).collect(Collectors.joining(", ")));
		}
		builder.append(" {\n");
		String inner = indentation + "\t";
		this.constants.forEach(constant -> constant.javaLike(builder, inner));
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
		if (this.staticBlock != null) {
			builder.append(inner).append("static {\n");
			this.staticBlock.statements().forEach(statement -> statement.javaLike(builder, inner + "\t"));
			builder.append(inner).append("}\n");
		}
		builder.append('\n');
		for (Members.Method constructor : this.constructors) {
			Constructor body = this.constructorBodies.get(constructor);
			builder.append(inner).append(this.modifier(constructor)).append(constructor.name());
			constructor.parametersJavaLike(builder);
			builder.append(" {\n");
			body.prologue().forEach(statement -> statement.javaLike(builder, inner + "\t"));
			if (body.explicitCall() != null) {
				builder.append(inner).append('\t').append(body.explicitCall().keyword());
				Expression.arguments(body.explicitCall().arguments(), builder);
				builder.append(";\n");
			}
			body.body().forEach(statement -> statement.javaLike(builder, inner + "\t"));
			builder.append(inner).append("}\n\n");
		}
		this.methodsJavaLike(builder, inner);
		builder.append(staticMembers).append(indentation).append("}\n\n");
	}

	void methodsJavaLike(StringBuilder builder, String indentation) {
		for (Members.Method method : this.methods) {
			if (this.isAbstract(method)) {
				method.abstractJavaLike(this.methodModifiers(method), builder, indentation);
			} else {
				method.javaLike(this.methodModifiers(method), this.methodBodies.get(method).statements(), null, builder, indentation);
			}
		}
	}
}
