package org.vineflower.javacodegen.creating;

import org.vineflower.javacodegen.ExpressionCreator;
import org.vineflower.javacodegen.expression.CaseLabels;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.StaticFieldAccessExpression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;

import java.util.List;
import java.util.function.Predicate;

public class EnumSwitchContext implements SwitchContext {
	private final List<String> constants;
	private int branchesIn = -1;

	/**
	 * @param constants the constants that exist in the targeted java version
	 */
	public EnumSwitchContext(List<String> constants) {
		this.constants = constants;
	}

	@Override
	public Type getType(boolean isDefault) {
		return BasicType.ELEMENT_TYPE;
	}

	@Override
	public void setVar(Var var) {
	}

	@Override
	public Expression createDefault() {
		return new StaticFieldAccessExpression(BasicType.ELEMENT_TYPE, "TYPE", BasicType.ELEMENT_TYPE);
	}

	@Override
	public int modifyCaseAmt(int rawIn) {
		return Math.min(rawIn, this.constants.size() / this.branchesIn);
	}

	@Override
	public int modifyBranchAmt(int rawIn) {
		return this.branchesIn = Math.min(rawIn, this.constants.size());
	}

	@Override
	public Expression makeCaseLiteral(ExpressionCreator expressionCreator) {
		return new CaseLabels.EnumConstant(BasicType.ELEMENT_TYPE, this.constants.get(expressionCreator.getRandom().nextInt(this.constants.size())));
	}

	@Override
	public Predicate<Type> buildFilter() {
		return t -> t == BasicType.ELEMENT_TYPE;
	}
}
