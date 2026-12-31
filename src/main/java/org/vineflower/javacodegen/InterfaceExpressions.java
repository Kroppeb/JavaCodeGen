package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.expression.CastExpression;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.LambdaExpression;
import org.vineflower.javacodegen.expression.MethodReferenceExpression;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Describes the generated interfaces as something that a lambda or anonymous class can implement, and reads their constants.
 */
final class InterfaceExpressions {
	private final Random random;
	private final Creator creator;

	InterfaceExpressions(Random random, Creator creator) {
		this.random = random;
		this.creator = creator;
	}

	/**
	 * What a lambda implements, null when the interface doesn't have exactly one abstract method.
	 */
	@Nullable FunctionalType function(ClassType type) {
		List<FunctionalType> out = this.abstractMethods(type);
		return out.size() == 1 ? out.get(0) : null;
	}

	/**
	 * The methods that every implementation of the interface or subclass of the class needs.
	 */
	List<FunctionalType> abstractMethods(ClassType type) {
		return this.methods(type, false);
	}

	/**
	 * The methods that an anonymous class implements: the abstract ones, and some of the others.
	 */
	List<FunctionalType> implemented(ClassType type) {
		return this.methods(type, true);
	}

	/**
	 * @param withDefault whether it's for an anonymous class, which can also declare fewer exceptions
	 */
	private List<FunctionalType> methods(ClassType type, boolean withDefault) {
		NestedClass declaration = this.creator.declaration(type);
		return declaration.inheritableMethods(type).stream()
			// one ends the loops over it, and existing code can call the others when it has an instance as an Object
			.filter(method -> !method.name().equals(NestedClass.HAS_NEXT) && !NestedClass.OBJECT_METHODS.contains(method.name()))
			.filter(method -> declaration.leavesAbstract(method.name()) || withDefault && this.random.nextInt(3) == 0)
			.map(method -> new FunctionalType(type.name(), type.typeArguments(), method.name(), method.parameters().stream().map(Var::type).toList(), method.returnType(),
				withDefault ? this.creator.chooseThrownByOverride(method.thrown()) : method.thrown()))
			.toList();
	}

	/**
	 * The constants with this type.
	 */
	List<Var> constants(Type type) {
		List<Var> out = new ArrayList<>();
		for (NestedClass declaration : this.creator.classes()) {
			for (Members.Field constant : declaration.constants()) {
				if (constant.var().type().equals(type)) {
					out.add(new Var(declaration.type().name() + "." + constant.var().name(), type, constant.var().finalType(), Var.Kind.STATIC_FIELD).withConstantValue(constant.var().constantValue()));
				}
			}
		}
		return out;
	}

	/**
	 * @param typed whether it goes somewhere that has this type, so it doesn't need the cast
	 */
	Expression cast(ClassType type, Expression function, boolean typed) {
		return typed && this.random.nextInt(3) != 0 ? function : new CastExpression(type, function);
	}

	/**
	 * Leaves out the cast of some of the lambdas and method references. Only when there's one method to call, which isn't generic.
	 */
	void dropCasts(Members.Method method, List<Expression> arguments) {
		for (int i = 0; i < Math.min(arguments.size(), method.parameters().size()); i++) {
			if (arguments.get(i) instanceof CastExpression cast && cast.type().equals(method.parameters().get(i).type())
				&& (cast.expression() instanceof LambdaExpression || cast.expression() instanceof MethodReferenceExpression) && this.random.nextInt(3) != 0) {
				arguments.set(i, cast.expression());
			}
		}
	}
}
