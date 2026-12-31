package org.vineflower.javacodegen;

import org.vineflower.javacodegen.expression.Boxing;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.StaticMethodInvocationExpression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Calls of static methods of the library, many of them overloaded for several primitives.
 */
final class LibraryCalls {
	// what each type widens to comes after it, apart from char
	private static final List<PrimitiveTypes> BY_WIDTH = List.of(
		PrimitiveTypes.BYTE, PrimitiveTypes.SHORT, PrimitiveTypes.CHAR, PrimitiveTypes.INT, PrimitiveTypes.LONG, PrimitiveTypes.FLOAT, PrimitiveTypes.DOUBLE);

	private final Random random;
	private final TypeCreator types;
	private final ExpressionCreator expressions;

	LibraryCalls(Random random, TypeCreator types, ExpressionCreator expressions) {
		this.random = random;
		this.types = types;
		this.expressions = expressions;
	}

	private record Method(String owner, String name, List<Type> parameters) {
		Method(String owner, String name, Type... parameters) {
			this(owner, name, List.of(parameters));
		}
	}

	static boolean returns(Type type) {
		return type instanceof PrimitiveTypes && type != PrimitiveTypes.BYTE && type != PrimitiveTypes.SHORT || type == BasicType.STRING;
	}

	/**
	 * @param type one of those that {@link #returns} allows
	 */
	Expression create(Type type, VarsEntry vars, int depth) {
		List<Method> methods = this.methods(type);
		Method method = methods.get(this.random.nextInt(methods.size()));
		List<Expression> arguments = new ArrayList<>();
		for (Type parameter : method.parameters) {
			Expression argument = this.expressions.createExpression(parameter, vars, depth - 1);
			arguments.add(parameter instanceof PrimitiveTypes primitive ? Boxing.overloadedArgument(primitive, argument) : argument);
		}
		return new StaticMethodInvocationExpression(new BasicType(method.owner), method.name, arguments, type);
	}

	private List<Method> methods(Type type) {
		List<Method> out = new ArrayList<>();
		if (type == BasicType.STRING) {
			out.add(new Method("Integer", "toString", PrimitiveTypes.INT));
			out.add(new Method("Integer", "toHexString", PrimitiveTypes.INT));
			out.add(new Method("Long", "toString", PrimitiveTypes.LONG));
			out.add(new Method("Character", "toString", PrimitiveTypes.CHAR));
			out.add(new Method("String", "join", type, type, type));
			return out;
		}
		switch ((PrimitiveTypes) type) {
			case BOOLEAN -> {
				out.add(new Method("Character", "isLetter", PrimitiveTypes.CHAR));
				out.add(new Method("Character", "isLetter", PrimitiveTypes.INT));
				out.add(new Method("Float", "isNaN", PrimitiveTypes.FLOAT));
				out.add(new Method("Double", "isNaN", PrimitiveTypes.FLOAT));
				out.add(new Method("Double", "isNaN", PrimitiveTypes.DOUBLE));
				out.add(new Method("Objects", "isNull", BasicType.OBJECT));
				if (this.expressions.canCallObjectMethods(BasicType.OBJECT)) {
					out.add(new Method("Objects", "equals", BasicType.OBJECT, BasicType.OBJECT));
				}
				out.add(new Method("Objects", "equals", BasicType.STRING, BasicType.OBJECT));
			}
			case CHAR -> out.add(new Method("Character", "toUpperCase", type));
			default -> {
				for (String name : List.of("max", "min")) {
					// the wider argument decides the overload
					out.add(new Method("Math", name, type, this.narrower(type)));
					out.add(new Method("Math", name, this.narrower(type), type));
				}
				out.add(new Method("Math", "abs", type));
			}
		}
		if (type == PrimitiveTypes.INT) {
			out.add(new Method("Math", "floorMod", type, type));
			out.add(new Method("Math", "round", PrimitiveTypes.FLOAT));
			out.add(new Method("Character", "getNumericValue", PrimitiveTypes.CHAR));
			PrimitiveTypes compared = this.types.createPrimitiveType();
			out.add(new Method(compared.box().toJava(), "compare", compared, compared));
			List<Type> hashed = new ArrayList<>();
			for (int i = 1 + this.random.nextInt(3); i > 0; i--) {
				hashed.add(this.random.nextInt(4) == 0 ? BasicType.STRING : this.types.createPrimitiveType());
			}
			out.add(new Method("Objects", "hash", hashed));
		} else if (type == PrimitiveTypes.LONG) {
			out.add(new Method("Math", "floorDiv", type, type));
			out.add(new Method("Math", "round", PrimitiveTypes.DOUBLE));
		} else if (type == PrimitiveTypes.DOUBLE) {
			out.add(new Method("Math", "sqrt", this.narrower(type)));
		}
		return out;
	}

	private Type narrower(Type type) {
		return BY_WIDTH.get(this.random.nextInt(BY_WIDTH.indexOf((PrimitiveTypes) type) + 1));
	}
}
