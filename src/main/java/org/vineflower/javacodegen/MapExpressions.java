package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.expression.Boxing;
import org.vineflower.javacodegen.expression.ClassLiteralExpression;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.InstanceMethodInvocationExpression;
import org.vineflower.javacodegen.expression.NewMapExpression;
import org.vineflower.javacodegen.expression.StaticMethodInvocationExpression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.EntryType;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.ListType;
import org.vineflower.javacodegen.types.MapType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

/**
 * Creates maps and calls of their methods, and of those of their entries.
 */
final class MapExpressions {
	private static final BasicType MAP = new BasicType("Map");
	private static final BasicType SET = new BasicType("Set");
	private static final BasicType COLLECTION = new BasicType("Collection");

	private final Random random;
	private final ExpressionCreator expressions;

	MapExpressions(Random random, ExpressionCreator expressions) {
		this.random = random;
		this.expressions = expressions;
	}

	/**
	 * @param typed whether the map goes somewhere that has this type, so javac can infer the type arguments
	 */
	Expression create(MapType type, VarsEntry vars, int depth, boolean typed) {
		boolean explicit = !typed || this.random.nextInt(3) == 0;
		if (EnumType.isEnum(type.key()) && this.random.nextInt(3) == 0) {
			return new NewMapExpression(type, "EnumMap", explicit, List.of(new ClassLiteralExpression(type.key())));
		}
		List<String> implementations = new ArrayList<>(List.of("LinkedHashMap", "TreeMap"));
		if (MapType.isHashedByValue(type.key())) {
			implementations.add("HashMap");
			implementations.add("HashMap");
		}
		String implementation = this.pick(implementations);
		if (depth <= 0 || this.random.nextInt(3) == 0) {
			return new NewMapExpression(type, implementation, explicit, List.of());
		}
		// the order of the entries in a Map.of is different in every run
		int size = implementation.equals("TreeMap") ? 1 + this.random.nextInt(3) : 1;
		Expression fixed = this.fixed(type, size, vars, depth, typed);
		return size == 1 && this.random.nextInt(3) == 0 ? fixed : new NewMapExpression(type, implementation, explicit, List.of(fixed));
	}

	/**
	 * {@code Map.of} or {@code Collections.singletonMap}.
	 */
	private Expression fixed(MapType type, int size, VarsEntry vars, int depth, boolean typed) {
		boolean of = this.expressions.javaVersion() >= 9;
		List<Expression> arguments = new ArrayList<>();
		List<Expression> values = new ArrayList<>();
		for (int i = of ? size : 1; i > 0; i--) {
			arguments.add(this.expressions.createExpression(type.key(), vars, depth - 1));
			Expression value = this.expressions.createExpression(type.value(), vars, depth - 1);
			arguments.add(value);
			values.add(value);
		}
		boolean inferable = typed && !ListExpressions.mixesComparables(type.value(), values);
		List<Type> typeArguments = inferable && this.random.nextInt(3) != 0 ? List.of() : List.of(type.key(), type.value());
		return of && (size > 1 || this.random.nextBoolean())
			? new StaticMethodInvocationExpression(MAP, typeArguments, "of", arguments, type)
			: new StaticMethodInvocationExpression(BasicType.COLLECTIONS, typeArguments, "singletonMap", arguments, type);
	}

	/**
	 * What to iterate over with a for-each.
	 *
	 * @param elementTypes receives the type of the elements
	 */
	Expression view(Expression map, List<Type> elementTypes) {
		MapType type = (MapType) map.type();
		return switch (this.random.nextInt(4)) {
			case 0 -> {
				elementTypes.add(type.key());
				yield call(map, "keySet", SET);
			}
			case 1 -> {
				elementTypes.add(type.value());
				yield call(map, "values", COLLECTION);
			}
			default -> {
				elementTypes.add(type.entry());
				yield call(map, "entrySet", SET);
			}
		};
	}

	Expression size(Var map) {
		return this.call(map, "size", PrimitiveTypes.INT);
	}

	Expression test(Var map, VarsEntry vars, int depth) {
		MapType type = (MapType) map.type();
		if (depth <= 0 || this.random.nextInt(3) == 0) {
			return this.call(map, "isEmpty", PrimitiveTypes.BOOLEAN);
		} else if (this.expressions.canCallObjectMethods(type.value()) && this.random.nextInt(3) == 0) {
			return this.call(map, "containsValue", PrimitiveTypes.BOOLEAN, this.objectArgument(type.value(), vars, depth));
		}
		return this.call(map, "containsKey", PrimitiveTypes.BOOLEAN, this.objectArgument(type.key(), vars, depth));
	}

	/**
	 * A part of an entry.
	 */
	Expression part(Var entry, boolean key) {
		EntryType type = (EntryType) entry.type();
		return this.call(entry, key ? "getKey" : "getValue", key ? type.key() : type.value());
	}

	/**
	 * A call that returns a value of the map.
	 *
	 * @param functions whether there's room for the body of a function
	 */
	Expression value(Var map, VarsEntry vars, int depth, boolean functions) {
		MapType type = (MapType) map.type();
		if (this.random.nextInt(3) == 0) {
			return this.call(map, "get", type.value(), this.objectArgument(type.key(), vars, depth));
		}
		if (functions && this.random.nextBoolean()) {
			return this.compute(map, vars, depth);
		}
		return switch (this.random.nextInt(4)) {
			case 0 -> this.call(map, "put", type.value(), this.key(type, vars, depth), this.value(type, vars, depth));
			case 1 -> this.call(map, "putIfAbsent", type.value(), this.key(type, vars, depth), this.value(type, vars, depth));
			case 2 -> this.call(map, "remove", type.value(), this.objectArgument(type.key(), vars, depth));
			default -> this.call(map, "getOrDefault", type.value(), this.objectArgument(type.key(), vars, depth), this.value(type, vars, depth));
		};
	}

	private Expression compute(Var map, VarsEntry vars, int depth) {
		MapType type = (MapType) map.type();
		Expression key = this.key(type, vars, depth);
		FunctionalType remap = FunctionalType.biFunction(type.key(), type.value(), type.value());
		return switch (this.random.nextInt(5)) {
			case 0, 1 -> this.call(map, "computeIfAbsent", type.value(), key, this.expressions.createExpression(FunctionalType.function(type.key(), type.value()), vars, depth - 1));
			case 2 -> this.call(map, "computeIfPresent", type.value(), key, this.expressions.createExpression(remap, vars, depth - 1));
			case 3 -> this.call(map, "compute", type.value(), key, this.expressions.createExpression(remap, vars, depth - 1));
			default -> this.call(map, "merge", type.value(), key, this.value(type, vars, depth),
				this.expressions.createExpression(FunctionalType.biFunction(type.value(), type.value(), type.value()), vars, depth - 1));
		};
	}

	/**
	 * A call that is useful as a statement.
	 */
	Expression createStatement(Var map, VarsEntry vars, int depth, boolean functions) {
		if (map.type() instanceof EntryType entry) {
			return this.call(map, "setValue", entry.value(), this.expressions.createExpression(entry.value(), vars, depth));
		}
		MapType type = (MapType) map.type();
		List<Supplier<Expression>> options = new ArrayList<>();
		options.add(() -> this.call(map, "put", type.value(), this.key(type, vars, depth), this.value(type, vars, depth)));
		options.add(() -> this.call(map, "put", type.value(), this.key(type, vars, depth), this.value(type, vars, depth)));
		options.add(() -> this.call(map, "remove", type.value(), this.objectArgument(type.key(), vars, depth)));
		if (functions) {
			options.add(() -> this.compute(map, vars, depth));
			options.add(() -> this.compute(map, vars, depth));
			options.add(() -> this.call(map, "forEach", null, this.expressions.createExpression(FunctionalType.biConsumer(type.key(), type.value()), vars, depth)));
			options.add(() -> this.call(map, "replaceAll", null, this.expressions.createExpression(FunctionalType.biFunction(type.key(), type.value(), type.value()), vars, depth)));
			options.add(() -> {
				List<Type> elementTypes = new ArrayList<>();
				Expression view = this.view(this.expressions.read(map), elementTypes);
				return call(view, "removeIf", PrimitiveTypes.BOOLEAN, this.expressions.createExpression(FunctionalType.predicate(elementTypes.get(0)), vars, depth));
			});
			if (type.value() instanceof ListType list && list.writeType() != null) {
				Supplier<Expression> group = () -> call(
					this.call(map, "computeIfAbsent", list, this.key(type, vars, depth), this.expressions.createExpression(FunctionalType.function(type.key(), list), vars, depth - 1)),
					"add", PrimitiveTypes.BOOLEAN, this.expressions.createExpression(list.writeType(), vars, depth - 1));
				options.add(group);
				options.add(group);
			}
		}
		return this.pick(options).get();
	}

	private Expression key(MapType type, VarsEntry vars, int depth) {
		return this.expressions.createExpression(type.key(), vars, depth - 1);
	}

	private Expression value(MapType type, VarsEntry vars, int depth) {
		return this.expressions.createExpression(type.value(), vars, depth - 1);
	}

	private Expression objectArgument(Type type, VarsEntry vars, int depth) {
		return Boxing.objectArgument(type, this.expressions.createExpression(type, vars, depth - 1));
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
