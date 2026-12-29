package org.vineflower.javacodegen;

import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.expression.Boxing;
import org.vineflower.javacodegen.expression.CastExpression;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.InstanceMethodInvocationExpression;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.expression.NewListExpression;
import org.vineflower.javacodegen.expression.StaticMethodInvocationExpression;
import org.vineflower.javacodegen.expression.SwitchExpression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.ListType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

/**
 * Creates lists and calls of their methods.
 */
final class ListExpressions {
	private static final BasicType LIST = new BasicType("List");

	private final Random random;
	private final FeatureSelector selector;
	private final ExpressionCreator expressions;

	ListExpressions(Random random, FeatureSelector selector, ExpressionCreator expressions) {
		this.random = random;
		this.selector = selector;
		this.expressions = expressions;
	}

	/**
	 * @param typed whether the list goes somewhere that has this type, so javac can infer the type argument
	 */
	Expression create(ListType type, VarsEntry vars, int depth, boolean typed) {
		boolean explicit = !typed || this.random.nextInt(3) == 0;
		List<Expression> elements = new ArrayList<>();
		if (depth > 0) {
			for (int i = this.random.nextInt(4); i > 0; i--) {
				elements.add(this.expressions.createExpression(type.element(), vars, depth - 1));
			}
		}
		if (elements.size() == 1 && elements.get(0) instanceof LiteralExpression literal && literal.value() == null) {
			// a single null is taken for the whole varargs array
			elements.clear();
		}
		if (elements.isEmpty() && this.random.nextInt(4) != 0) {
			return new NewListExpression(type, explicit, null);
		}
		// List.of doesn't allow null
		boolean of = this.expressions.javaVersion() >= 9 && this.random.nextInt(3) == 0;
		Expression fixed = of
			? new StaticMethodInvocationExpression(LIST, "of", elements, type)
			: new StaticMethodInvocationExpression(BasicType.ARRAYS, "asList", elements, type);
		return typed && this.random.nextInt(3) == 0 ? fixed : new NewListExpression(type, explicit, fixed);
	}

	Expression get(Var list, VarsEntry vars) {
		return this.call(list, "get", List.of(this.expressions.createIndex(vars)), ((ListType) list.type()).element());
	}

	Expression size(Var list) {
		return this.call(list, "size", List.of(), PrimitiveTypes.INT);
	}

	Expression test(Var list, VarsEntry vars, int depth) {
		if (depth <= 0 || this.random.nextBoolean()) {
			return this.call(list, "isEmpty", List.of(), PrimitiveTypes.BOOLEAN);
		}
		return this.call(list, "contains", List.of(this.element(list, vars, depth - 1)), PrimitiveTypes.BOOLEAN);
	}

	/**
	 * A call that is useful as a statement.
	 */
	Expression createStatement(Var list, VarsEntry vars, int depth) {
		Type element = ((ListType) list.type()).element();
		List<Supplier<Expression>> options = new ArrayList<>();
		options.add(() -> this.call(list, "add", List.of(this.element(list, vars, depth)), PrimitiveTypes.BOOLEAN));
		options.add(() -> this.call(list, "add", List.of(this.element(list, vars, depth)), PrimitiveTypes.BOOLEAN));
		options.add(() -> this.call(list, "set", List.of(this.expressions.createIndex(vars), this.element(list, vars, depth)), element));
		// by index or by value, depending on the type of the argument
		options.add(() -> this.call(list, "remove", List.of(this.element(list, vars, depth)), PrimitiveTypes.BOOLEAN));
		options.add(() -> this.call(list, "remove", List.of(Boxing.overloadedArgument(PrimitiveTypes.INT, this.expressions.createIndex(vars))), element));
		if (this.selector.canChoose(Feature.LAMBDA_VALUE, Feature.METHOD_REFERENCE)) {
			options.add(() -> this.call(list, "forEach", List.of(this.expressions.createExpression(FunctionalType.consumer(element), vars, depth)), null));
			options.add(() -> this.call(list, "removeIf", List.of(this.expressions.createExpression(FunctionalType.predicate(element), vars, depth)), PrimitiveTypes.BOOLEAN));
		}
		return options.get(this.random.nextInt(options.size())).get();
	}

	/**
	 * An argument for a parameter of the element type or Object.
	 */
	private Expression element(Var list, VarsEntry vars, int depth) {
		Type element = ((ListType) list.type()).element();
		Expression value = this.expressions.createExpression(element, vars, depth);
		// remove(int) and remove(Object)
		PrimitiveTypes primitive = PrimitiveTypes.unboxed(element);
		if (primitive != null) {
			return Boxing.overloadedArgument(primitive, value);
		}
		boolean number = element == BasicType.OBJECT || element == BasicType.NUMBER;
		return number && value instanceof SwitchExpression ? new CastExpression(element, value) : value;
	}

	private Expression call(Var list, String method, List<Expression> arguments, Type type) {
		return new InstanceMethodInvocationExpression(this.expressions.read(list), method, arguments, type);
	}
}
