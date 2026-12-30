package org.vineflower.javacodegen.creating;

import org.vineflower.javacodegen.ExpressionCreator;
import org.vineflower.javacodegen.expression.CaseLabels;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;

import java.util.List;
import java.util.function.Predicate;

public class EnumSwitchContext implements SwitchContext {
	private final ExpressionCreator expressionCreator;
	private Type type;
	private int branchesIn = -1;

	/**
	 * @param type the enum to switch on when there is no variable of any
	 */
	public EnumSwitchContext(ExpressionCreator expressionCreator, Type type) {
		this.expressionCreator = expressionCreator;
		this.type = type;
	}

	private List<String> constants() {
		return this.expressionCreator.enumConstants(this.type);
	}

	@Override
	public Type getType(boolean isDefault) {
		return this.type;
	}

	@Override
	public void setVar(Var var) {
		this.type = var.type();
	}

	@Override
	public Expression createDefault() {
		return this.expressionCreator.createEnumConstant(this.type);
	}

	@Override
	public int modifyCaseAmt(int rawIn) {
		return Math.min(rawIn, this.constants().size() / this.branchesIn);
	}

	@Override
	public int modifyBranchAmt(int rawIn) {
		return this.branchesIn = Math.min(rawIn, this.constants().size());
	}

	@Override
	public Expression makeCaseLiteral(ExpressionCreator expressionCreator) {
		List<String> constants = this.constants();
		return new CaseLabels.EnumConstant(this.type, constants.get(expressionCreator.getRandom().nextInt(constants.size())));
	}

	@Override
	public Predicate<Type> buildFilter() {
		return EnumType::isEnum;
	}
}
