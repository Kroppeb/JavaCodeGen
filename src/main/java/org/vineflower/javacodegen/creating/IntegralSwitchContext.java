package org.vineflower.javacodegen.creating;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.ExpressionCreator;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;

import java.util.function.Predicate;

public class IntegralSwitchContext implements SwitchContext {
	private @Nullable Var var;

	@Override
	public Type getType(boolean isDefault) {
		// if not default, var nonnull

		return isDefault ? PrimitiveTypes.INT : var.type();
	}

	@Override
	public void setVar(Var var) {
		this.var = var;
	}

	private int branches = 1;

	@Override
	public int modifyBranchAmt(int rawIn) {
		this.branches = Math.min(rawIn, this.labelCount());
		return this.branches;
	}

	@Override
	public int modifyCaseAmt(int rawIn) {
		return Math.min(rawIn, this.labelCount() / Math.max(this.branches, 1));
	}

	// char case labels are 'a' to 'z', see ExpressionCreator.createPrimitiveConstantExpression
	private int labelCount() {
		return this.var != null && this.var.type() == PrimitiveTypes.CHAR ? 26 : Integer.MAX_VALUE;
	}

	@Override
	public Expression createDefault() {
		return new LiteralExpression(PrimitiveTypes.INT, 10000);
	}

	@Override
	public Expression makeCaseLiteral(ExpressionCreator expressionCreator) {
		return expressionCreator.createPrimitiveConstantExpression((PrimitiveTypes) getType(var == null));
	}

	@Override
	public Predicate<Type> buildFilter() {
		return t -> t instanceof PrimitiveTypes pt && pt.promotesToInt();
	}
}
