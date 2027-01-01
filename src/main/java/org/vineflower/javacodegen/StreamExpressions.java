package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.expression.AnonymousClassExpression;
import org.vineflower.javacodegen.expression.CastExpression;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.InstanceMethodInvocationExpression;
import org.vineflower.javacodegen.expression.LambdaExpression;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.expression.StaticMethodInvocationExpression;
import org.vineflower.javacodegen.expression.StaticTypes;
import org.vineflower.javacodegen.expression.VariableExpression;
import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.ListType;
import org.vineflower.javacodegen.types.MapType;
import org.vineflower.javacodegen.types.OptionalType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.WildcardType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

/**
 * Creates chains of calls on a Stream or IntStream, {@code list.stream().filter(x -> x > 3).count()}.
 */
final class StreamExpressions {
	private static final BasicType STREAM = new BasicType("Stream");
	private static final BasicType INT_STREAM = new BasicType("IntStream");
	private static final BasicType OPTIONAL = new BasicType("Optional");
	private static final BasicType COLLECTORS = new BasicType("Collectors");
	private static final int MAX_STEPS = 3;

	private final Random random;
	private final FeatureSelector selector;
	private final TypeCreator types;
	private final ExpressionCreator expressions;

	StreamExpressions(Random random, FeatureSelector selector, TypeCreator types, ExpressionCreator expressions) {
		this.random = random;
		this.selector = selector;
		this.types = types;
		this.expressions = expressions;
	}

	/**
	 * @param element {@code int} for an IntStream
	 */
	private record Chain(Expression stream, Type element) {
		boolean isInt() {
			return this.element == PrimitiveTypes.INT;
		}

		/**
		 * A call that returns a stream with the same elements.
		 */
		Chain then(String method, Expression... arguments) {
			return new Chain(call(this.stream, method, this.stream.type(), arguments), this.element);
		}

		Expression end(String method, Type type, Expression... arguments) {
			return call(this.stream, method, type, arguments);
		}
	}

	/**
	 * Whether a stream can end in a value of this type.
	 */
	static boolean returns(Type type) {
		return type == PrimitiveTypes.INT || type == PrimitiveTypes.LONG || type == PrimitiveTypes.BOOLEAN
			|| type instanceof ListType list && !(list.element() instanceof WildcardType)
			|| type instanceof OptionalType || type instanceof MapType map && MapType.isHashedByValue(map.key())
			|| TypeCreator.isValueTypeArgument(type);
	}

	/**
	 * @param type one of those that {@link #returns} allows
	 */
	Expression create(Type type, VarsEntry vars, int depth) {
		Chain chain = this.steps(this.source(vars, depth), vars, depth);
		if (type == PrimitiveTypes.LONG) {
			return chain.end("count", type);
		} else if (type == PrimitiveTypes.BOOLEAN) {
			String method = this.pick(List.of("anyMatch", "allMatch", "noneMatch"));
			return chain.end(method, type, this.function(predicate(chain.element), vars, depth));
		} else if (type == PrimitiveTypes.INT) {
			return this.endInInt(chain, vars, depth);
		} else if (type instanceof ListType list) {
			Chain mapped = this.mapTo(list.element(), chain, vars, depth);
			return this.expressions.javaVersion() >= 16 && this.random.nextBoolean()
				? mapped.end("toList", type)
				: mapped.end("collect", type, new StaticMethodInvocationExpression(COLLECTORS, "toList", List.of(), COLLECTORS));
		}
		if (type instanceof OptionalType optional) {
			return this.endInOptional(this.mapTo(optional.element(), chain, vars, depth), type, vars, depth);
		} else if (type instanceof MapType map) {
			return this.endInMap(map, chain, vars, depth);
		}
		return this.endInElement(this.mapTo(type, chain, vars, depth), vars, depth);
	}

	/**
	 * A stream that ends in a forEach.
	 */
	Expression createStatement(VarsEntry vars, int depth) {
		Chain chain = this.steps(this.source(vars, depth), vars, depth);
		return chain.end(this.random.nextInt(3) == 0 ? "forEachOrdered" : "forEach", null, this.function(consumer(chain.element), vars, depth));
	}

	private Expression endInInt(Chain chain, VarsEntry vars, int depth) {
		if (this.random.nextInt(4) == 0) {
			return new CastExpression(PrimitiveTypes.INT, chain.end("count", PrimitiveTypes.LONG));
		}
		Chain ints = chain.isInt() ? chain
			: new Chain(chain.end("mapToInt", INT_STREAM, this.function(FunctionalType.toIntFunction(chain.element), vars, depth)), PrimitiveTypes.INT);
		return switch (this.random.nextInt(3)) {
			case 0 -> ints.end("sum", PrimitiveTypes.INT);
			case 1 -> ints.end("reduce", PrimitiveTypes.INT, this.value(PrimitiveTypes.INT, vars, depth), this.function(FunctionalType.INT_BINARY_OPERATOR, vars, depth));
			default -> call(ints.end(this.random.nextBoolean() ? "max" : "min", new BasicType("OptionalInt")),
				"orElse", PrimitiveTypes.INT, this.value(PrimitiveTypes.INT, vars, depth));
		};
	}

	private Expression endInElement(Chain chain, VarsEntry vars, int depth) {
		Type type = chain.element;
		if (type == BasicType.STRING && this.random.nextInt(3) == 0) {
			List<Expression> separator = this.random.nextBoolean() ? List.of() : List.of(this.value(type, vars, depth));
			return chain.end("collect", type, new StaticMethodInvocationExpression(COLLECTORS, "joining", separator, COLLECTORS));
		}
		if (this.random.nextInt(3) == 0) {
			return chain.end("reduce", type, this.value(type, vars, depth), this.function(FunctionalType.binaryOperator(type), vars, depth));
		}
		Expression found = this.endInOptional(chain, OPTIONAL, vars, depth);
		if (this.random.nextInt(4) == 0) {
			found = call(found, "filter", OPTIONAL, this.function(FunctionalType.predicate(type), vars, depth));
		}
		return this.random.nextInt(4) == 0
			? call(found, "orElseGet", type, this.function(FunctionalType.supplier(type), vars, depth))
			: call(found, "orElse", type, this.value(type, vars, depth));
	}

	private Expression endInOptional(Chain chain, Type optional, VarsEntry vars, int depth) {
		return switch (this.random.nextInt(3)) {
			case 0 -> chain.end("findFirst", optional);
			case 1 -> chain.end(this.random.nextBoolean() ? "max" : "min", optional, this.function(FunctionalType.comparator(chain.element), vars, depth));
			default -> chain.end("reduce", optional, this.function(FunctionalType.binaryOperator(chain.element), vars, depth));
		};
	}

	/**
	 * With the type arguments, as javac can't always infer those of a collector from its functions.
	 */
	private Expression endInMap(MapType type, Chain chain, VarsEntry vars, int depth) {
		if (type.value() instanceof ListType list && this.random.nextInt(4) != 0) {
			Chain grouped = this.mapTo(list.element(), chain, vars, depth);
			return grouped.end("collect", type, new StaticMethodInvocationExpression(COLLECTORS, List.of(grouped.element, type.key()), "groupingBy",
				List.of(this.function(FunctionalType.function(grouped.element, type.key()), vars, depth)), COLLECTORS));
		}
		Chain boxed = chain.isInt() ? new Chain(chain.end("boxed", STREAM), PrimitiveTypes.INT.box()) : chain;
		// without the last function, the message of the exception for a duplicate key has the text of the values
		return boxed.end("collect", type, new StaticMethodInvocationExpression(COLLECTORS, List.of(boxed.element, type.key(), type.value()), "toMap", List.of(
			this.function(FunctionalType.function(boxed.element, type.key()), vars, depth),
			this.function(FunctionalType.function(boxed.element, type.value()), vars, depth),
			this.function(FunctionalType.binaryOperator(type.value()), vars, depth)), COLLECTORS));
	}

	private Chain source(VarsEntry vars, int depth) {
		List<Supplier<Chain>> options = new ArrayList<>();
		List<Var> lists = ExpressionCreator.readable(vars, t -> t instanceof ListType list && !(list.element() instanceof WildcardType));
		if (!lists.isEmpty()) {
			Supplier<Chain> read = () -> {
				Var list = this.pick(lists);
				return new Chain(call(this.expressions.read(list), "stream", STREAM), ((ListType) list.type()).element());
			};
			options.add(read);
			options.add(read);
		}
		List<Var> arrays = ExpressionCreator.readable(vars, t -> t instanceof ArrayType array && !FunctionalType.isIn(t)
			&& (array.componentType() == PrimitiveTypes.INT || !(array.componentType() instanceof PrimitiveTypes)));
		if (!arrays.isEmpty()) {
			options.add(() -> this.ofArray(this.expressions.read(this.pick(arrays))));
		}
		if (!ExpressionCreator.readable(vars, MapType.class::isInstance).isEmpty()) {
			options.add(() -> {
				List<Type> elementTypes = new ArrayList<>();
				Expression view = this.expressions.createMapView(vars, elementTypes);
				return new Chain(call(view, "stream", STREAM), elementTypes.get(0));
			});
		}
		options.add(() -> {
			Type element = this.types.createValueTypeArgument();
			// the call of stream() doesn't tell javac the type
			Expression list = this.expressions.createUntyped(new ListType(element), vars, depth - 1);
			return new Chain(call(list, "stream", STREAM), element);
		});
		options.add(() -> new Chain(new StaticMethodInvocationExpression(INT_STREAM, this.random.nextBoolean() ? "range" : "rangeClosed",
			List.of(this.smallInt(), this.smallInt()), INT_STREAM), PrimitiveTypes.INT));
		if (this.random.nextInt(4) == 0) {
			Type type = this.types.createEnumType();
			options.add(() -> this.ofArray(new StaticMethodInvocationExpression(type, "values", List.of(), ArrayType.ofDepth(type, 1))));
		}
		return this.pick(options).get();
	}

	private Chain ofArray(Expression array) {
		Type element = ((ArrayType) array.type()).componentType();
		return new Chain(new StaticMethodInvocationExpression(BasicType.ARRAYS, "stream", List.of(array), element == PrimitiveTypes.INT ? INT_STREAM : STREAM), element);
	}

	private Chain steps(Chain chain, VarsEntry vars, int depth) {
		for (int i = this.random.nextInt(MAX_STEPS + 1); i > 0; i--) {
			chain = this.step(chain, vars, depth);
		}
		return chain;
	}

	private Chain step(Chain chain, VarsEntry vars, int depth) {
		Type element = chain.element;
		return switch (this.random.nextInt(9)) {
			case 0, 1 -> chain.then("filter", this.function(predicate(element), vars, depth));
			case 2, 3 -> this.map(this.types.createValueTypeArgument(), chain, vars, depth);
			case 4 -> chain.isInt()
				? this.random.nextBoolean() ? new Chain(chain.end("boxed", STREAM), PrimitiveTypes.INT.box())
					: chain.then("map", this.function(FunctionalType.INT_UNARY_OPERATOR, vars, depth))
				: new Chain(chain.end("mapToInt", INT_STREAM, this.function(FunctionalType.toIntFunction(element), vars, depth)), PrimitiveTypes.INT);
			case 5 -> chain.then("peek", this.function(consumer(element), vars, depth));
			case 6 -> chain.then(this.random.nextBoolean() ? "limit" : "skip", this.smallInt());
			case 7 -> this.expressions.canCallObjectMethods(element) ? chain.then("distinct") : chain;
			default -> {
				boolean comparable = chain.isInt() || element == BasicType.STRING || element instanceof PrimitiveTypes.Boxed || EnumType.isEnum(element);
				yield comparable && this.random.nextBoolean() || chain.isInt() ? chain.then("sorted")
					: chain.then("sorted", this.function(FunctionalType.comparator(element), vars, depth));
			}
		};
	}

	private Chain mapTo(Type type, Chain chain, VarsEntry vars, int depth) {
		return chain.element.equals(type) && this.random.nextBoolean() ? chain : this.map(type, chain, vars, depth);
	}

	/**
	 * Without its type argument only where the function gives javac exactly that type.
	 */
	private Chain map(Type type, Chain chain, VarsEntry vars, int depth) {
		FunctionalType functional = chain.isInt() ? FunctionalType.intFunction(type) : FunctionalType.function(chain.element, type);
		Expression function = this.function(functional, vars, depth);
		boolean inferred = type.equals(resultOf(function)) && this.selector.maybe(Feature.CALL_INFERRED);
		return new Chain(new InstanceMethodInvocationExpression(chain.stream, inferred ? List.of() : List.of(type), chain.isInt() ? "mapToObj" : "map",
			List.of(function), STREAM), type);
	}

	/**
	 * What javac infers for the result of the function, null when that isn't known.
	 */
	private static @Nullable Type resultOf(Expression function) {
		if (function instanceof LambdaExpression lambda) {
			Expression body = lambda.expressionBody();
			Type result = body == null || ExpressionCreator.hasCapturedType(body) ? null : StaticTypes.ofInitializer(body);
			return result instanceof PrimitiveTypes primitive ? primitive.box() : result;
		}
		boolean typed = function instanceof VariableExpression || function instanceof AnonymousClassExpression anonymous && !anonymous.diamond();
		return typed && function.type() instanceof FunctionalType type ? type.typeArguments().get(type.typeArguments().size() - 1) : null;
	}

	private static FunctionalType predicate(Type element) {
		return element == PrimitiveTypes.INT ? FunctionalType.INT_PREDICATE : FunctionalType.predicate(element);
	}

	private static FunctionalType consumer(Type element) {
		return element == PrimitiveTypes.INT ? FunctionalType.INT_CONSUMER : FunctionalType.consumer(element);
	}

	private Expression function(FunctionalType type, VarsEntry vars, int depth) {
		return this.expressions.createExpression(type, vars, depth - 1);
	}

	private Expression value(Type type, VarsEntry vars, int depth) {
		return this.expressions.createExpression(type, vars, depth - 1);
	}

	private Expression smallInt() {
		return new LiteralExpression(PrimitiveTypes.INT, this.random.nextInt(6));
	}

	private <T> T pick(List<T> list) {
		return list.get(this.random.nextInt(list.size()));
	}

	private static Expression call(Expression receiver, String method, Type type, Expression... arguments) {
		return new InstanceMethodInvocationExpression(receiver, method, List.of(arguments), type);
	}
}
