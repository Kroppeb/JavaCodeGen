package org.vineflower.javacodegen;

import org.vineflower.javacodegen.expression.BinaryOperatorExpression;
import org.vineflower.javacodegen.expression.Boxing;
import org.vineflower.javacodegen.expression.CastExpression;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.InstanceMethodInvocationExpression;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.expression.NewExpression;
import org.vineflower.javacodegen.expression.StaticMethodInvocationExpression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

/**
 * Calls of methods of String and StringBuilder.
 */
final class StringExpressions {
	private static final BasicType BUILDER = new BasicType("StringBuilder");

	private final Random random;
	private final TypeCreator types;
	private final ExpressionCreator expressions;

	StringExpressions(Random random, TypeCreator types, ExpressionCreator expressions) {
		this.random = random;
		this.types = types;
		this.expressions = expressions;
	}

	/**
	 * Whether String has a method that returns this.
	 */
	static boolean returns(Type type) {
		return type == PrimitiveTypes.INT || type == PrimitiveTypes.CHAR || type == PrimitiveTypes.BOOLEAN || type == BasicType.STRING;
	}

	/**
	 * @param type one of those that {@link #returns} allows
	 */
	Expression call(Type type, VarsEntry vars, int depth) {
		// the receiver comes first, as it's evaluated first
		Expression string = this.string(vars, depth);
		Supplier<Expression> text = () -> this.string(vars, depth);
		Supplier<Expression> index = () -> this.expressions.createIndex(vars);
		Supplier<Expression> character = () -> this.expressions.createExpression(PrimitiveTypes.CHAR, vars, depth - 1);
		List<Supplier<Expression>> options = new ArrayList<>();
		if (type == PrimitiveTypes.INT) {
			options.add(() -> call(string, "length", type));
			options.add(() -> call(string, "hashCode", type));
			options.add(() -> call(string, "compareTo", type, text.get()));
			options.add(() -> call(string, "indexOf", type, text.get()));
			options.add(() -> call(string, "indexOf", type, character.get()));
			options.add(() -> call(string, "lastIndexOf", type, character.get(), index.get()));
		} else if (type == PrimitiveTypes.CHAR) {
			options.add(() -> call(string, "charAt", type, index.get()));
		} else if (type == PrimitiveTypes.BOOLEAN) {
			options.add(() -> call(string, "isEmpty", type));
			options.add(() -> call(string, "equals", type, text.get()));
			options.add(() -> call(string, "equals", type, this.expressions.createExpression(BasicType.OBJECT, vars, depth - 1)));
			options.add(() -> call(string, "startsWith", type, text.get()));
			options.add(() -> call(string, "contains", type, text.get()));
		} else {
			options.add(() -> call(string, "substring", type, index.get()));
			options.add(() -> call(string, "substring", type, index.get(), index.get()));
			options.add(() -> call(string, "concat", type, text.get()));
			options.add(() -> call(string, "trim", type));
			options.add(() -> call(string, "toUpperCase", type));
			options.add(() -> call(string, "replace", type, character.get(), character.get()));
			options.add(() -> call(string, "replace", type, text.get(), text.get()));
			if (this.expressions.javaVersion() >= 11) {
				options.add(() -> call(string, "repeat", type, new LiteralExpression(PrimitiveTypes.INT, this.random.nextInt(4))));
			}
		}
		return options.get(this.random.nextInt(options.size())).get();
	}

	/**
	 * {@code new StringBuilder("a").append(1).insert(0, 'b').reverse().toString()}
	 */
	Expression build(VarsEntry vars, int depth) {
		Expression out = new NewExpression(BUILDER, switch (this.random.nextInt(4)) {
			case 0 -> List.of(this.string(vars, depth));
			// not appended: a char is the capacity
			case 1 -> List.of(this.expressions.createPrimitiveConstantExpression(PrimitiveTypes.CHAR));
			default -> List.of();
		});
		for (int i = this.random.nextInt(5); i > 0; i--) {
			out = switch (this.random.nextInt(8)) {
				case 0 -> call(out, "insert", BUILDER, this.position(vars), this.appended(vars, depth));
				case 1 -> call(out, "reverse", BUILDER);
				default -> call(out, "append", BUILDER, this.appended(vars, depth));
			};
		}
		return call(out, "toString", BasicType.STRING);
	}

	/**
	 * Not boxed: then both a primitive and an Object could be inserted, as each needs a conversion of some argument.
	 */
	private Expression position(VarsEntry vars) {
		Expression out = Boxing.overloadedArgument(PrimitiveTypes.INT, this.expressions.createIndex(vars));
		return Boxing.isBoxed(out) ? new CastExpression(PrimitiveTypes.INT, out) : out;
	}

	/**
	 * An object that is turned into text, {@code vvv1 + "a"} or {@code String.valueOf(vvv1)}.
	 */
	Expression describe(Expression object, VarsEntry vars, int depth) {
		return switch (this.random.nextInt(4)) {
			case 0 -> new StaticMethodInvocationExpression(BasicType.STRING, "valueOf", List.of(object), BasicType.STRING);
			case 1 -> call(call(new NewExpression(BUILDER, List.of()), "append", BUILDER, object), "toString", BasicType.STRING);
			default -> {
				Expression text = ExpressionCreator.leftOperand(this.string(vars, depth));
				yield this.random.nextBoolean()
					? new BinaryOperatorExpression(text, object, BinaryOperatorExpression.Operator.ADD, BasicType.STRING)
					: new BinaryOperatorExpression(object, text, BinaryOperatorExpression.Operator.ADD, BasicType.STRING);
			}
		};
	}

	private Expression appended(VarsEntry vars, int depth) {
		if (this.random.nextInt(3) == 0) {
			return this.string(vars, depth);
		}
		PrimitiveTypes type = this.types.createPrimitiveType();
		return Boxing.overloadedArgument(type, this.expressions.createExpression(type, vars, depth - 1));
	}

	private Expression string(VarsEntry vars, int depth) {
		return this.expressions.createExpression(BasicType.STRING, vars, depth - 1);
	}

	private static Expression call(Expression receiver, String method, Type type, Expression... arguments) {
		return new InstanceMethodInvocationExpression(receiver, method, List.of(arguments), type);
	}
}
