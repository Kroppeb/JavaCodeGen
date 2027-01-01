package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.InstanceMethodInvocationExpression;
import org.vineflower.javacodegen.expression.MethodReferenceExpression;
import org.vineflower.javacodegen.expression.StaticMethodInvocationExpression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.OptionalType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

/**
 * Creates Optionals and calls of their methods.
 */
final class OptionalExpressions {
	private static final BasicType OPTIONAL = new BasicType("Optional");

	private final Random random;
	private final ExpressionCreator expressions;

	OptionalExpressions(Random random, ExpressionCreator expressions) {
		this.random = random;
		this.expressions = expressions;
	}

	Expression create(OptionalType type, VarsEntry vars, int depth) {
		boolean empty = depth <= 0 || this.random.nextInt(4) == 0;
		List<Expression> arguments = empty ? List.of() : List.of(this.expressions.createExpression(type.element(), vars, depth - 1));
		boolean inferable = !ListExpressions.mixesComparables(type.element(), arguments);
		return new StaticMethodInvocationExpression(OPTIONAL, inferable && this.random.nextInt(4) != 0 ? List.of() : List.of(type.element()),
			empty ? "empty" : this.random.nextInt(3) == 0 ? "ofNullable" : "of", arguments, type);
	}

	/**
	 * One that comes from another Optional, through a function.
	 */
	Expression derive(OptionalType type, Var from, VarsEntry vars, int depth) {
		Type element = ((OptionalType) from.type()).element();
		if (element.equals(type.element()) && this.random.nextBoolean()) {
			return this.expressions.javaVersion() >= 9 && this.random.nextInt(3) == 0
				? this.call(from, "or", type, this.expressions.createExpression(FunctionalType.supplier(type), vars, depth - 1))
				: this.call(from, "filter", type, this.expressions.createExpression(FunctionalType.predicate(element), vars, depth - 1));
		}
		boolean flat = this.random.nextInt(3) == 0;
		FunctionalType function = FunctionalType.function(element, flat ? type : type.element());
		return new InstanceMethodInvocationExpression(this.expressions.read(from), List.of(type.element()), flat ? "flatMap" : "map",
			List.of(this.expressions.createExpression(function, vars, depth - 1)), type);
	}

	Expression test(Var optional) {
		return this.call(optional, this.expressions.javaVersion() >= 11 && this.random.nextInt(3) == 0 ? "isEmpty" : "isPresent", PrimitiveTypes.BOOLEAN);
	}

	/**
	 * The value in this Optional, or something in place of it.
	 *
	 * @param functions whether there's room for the body of a function
	 */
	Expression value(Expression optional, VarsEntry vars, int depth, boolean functions) {
		Type element = ((OptionalType) optional.type()).element();
		List<Supplier<Expression>> options = new ArrayList<>();
		options.add(() -> call(optional, "get", element));
		if (this.expressions.javaVersion() >= 10) {
			options.add(() -> call(optional, "orElseThrow", element));
		}
		options.add(() -> {
			BasicType thrown = this.pick(BasicType.UNRELATED_EXCEPTIONS);
			return call(optional, "orElseThrow", element, new MethodReferenceExpression(FunctionalType.supplier(thrown), null, thrown.name(), "new"));
		});
		if (depth > 0) {
			Supplier<Expression> orElse = () -> call(optional, "orElse", element, this.expressions.createExpression(element, vars, depth - 1));
			options.addAll(List.of(orElse, orElse, orElse));
			if (functions) {
				options.add(() -> call(optional, "orElseGet", element, this.expressions.createExpression(FunctionalType.supplier(element), vars, depth - 1)));
			}
		}
		return this.pick(options).get();
	}

	/**
	 * A call that does something with the value.
	 */
	Expression createStatement(Var optional, VarsEntry vars, int depth) {
		Expression consumer = this.expressions.createExpression(FunctionalType.consumer(((OptionalType) optional.type()).element()), vars, depth);
		return this.expressions.javaVersion() >= 9 && this.random.nextInt(3) == 0
			? this.call(optional, "ifPresentOrElse", null, consumer, this.expressions.createExpression(FunctionalType.RUNNABLE, vars, depth))
			: this.call(optional, "ifPresent", null, consumer);
	}

	private <T> T pick(List<T> list) {
		return list.get(this.random.nextInt(list.size()));
	}

	private Expression call(Var receiver, String method, @Nullable Type type, Expression... arguments) {
		return call(this.expressions.read(receiver), method, type, arguments);
	}

	private static Expression call(Expression receiver, String method, @Nullable Type type, Expression... arguments) {
		return new InstanceMethodInvocationExpression(receiver, method, List.of(arguments), type);
	}
}
