package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.FieldAccessExpression;
import org.vineflower.javacodegen.expression.InstanceMethodInvocationExpression;
import org.vineflower.javacodegen.expression.MethodReferenceExpression;
import org.vineflower.javacodegen.expression.NewClassExpression;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;
import org.vineflower.javacodegen.types.WildcardType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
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

	ClassExpressions(Random random, FeatureSelector selector, ExpressionCreator expressions, Creator creator) {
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
		return declaration.isCreatable() && (declaration.isStatic() || this.creator.hasOuterInstance());
	}

	/**
	 * The constructors that code here can call.
	 */
	List<MethodInstance> constructors(ClassType type, VarsEntry vars) {
		NestedClass declaration = this.creator.declaration(type);
		return this.isCreatable(declaration) ? this.selectable(declaration.constructors(), type, vars) : List.of();
	}

	/**
	 * Those of the constructors that a call with parentheses can select.
	 */
	List<MethodInstance> selectable(List<Members.Method> constructors, ClassType type, VarsEntry vars) {
		return constructors.stream()
			.filter(constructor -> ExpressionCreator.hasRandomFor(constructor, vars))
			.map(constructor -> MethodInstance.of(constructor, type.values(), parameter -> {
				throw new IllegalStateException("No value for " + parameter);
			}))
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
		boolean diamond = typed && type.isGeneric() && declaration.constructors().size() == 1 && allowsDiamond(constructor.method())
			&& type.typeArguments().stream().noneMatch(WildcardType::isIn) && ExpressionCreator.areInferable(constructor.method(), arguments) && this.random.nextInt(3) != 0;
		String outer = !declaration.isStatic() && this.random.nextInt(4) == 0 ? this.creator.outerInstance() : null;
		return new NewClassExpression(type, outer, diamond, arguments);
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

	private static List<Var> instances(VarsEntry vars) {
		return ExpressionCreator.readable(vars, ClassType.class::isInstance);
	}

	/**
	 * The fields of the instances in these variables.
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
		return out;
	}

	/**
	 * Calls of the methods of the instances in these variables.
	 *
	 * @param filter for the return type, null for void
	 */
	List<Supplier<Expression>> calls(VarsEntry vars, Predicate<@Nullable Type> filter, int depth) {
		List<Supplier<Expression>> out = new ArrayList<>();
		for (Var instance : instances(vars)) {
			for (Members.Method method : this.callable(instance)) {
				if (filter.test(method.returnType()) && ExpressionCreator.hasRandomFor(method, vars)) {
					out.add(() -> {
						Expression receiver = this.expressions.read(instance);
						List<Expression> arguments = this.expressions.createArguments(List.of(method), MethodInstance.of(method, Map.of(), null), vars, depth);
						return new InstanceMethodInvocationExpression(receiver, method.name(), arguments, method.returnType());
					});
				}
			}
		}
		return out;
	}

	private List<Members.Method> callable(Var instance) {
		ClassType type = (ClassType) instance.type();
		return this.creator.declaration(type).callableOn(type);
	}

	List<Supplier<Expression>> references(FunctionalType type, VarsEntry vars) {
		List<Supplier<Expression>> out = new ArrayList<>();
		for (Var instance : instances(vars)) {
			for (Members.Method method : this.callable(instance)) {
				if (MethodReferences.fits(type, method)) {
					out.add(() -> new MethodReferenceExpression(type, this.expressions.read(instance), null, method.name()));
				}
			}
		}
		for (NestedClass declaration : this.creator.classes()) {
			if (declaration.type().isGeneric()) {
				continue;
			}
			String name = declaration.type().name();
			if (this.isCreatable(declaration)) {
				for (Members.Method constructor : declaration.constructors()) {
					if (MethodReferences.fits(type, constructor) && Overloads.selects(declaration.constructors(), constructor, List.of(), type.parameters())) {
						out.add(() -> new MethodReferenceExpression(type, null, name, "new"));
					}
				}
			}
			for (Members.Method method : declaration.callableOn(declaration.type())) {
				if (MethodReferences.fitsUnbound(type, declaration.type(), method)) {
					out.add(() -> new MethodReferenceExpression(type, null, name, method.name()));
				}
			}
		}
		return out;
	}
}
