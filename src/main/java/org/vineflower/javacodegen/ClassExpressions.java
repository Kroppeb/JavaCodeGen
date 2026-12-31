package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.FieldAccessExpression;
import org.vineflower.javacodegen.expression.InstanceMethodInvocationExpression;
import org.vineflower.javacodegen.expression.MethodReferenceExpression;
import org.vineflower.javacodegen.expression.NewClassExpression;
import org.vineflower.javacodegen.expression.SuperExpression;
import org.vineflower.javacodegen.expression.ThisExpression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;
import org.vineflower.javacodegen.types.WildcardType;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Creates instances of the nested classes and uses their members.
 */
final class ClassExpressions {
	private final Random random;
	private final FeatureSelector selector;
	private final ExpressionCreator expressions;
	private final Creator creator;
	private final TypeCreator typeCreator;

	ClassExpressions(Random random, FeatureSelector selector, TypeCreator typeCreator, ExpressionCreator expressions, Creator creator) {
		this.typeCreator = typeCreator;
		this.random = random;
		this.selector = selector;
		this.expressions = expressions;
		this.creator = creator;
	}

	/**
	 * The classes that code here can create an instance of.
	 */
	List<ClassType> creatable() {
		return this.creator.classes().stream().filter(this::isCreatable).map(NestedClass::type).toList();
	}

	private boolean isCreatable(NestedClass declaration) {
		return !declaration.isAbstract() && this.isInitializable(declaration);
	}

	private boolean isInitializable(NestedClass declaration) {
		return declaration.isInitializable() && !this.creator.isIsolatedFrom(declaration) && !this.creator.isUncreatable(declaration)
			&& (declaration.outer() != null || declaration.isStatic() || this.creator.hasOuterInstance());
	}

	/**
	 * Whether there is an instance of the class it's in, or one can be created here.
	 */
	private boolean hasOuter(NestedClass declaration, VarsEntry vars) {
		return declaration.isLocal() || this.creator.hasInstanceFor(declaration) || !this.outerInstances(declaration, vars).isEmpty();
	}

	/**
	 * What code here can create an instance of this member of another nested class in.
	 */
	private List<Supplier<Expression>> outerInstances(NestedClass declaration, VarsEntry vars) {
		NestedClass outer = declaration.outer();
		List<Supplier<Expression>> out = new ArrayList<>();
		for (Var instance : instances(vars)) {
			// javac rejects e.new Class1() for the parameter of a multi-catch: "unexpected type"
			boolean multiCatch = instance.finalType() == FinalType.IMPLICIT_FINAL && !instance.isField();
			if (!multiCatch && this.creator.declaration((ClassType) instance.type()).withSupertypes().anyMatch(supertype -> supertype == outer)) {
				out.add(() -> this.expressions.read(instance));
			}
		}
		for (ThisExpression instance : this.creator.enclosingInstances()) {
			if (this.creator.declaration(instance.type()).withSupertypes().anyMatch(supertype -> supertype == outer)) {
				out.add(() -> instance);
			}
		}
		if (out.isEmpty() || this.random.nextInt(4) == 0) {
			List<MethodInstance> constructors = this.constructors(outer.type(), vars);
			if (!constructors.isEmpty()) {
				out.add(() -> this.create(outer.type(), constructors, vars, 1, false));
			}
		}
		return out;
	}

	/**
	 * The constructors that code here can call.
	 */
	List<MethodInstance> constructors(ClassType type, VarsEntry vars) {
		NestedClass declaration = this.creator.declaration(type);
		return this.isCreatable(declaration) && this.hasOuter(declaration, vars) ? this.selectable(declaration.constructors(), type, vars) : List.of();
	}

	/**
	 * The constructors that an anonymous subclass here can call. Not for an exception, which has the name of its class in its text.
	 */
	List<MethodInstance> superConstructors(ClassType type, VarsEntry vars) {
		NestedClass declaration = this.creator.declaration(type);
		return !type.isException() && this.isInitializable(declaration) && this.hasOuter(declaration, vars) && this.creator.canExtendHere(declaration) ? this.selectable(declaration.constructors(), type, vars) : List.of();
	}

	/**
	 * Those of the constructors that a call with parentheses can select.
	 */
	List<MethodInstance> selectable(List<Members.Method> constructors, ClassType type, VarsEntry vars) {
		return constructors.stream()
			.filter(constructor -> this.expressions.canCall(constructor, vars))
			.map(constructor -> MethodInstance.of(constructor, type))
			.filter(instance -> Overloads.isSelectable(constructors, instance, type.typeArguments()))
			.toList();
	}

	/**
	 * @param typed whether the instance goes somewhere that has this type, so javac can infer the type arguments
	 */
	Expression create(ClassType type, List<MethodInstance> constructors, VarsEntry vars, int depth, boolean typed) {
		NestedClass declaration = this.creator.declaration(type);
		MethodInstance constructor = constructors.get(this.random.nextInt(constructors.size()));
		List<Expression> arguments = this.expressions.createArguments(declaration.constructors(), constructor, vars, depth - 1);
		boolean diamond = typed && this.isInferable(type, constructor, arguments) && this.random.nextInt(3) != 0;
		this.creator.markCreated(declaration);
		return new NewClassExpression(type, this.maybeOuterInstance(declaration, vars), diamond, arguments);
	}

	/**
	 * What to create an instance of an inner class in, null to leave it out.
	 */
	@Nullable String maybeOuterInstance(NestedClass declaration, VarsEntry vars) {
		if (!declaration.isInner() || this.creator.hasInstanceFor(declaration) && this.random.nextInt(4) != 0) {
			return null;
		}
		if (declaration.outer() == null) {
			return this.creator.outerInstance();
		}
		List<Supplier<Expression>> instances = this.outerInstances(declaration, vars);
		if (instances.isEmpty()) {
			return null;
		}
		StringBuilder out = new StringBuilder();
		Expression.nested(instances.get(this.random.nextInt(instances.size())).get(), out);
		return out.toString();
	}

	/**
	 * Whether javac can infer the type arguments of an instance that goes somewhere that has this type.
	 */
	boolean isInferable(ClassType type, MethodInstance constructor, List<Expression> arguments) {
		return type.isGeneric() && this.creator.declaration(type).constructors().size() == 1 && allowsDiamond(constructor.method())
			&& type.typeArguments().stream().noneMatch(WildcardType::isIn) && ExpressionCreator.areInferable(constructor.method(), arguments);
	}

	/**
	 * javac can fail to infer a type parameter from an argument that needs its own type arguments inferred, and a
	 * {@code T extends Comparable<T>} that no argument has a type for.
	 */
	private static boolean allowsDiamond(Members.Method constructor) {
		List<Type> parameters = constructor.parameters().stream().map(Var::type).toList();
		return constructor.typeParameters().stream().allMatch(variable -> (parameters.contains(variable) || !variable.bound().isComparable())
			&& parameters.stream().noneMatch(parameter -> !parameter.equals(variable) && TypeVariable.isIn(parameter, variable)));
	}

	/**
	 * Instances of the subclasses of this type.
	 */
	List<Supplier<Expression>> subclasses(ClassType type, VarsEntry vars, int depth) {
		List<Supplier<Expression>> out = new ArrayList<>();
		for (ClassType created : this.creatable()) {
			Map<TypeVariable, Type> values = this.typeArgumentsAs(created, type);
			if (values != null) {
				ClassType instance = (ClassType) TypeVariable.substitute(created, values);
				List<MethodInstance> constructors = this.constructors(instance, vars);
				if (!constructors.isEmpty()) {
					out.add(() -> this.create(instance, constructors, vars, depth, false));
				}
			}
		}
		return out;
	}

	/**
	 * Type arguments that make the first one a subtype of the other.
	 *
	 * @param created with its type parameters
	 * @return null when there are none
	 */
	@Nullable Map<TypeVariable, Type> typeArgumentsAs(ClassType created, ClassType type) {
		for (ClassType supertype : created.allSupertypes().toList()) {
			Map<TypeVariable, Type> values = new HashMap<>();
			if (this.matches(created, supertype, type, values)) {
				return values;
			}
		}
		return null;
	}

	/**
	 * Whether there are type arguments that make the supertype equal to the type.
	 *
	 * @param supertype one of the created type, or a type argument of one
	 * @param values    receives those
	 */
	boolean matches(ClassType created, Type supertype, Type type, Map<TypeVariable, Type> values) {
		// the type can have a type variable of the code here with the same name
		boolean isFixed = created.typeParameters().stream().noneMatch(parameter -> TypeVariable.isIn(supertype, parameter));
		boolean matches = isFixed ? supertype.equals(type) : TypeVariable.match(supertype, type, TypeCreator::isValueTypeArgument, values) && keepsOtherVariables(created, values);
		if (matches) {
			created.typeParameters().forEach(parameter -> values.computeIfAbsent(parameter, this.typeCreator::createTypeArgumentFor));
		}
		return matches;
	}

	/**
	 * Instances of the exceptions of the class that are this one of the library.
	 */
	List<Supplier<Expression>> exceptions(BasicType type, VarsEntry vars, int depth) {
		return this.exceptions(type, created -> true, vars, depth);
	}

	List<Supplier<Expression>> exceptions(BasicType type, Predicate<Type> filter, VarsEntry vars, int depth) {
		List<Supplier<Expression>> out = new ArrayList<>();
		for (ClassType created : this.creatable()) {
			List<MethodInstance> constructors = created.isException() && created.isSubclassOf(type) && filter.test(created) ? this.constructors(created, vars) : List.of();
			if (!constructors.isEmpty()) {
				out.add(() -> this.create(created, constructors, vars, depth, false));
			}
		}
		return out;
	}

	/**
	 * A supertype of a local class can also have type variables of the code around it.
	 */
	private static boolean keepsOtherVariables(ClassType type, Map<TypeVariable, Type> values) {
		return values.entrySet().stream().allMatch(entry -> type.typeParameters().contains(entry.getKey()) || entry.getKey().equals(entry.getValue()));
	}

	private static List<Var> instances(VarsEntry vars) {
		return ExpressionCreator.readable(vars, ClassType.class::isInstance);
	}

	/**
	 * Also the records and enums that implement interfaces.
	 */
	private static List<Var> receivers(VarsEntry vars) {
		return ExpressionCreator.readable(vars, type -> ClassType.of(type) != null);
	}

	/**
	 * The fields of the instances in these variables, and of {@code super}.
	 *
	 * @param assignable whether to leave out those that can't be assigned here
	 */
	List<Supplier<Expression>> fields(VarsEntry vars, Predicate<Type> filter, boolean assignable) {
		List<Supplier<Expression>> out = new ArrayList<>();
		if (assignable && this.selector.isInside(Frame.GUARD)) {
			// a guard can only assign variables it declares itself
			return out;
		}
		for (Var instance : instances(vars)) {
			ClassType type = (ClassType) instance.type();
			for (Var field : this.creator.declaration(type).fieldsOf(type)) {
				if (filter.test(field.type()) && !(assignable && field.finalType().isFinal())) {
					out.add(() -> new FieldAccessExpression(this.expressions.read(instance), field.name(), field.type()));
				}
			}
		}
		for (SuperExpression parent : this.creator.supertypes()) {
			for (Var field : this.creator.declaration(parent.type()).fieldsOf(parent.type())) {
				if (filter.test(field.type()) && !(assignable && field.finalType().isFinal())) {
					out.add(() -> new FieldAccessExpression(parent, field.name(), field.type()));
				}
			}
		}
		return out;
	}

	/**
	 * Calls of the methods of the instances in these variables, and of {@code super} or {@code Interface1.super}.
	 *
	 * @param filter for the return type, null for void
	 */
	List<Supplier<Expression>> calls(VarsEntry vars, Predicate<@Nullable Type> filter, int depth) {
		List<Supplier<Expression>> out = new ArrayList<>();
		if (this.creator.isIsolated()) {
			return out;
		}
		for (Var instance : receivers(vars)) {
			for (Members.Method method : this.callable(instance)) {
				if (filter.test(method.returnType()) && this.expressions.canCall(method, vars)) {
					out.add(() -> this.call(this.expressions.read(instance), method, vars, depth));
				}
			}
		}
		// never without the instance: a class around the code always has methods with these names
		for (ThisExpression instance : this.creator.enclosingInstances()) {
			for (Members.Method method : this.creator.declaration(instance.type()).callableOn(instance.type())) {
				if (NestedClass.OBJECT_METHODS.contains(method.name()) && filter.test(method.returnType())) {
					out.add(() -> this.call(instance, method, vars, depth));
				}
			}
		}
		for (SuperExpression parent : this.creator.supertypes()) {
			for (Members.Method method : this.creator.declaration(parent.type()).callableBySuper(parent.type())) {
				if (filter.test(method.returnType()) && this.expressions.canCall(method, vars)) {
					out.add(() -> this.call(parent, method, vars, depth));
				}
			}
		}
		return out;
	}

	Expression call(Expression receiver, Members.Method method, VarsEntry vars, int depth) {
		List<Expression> arguments = method.name().equals(NestedClass.EQUALS) && this.random.nextInt(3) != 0
			? List.of(this.expressions.createExpression(receiver.type(), vars, depth - 1))
			: this.expressions.createArguments(List.of(method), MethodInstance.of(method, Map.of(), null), vars, depth);
		return new InstanceMethodInvocationExpression(receiver, method.name(), arguments, method.returnType());
	}

	private List<Members.Method> callable(Var instance) {
		ClassType type = ClassType.of(instance.type());
		return this.creator.declaration(type).callableOn(type);
	}

	List<Supplier<Expression>> references(FunctionalType type, VarsEntry vars) {
		List<Supplier<Expression>> out = new ArrayList<>();
		if (this.creator.isIsolated()) {
			return out;
		}
		for (Var instance : receivers(vars)) {
			for (Members.Method method : this.callable(instance)) {
				if (MethodReferences.fits(type, method)) {
					out.add(() -> new MethodReferenceExpression(type, this.expressions.read(instance), null, method.name()));
				}
			}
		}
		for (SuperExpression parent : this.creator.supertypes()) {
			for (Members.Method method : this.creator.declaration(parent.type()).callableBySuper(parent.type())) {
				if (MethodReferences.fits(type, method)) {
					out.add(() -> new MethodReferenceExpression(type, parent, null, method.name()));
				}
			}
		}
		for (NestedClass declaration : this.creator.classes()) {
			if (declaration.type().isGeneric()) {
				continue;
			}
			String name = declaration.type().name();
			if (this.isCreatable(declaration) && (declaration.isLocal() || this.creator.hasInstanceFor(declaration))) {
				for (Members.Method constructor : declaration.constructors()) {
					if (MethodReferences.fits(type, constructor) && Overloads.selects(declaration.constructors(), constructor, List.of(), type.parameters())) {
						out.add(() -> {
							this.creator.markCreated(declaration);
							return new MethodReferenceExpression(type, null, name, "new");
						});
					}
				}
			}
			this.addUnboundReferences(declaration, type, out);
		}
		this.creator.implementations().stream().filter(declaration -> !declaration.type().isGeneric()).forEach(declaration -> this.addUnboundReferences(declaration, type, out));
		return out;
	}

	private void addUnboundReferences(NestedClass declaration, FunctionalType type, List<Supplier<Expression>> out) {
		for (Members.Method method : declaration.callableOn(declaration.type())) {
			if (MethodReferences.fitsUnbound(type, declaration.valueType(), method)) {
				out.add(() -> new MethodReferenceExpression(type, null, declaration.type().name(), method.name()));
			}
		}
	}
}
