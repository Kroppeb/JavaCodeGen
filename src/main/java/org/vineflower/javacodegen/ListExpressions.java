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
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.ListType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.WildcardType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Creates lists and calls of their methods.
 */
final class ListExpressions {
	private static final BasicType LIST = new BasicType("List");

	private final Random random;
	private final FeatureSelector selector;
	private final TypeCreator typeCreator;
	private final ExpressionCreator expressions;

	ListExpressions(Random random, FeatureSelector selector, TypeCreator typeCreator, ExpressionCreator expressions) {
		this.random = random;
		this.selector = selector;
		this.typeCreator = typeCreator;
		this.expressions = expressions;
	}

	/**
	 * @param typed whether the list goes somewhere that has this type, so javac can infer the type argument
	 */
	Expression create(ListType target, VarsEntry vars, int depth, boolean typed) {
		ListType type = new ListType(this.typeCreator.createContained(target.element()));
		// a wildcard doesn't decide the type arguments of a new Record1<>(null) in the list
		boolean inferable = typed && !(target.element() instanceof WildcardType && type.element() instanceof RecordType record && record.isGeneric());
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
		inferable &= !mixesComparables(target.element(), elements);
		boolean explicit = !inferable || this.random.nextInt(3) == 0;
		if (elements.isEmpty() && this.random.nextInt(4) != 0) {
			return new NewListExpression(type, explicit, null);
		}
		// List.of doesn't allow null
		boolean of = this.expressions.javaVersion() >= 9 && this.random.nextInt(3) == 0;
		Expression fixed = of
			? new StaticMethodInvocationExpression(LIST, "of", elements, type)
			: new StaticMethodInvocationExpression(BasicType.ARRAYS, "asList", elements, type);
		return inferable && this.random.nextInt(3) == 0 ? fixed : new NewListExpression(type, explicit, fixed);
	}

	/**
	 * javac can fail to infer a type argument from two enums and something else. Likewise for other types that are Comparable
	 * or Iterable.
	 */
	private static boolean mixesComparables(Type target, List<Expression> elements) {
		Set<Type> comparables = new HashSet<>();
		if (target instanceof WildcardType wildcard && implementsGeneric(wildcard.bound())) {
			comparables.add(wildcard.bound());
		}
		elements.forEach(element -> Boxing.anyResult(element, result -> {
			if (implementsGeneric(result.type())) {
				comparables.add(result.type());
			}
			return false;
		}));
		return comparables.size() > 1;
	}

	private static boolean implementsGeneric(Type type) {
		return EnumType.isEnum(type) || ClassType.of(type) instanceof ClassType declared
			&& (declared.isComparable() || declared.elementAs(false) != null || declared.elementAs(true) != null);
	}

	Expression get(Var list, VarsEntry vars) {
		return this.call(list, "get", List.of(this.expressions.createIndex(vars)), ((ListType) list.type()).readType());
	}

	/**
	 * The largest or smallest element of a list of this type, which has to be sortable.
	 */
	Expression extreme(Type element, VarsEntry vars, int depth) {
		ListType type = new ListType(element);
		List<Var> lists = ExpressionCreator.readable(vars, type::equals);
		Expression list = !lists.isEmpty() && this.random.nextBoolean()
			? this.expressions.read(lists.get(this.random.nextInt(lists.size()))) : this.createNotEmpty(type, vars, depth - 1);
		return new StaticMethodInvocationExpression(BasicType.COLLECTIONS, this.random.nextBoolean() ? "max" : "min", List.of(list), element);
	}

	private Expression createNotEmpty(ListType type, VarsEntry vars, int depth) {
		List<Expression> elements = Stream.generate(() -> this.expressions.createExpression(type.element(), vars, depth - 1)).limit(2 + this.random.nextInt(2)).toList();
		return new NewListExpression(type, true, new StaticMethodInvocationExpression(BasicType.ARRAYS, "asList", elements, type));
	}

	Expression size(Var list) {
		return this.call(list, "size", List.of(), PrimitiveTypes.INT);
	}

	Expression test(Var list, VarsEntry vars, int depth) {
		if (depth <= 0 || !this.expressions.canCallObjectMethods(list.type()) || this.random.nextBoolean()) {
			return this.call(list, "isEmpty", List.of(), PrimitiveTypes.BOOLEAN);
		}
		return this.call(list, "contains", List.of(this.element(list, vars, depth - 1)), PrimitiveTypes.BOOLEAN);
	}

	/**
	 * A call that is useful as a statement.
	 */
	Expression createStatement(Var list, VarsEntry vars, int depth) {
		ListType type = (ListType) list.type();
		Type element = type.readType();
		List<Supplier<Expression>> options = new ArrayList<>();
		if (type.writeType() != null) {
			options.add(() -> this.call(list, "add", List.of(this.element(list, vars, depth)), PrimitiveTypes.BOOLEAN));
			options.add(() -> this.call(list, "add", List.of(this.element(list, vars, depth)), PrimitiveTypes.BOOLEAN));
			options.add(() -> this.call(list, "set", List.of(this.expressions.createIndex(vars), this.element(list, vars, depth)), element));
		}
		if (element.equals(type.writeType()) && this.expressions.isSortable(element)) {
			options.add(() -> this.call(list, "sort", List.of(new LiteralExpression(BasicType.OBJECT, null)), null));
			options.add(() -> new StaticMethodInvocationExpression(BasicType.COLLECTIONS, "sort", List.of(this.expressions.read(list)), null));
		}
		// by index or by value, depending on the type of the argument
		if (this.expressions.canCallObjectMethods(type)) {
			options.add(() -> this.call(list, "remove", List.of(Boxing.objectArgument(element, this.element(list, vars, depth))), PrimitiveTypes.BOOLEAN));
		}
		options.add(() -> this.call(list, "remove", List.of(Boxing.overloadedArgument(PrimitiveTypes.INT, this.expressions.createIndex(vars))), element));
		if (this.selector.canChoose(Feature.LAMBDA_VALUE, Feature.METHOD_REFERENCE)) {
			options.add(() -> this.call(list, "forEach", List.of(this.function(type, FunctionalType.consumer(element), vars, depth)), null));
			options.add(() -> this.call(list, "removeIf", List.of(this.function(type, FunctionalType.predicate(element), vars, depth)), PrimitiveTypes.BOOLEAN));
		}
		return options.get(this.random.nextInt(options.size())).get();
	}

	/**
	 * With a cast for a list of a wildcard: a lambda parameter would get the captured type, which can't be assigned to.
	 */
	private Expression function(ListType list, FunctionalType type, VarsEntry vars, int depth) {
		return list.element() instanceof WildcardType
			? new CastExpression(type, this.expressions.createFunction(type, vars, depth))
			: this.expressions.createExpression(type, vars, depth);
	}

	/**
	 * An argument for a parameter of the element type or Object.
	 */
	private Expression element(Var list, VarsEntry vars, int depth) {
		ListType type = (ListType) list.type();
		Type element = type.writeType() != null ? type.writeType() : type.readType();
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
