package org.vineflower.javacodegen;

import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.expression.BinaryOperatorExpression;
import org.vineflower.javacodegen.expression.BooleanBinaryOperatorExpression;
import org.vineflower.javacodegen.expression.CastExpression;
import org.vineflower.javacodegen.expression.CompareBinaryOperatorExpression;
import org.vineflower.javacodegen.expression.ConstantValue;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.TernaryExpression;
import org.vineflower.javacodegen.expression.UnaryOperatorExpression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

/**
 * Constant expressions, {@code field1 * 3 + 1}, which javac replaces by their value.
 */
final class ConstantExpressions {
	private static final int DEPTH = 2;
	private static final List<PrimitiveTypes> NUMERIC_TYPES = Stream.of(PrimitiveTypes.values()).filter(PrimitiveTypes::isNumeric).toList();

	private final Random random;
	private final FeatureSelector selector;
	private final Literals literals;

	ConstantExpressions(Random random, FeatureSelector selector, Literals literals) {
		this.random = random;
		this.selector = selector;
		this.literals = literals;
	}

	/**
	 * Whether a variable of this type can be a constant.
	 */
	static boolean canBeConstant(Type type) {
		return type instanceof PrimitiveTypes || type == BasicType.STRING;
	}

	/**
	 * @param constants to use in it
	 */
	Expression create(Type type, List<Expression> constants) {
		return this.create(type, constants, DEPTH);
	}

	/**
	 * A case label.
	 *
	 * @param selector the type of what the switch is on
	 */
	Expression createLabel(Type selector, List<Expression> constants) {
		if (selector == BasicType.STRING) {
			return this.create(selector, constants);
		}
		PrimitiveTypes type = PrimitiveTypes.unboxed(selector);
		// a label can also have another type than the selector, unless that is boxed
		Expression out = this.create(selector instanceof PrimitiveTypes && this.random.nextInt(3) == 0 ? this.pick(List.of(PrimitiveTypes.BYTE, PrimitiveTypes.SHORT, PrimitiveTypes.CHAR, PrimitiveTypes.INT)) : type, constants);
		Object value = ConstantValue.convert(ConstantValue.of(out), PrimitiveTypes.INT);
		boolean fits = value.equals(ConstantValue.convert(ConstantValue.convert(value, type), PrimitiveTypes.INT));
		return fits ? out : new CastExpression(type, out);
	}

	/**
	 * What tells a label apart from the others in the same switch.
	 */
	static Object labelKey(Expression label) {
		Object value = ConstantValue.of(label);
		return value == null ? label : value instanceof String ? value : ConstantValue.convert(value, PrimitiveTypes.INT);
	}

	private Expression create(Type type, List<Expression> constants, int depth) {
		List<Expression> sameType = constants.stream().filter(constant -> constant.type().equals(type)).toList();
		if (!sameType.isEmpty() && this.random.nextBoolean()) {
			return this.pick(sameType);
		}
		if (depth > 0 && this.random.nextInt(3) != 0) {
			Expression out = this.random.nextInt(8) == 0 && this.selector.canChoose(Feature.TERNARY) ? this.createTernary(type, constants, depth - 1)
				: type instanceof PrimitiveTypes primitive ? primitive == PrimitiveTypes.BOOLEAN ? this.createCondition(constants, depth - 1) : this.createNumber(primitive, constants, depth - 1)
				: this.createConcatenation(constants, depth - 1);
			// a division by zero isn't constant
			if (ConstantValue.of(out) != null) {
				return out;
			}
		}
		return type instanceof PrimitiveTypes primitive ? this.literals.create(primitive) : this.literals.createStringExpression(2);
	}

	private Expression createTernary(Type type, List<Expression> constants, int depth) {
		this.selector.record(Feature.TERNARY);
		try (var ignored = this.selector.enter(Feature.TERNARY)) {
			return new TernaryExpression(this.create(PrimitiveTypes.BOOLEAN, constants, depth), this.create(type, constants, depth), this.create(type, constants, depth), type);
		}
	}

	private Expression createConcatenation(List<Expression> constants, int depth) {
		Expression string = this.create(BasicType.STRING, constants, depth);
		Expression other = this.create(this.random.nextBoolean() ? BasicType.STRING : this.pick(List.of(PrimitiveTypes.values())), constants, depth);
		boolean first = this.random.nextBoolean();
		return new BinaryOperatorExpression(first ? string : other, first ? other : string, BinaryOperatorExpression.Operator.ADD, BasicType.STRING);
	}

	private Expression createCondition(List<Expression> constants, int depth) {
		return switch (this.random.nextInt(4)) {
			case 0 -> new UnaryOperatorExpression(this.create(PrimitiveTypes.BOOLEAN, constants, depth), UnaryOperatorExpression.Operator.NOT);
			case 1 -> new BooleanBinaryOperatorExpression(this.create(PrimitiveTypes.BOOLEAN, constants, depth), this.create(PrimitiveTypes.BOOLEAN, constants, depth),
				this.pick(List.of(BooleanBinaryOperatorExpression.Operator.values())));
			default -> new CompareBinaryOperatorExpression(this.create(this.pick(NUMERIC_TYPES), constants, depth), this.create(this.pick(NUMERIC_TYPES), constants, depth),
				this.pick(List.of(CompareBinaryOperatorExpression.Operator.values())));
		};
	}

	private Expression createNumber(PrimitiveTypes type, List<Expression> constants, int depth) {
		int kind = this.random.nextInt(6);
		if (kind == 0) {
			return new CastExpression(type, this.create(this.pick(NUMERIC_TYPES), constants, depth));
		}
		Expression operand = this.create(type, constants, depth);
		Expression out;
		if (kind == 1) {
			out = new UnaryOperatorExpression(operand, type.isIntegral() && this.random.nextBoolean() ? UnaryOperatorExpression.Operator.BITWISE_NOT : UnaryOperatorExpression.Operator.NEGATE);
		} else {
			List<BinaryOperatorExpression.Operator> operators = new ArrayList<>(List.of(BinaryOperatorExpression.Operator.values()));
			if (!type.isIntegral()) {
				operators.removeIf(operator -> !operator.isArithmetic());
			}
			BinaryOperatorExpression.Operator operator = this.pick(operators);
			out = new BinaryOperatorExpression(operand, this.create(type, constants, depth), operator, type.promoted());
		}
		return out.type() == type ? out : new CastExpression(type, out);
	}

	private <T> T pick(List<T> list) {
		return list.get(this.random.nextInt(list.size()));
	}
}
