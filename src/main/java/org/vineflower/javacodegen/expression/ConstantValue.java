package org.vineflower.javacodegen.expression;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;

/**
 * Evaluates constant expressions (JLS 15.29) like javac does.
 */
public final class ConstantValue {
	private ConstantValue() {
	}

	/**
	 * @return the value, boxed as the type of the expression, or null when it has none: 1 / 0 isn't constant
	 */
	public static @Nullable Object of(Expression expression) {
		if (!expression.isConstant()) {
			return null;
		}
		Object value = evaluate(expression);
		return value == null ? null : convert(value, expression.type());
	}

	/**
	 * What a constant variable of this type has with this initializer, or null.
	 */
	public static @Nullable Object of(Type type, Expression initializer) {
		Object value = of(initializer);
		return value == null ? null : convert(value, type);
	}

	/**
	 * @param type a primitive type or String
	 */
	public static Object convert(Object value, Type type) {
		if (!(type instanceof PrimitiveTypes primitive) || primitive == PrimitiveTypes.BOOLEAN) {
			return value;
		}
		Number number = number(value);
		return switch (primitive) {
			case BYTE -> (byte) number.intValue();
			case SHORT -> (short) number.intValue();
			case CHAR -> (char) number.intValue();
			case INT -> number.intValue();
			case LONG -> number.longValue();
			case FLOAT -> number.floatValue();
			case DOUBLE -> number.doubleValue();
			case BOOLEAN -> throw new IllegalStateException();
		};
	}

	private static Number number(Object value) {
		return value instanceof Character c ? (Integer) (int) c : (Number) value;
	}

	private static @Nullable Object evaluate(Expression expression) {
		if (expression instanceof LiteralExpression literal) {
			return literal.value();
		} else if (expression instanceof TextBlockExpression block) {
			return block.text();
		} else if (expression instanceof VariableExpression variable) {
			return variable.var().constantValue();
		} else if (expression instanceof CastExpression cast) {
			return of(cast.expression());
		} else if (expression instanceof TernaryExpression ternary) {
			Object condition = of(ternary.condition());
			Object ifTrue = of(ternary.ifTrue());
			Object ifFalse = of(ternary.ifFalse());
			return condition == null || ifTrue == null || ifFalse == null ? null : (boolean) condition ? ifTrue : ifFalse;
		} else if (expression instanceof UnaryOperatorExpression unary) {
			Object inner = of(unary.inner());
			return inner == null ? null : evaluate(unary, inner);
		} else if (expression instanceof BinaryOperatorExpression binary) {
			Object left = of(binary.left());
			Object right = of(binary.right());
			return left == null || right == null ? null : evaluate(binary, left, right);
		} else if (expression instanceof CompareBinaryOperatorExpression compare) {
			Object left = of(compare.left());
			Object right = of(compare.right());
			return left == null || right == null ? null : evaluate(compare, left, right);
		} else if (expression instanceof BooleanBinaryOperatorExpression binary) {
			Object left = of(binary.left());
			Object right = of(binary.right());
			if (left == null || right == null) {
				return null;
			}
			return switch (binary.op()) {
				case AND, ANDAND -> (boolean) left & (boolean) right;
				case OR, OROR -> (boolean) left | (boolean) right;
				case XOR -> (boolean) left ^ (boolean) right;
			};
		}
		return null;
	}

	private static Object evaluate(UnaryOperatorExpression unary, Object inner) {
		if (unary.operator() == UnaryOperatorExpression.Operator.NOT) {
			return !(boolean) inner;
		}
		Object promoted = convert(inner, unary.type());
		if (unary.operator() == UnaryOperatorExpression.Operator.BITWISE_NOT) {
			return promoted instanceof Long number ? (Object) ~number : (Object) ~(int) promoted;
		}
		return switch (promoted) {
			case Integer number -> -number;
			case Long number -> -number;
			case Float number -> -number;
			case Double number -> -number;
			default -> throw new IllegalStateException();
		};
	}

	private static @Nullable Object evaluate(BinaryOperatorExpression binary, Object left, Object right) {
		if (binary.type() == BasicType.STRING) {
			return left.toString() + right;
		}
		Object a = convert(left, binary.type());
		if (binary.op().isShift()) {
			if (right instanceof Long) {
				// javac doesn't take a shift by a long for a constant expression
				return null;
			}
			int distance = number(right).intValue();
			if (a instanceof Long number) {
				return switch (binary.op()) {
					case SHL -> number << distance;
					case SHR -> number >> distance;
					default -> number >>> distance;
				};
			}
			return switch (binary.op()) {
				case SHL -> (int) a << distance;
				case SHR -> (int) a >> distance;
				default -> (int) a >>> distance;
			};
		}
		Object b = convert(right, binary.type());
		return switch (a) {
			case Integer x -> {
				int y = (int) b;
				yield switch (binary.op()) {
					case ADD -> x + y;
					case SUB -> x - y;
					case MUL -> x * y;
					case DIV -> y == 0 ? null : (Integer) (x / y);
					case MOD -> y == 0 ? null : (Integer) (x % y);
					case AND -> x & y;
					case OR -> x | y;
					case XOR -> x ^ y;
					default -> throw new IllegalStateException();
				};
			}
			case Long x -> {
				long y = (long) b;
				yield switch (binary.op()) {
					case ADD -> x + y;
					case SUB -> x - y;
					case MUL -> x * y;
					case DIV -> y == 0 ? null : (Long) (x / y);
					case MOD -> y == 0 ? null : (Long) (x % y);
					case AND -> x & y;
					case OR -> x | y;
					case XOR -> x ^ y;
					default -> throw new IllegalStateException();
				};
			}
			case Float x -> (float) arithmetic(binary.op(), x, (float) b);
			case Double x -> arithmetic(binary.op(), x, (double) b);
			default -> throw new IllegalStateException();
		};
	}

	// a double has more than twice the precision of a float, so rounding the result of two floats once more doesn't change it
	private static double arithmetic(BinaryOperatorExpression.Operator op, double a, double b) {
		return switch (op) {
			case ADD -> a + b;
			case SUB -> a - b;
			case MUL -> a * b;
			case DIV -> a / b;
			case MOD -> a % b;
			default -> throw new IllegalStateException();
		};
	}

	private static boolean evaluate(CompareBinaryOperatorExpression compare, Object left, Object right) {
		if (left instanceof String || left instanceof Boolean) {
			// constant strings are interned
			return left.equals(right) == (compare.op() == CompareBinaryOperatorExpression.Operator.EQ);
		}
		boolean floating = isFloating(left) || isFloating(right);
		if (floating) {
			double a = number(left).doubleValue();
			double b = number(right).doubleValue();
			if (!(left instanceof Double) && !(right instanceof Double)) {
				a = number(left).floatValue();
				b = number(right).floatValue();
			}
			return switch (compare.op()) {
				case GE -> a >= b;
				case GT -> a > b;
				case LE -> a <= b;
				case LT -> a < b;
				case EQ -> a == b;
				case NE -> a != b;
			};
		}
		int order = Long.compare(number(left).longValue(), number(right).longValue());
		return switch (compare.op()) {
			case GE -> order >= 0;
			case GT -> order > 0;
			case LE -> order <= 0;
			case LT -> order < 0;
			case EQ -> order == 0;
			case NE -> order != 0;
		};
	}

	private static boolean isFloating(Object value) {
		return value instanceof Float || value instanceof Double;
	}
}
