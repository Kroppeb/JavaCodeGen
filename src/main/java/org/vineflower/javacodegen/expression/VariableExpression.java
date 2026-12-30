package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;

public record VariableExpression(Var var) implements Expression {
	@Override
	public Type type() {
		return this.var.type();
	}

	@Override
	public boolean isConstant() {
		return this.var.finalType() == FinalType.CONSTANT;
	}

	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		this.var.javaLike(builder);
	}
}
