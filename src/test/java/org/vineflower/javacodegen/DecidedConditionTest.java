package org.vineflower.javacodegen;

import org.junit.jupiter.api.Test;
import org.vineflower.javacodegen.expression.BooleanBinaryOperatorExpression;
import org.vineflower.javacodegen.expression.CompareBinaryOperatorExpression;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.expression.UnaryOperatorExpression;
import org.vineflower.javacodegen.expression.VariableExpression;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.vineflower.javacodegen.ExpressionCreator.mayBeDecidedByJavac;

class DecidedConditionTest {
	private static final Expression VARIABLE = new VariableExpression(new Var("b", PrimitiveTypes.BOOLEAN, FinalType.NOT_FINAL));
	private static final Expression CONSTANT = new CompareBinaryOperatorExpression(
		new LiteralExpression(PrimitiveTypes.DOUBLE, 0.0), new LiteralExpression(PrimitiveTypes.DOUBLE, 60.04), CompareBinaryOperatorExpression.Operator.LE);

	@Test
	void constantOperandOfShortCircuitDecides() {
		// 0.0 <= 60.04 || b: javac jumps straight to the true branch
		assertTrue(mayBeDecidedByJavac(new BooleanBinaryOperatorExpression(CONSTANT, VARIABLE, BooleanBinaryOperatorExpression.Operator.OROR)));
		assertTrue(mayBeDecidedByJavac(new UnaryOperatorExpression(
			new BooleanBinaryOperatorExpression(VARIABLE, CONSTANT, BooleanBinaryOperatorExpression.Operator.ANDAND), UnaryOperatorExpression.Operator.NOT)));
	}

	@Test
	void nonShortCircuitOperatorsDontDecide() {
		assertFalse(mayBeDecidedByJavac(VARIABLE));
		assertFalse(mayBeDecidedByJavac(new BooleanBinaryOperatorExpression(CONSTANT, VARIABLE, BooleanBinaryOperatorExpression.Operator.OR)));
	}
}
