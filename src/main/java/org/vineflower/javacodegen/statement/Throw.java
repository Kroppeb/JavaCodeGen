package org.vineflower.javacodegen.statement;

import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.vars.VarsEntry;

public record Throw(
	Expression exception,
	VarsEntry breakOutVars
) implements SimpleSingleNoFallThroughStatement {
	public Throw {
		VarsEntry.freeze(breakOutVars);
	}

	@Override
	public String toString() {
		return "Throw";
	}

	@Override
	public void javaLike(StringBuilder builder, String indentation) {
		builder.append(indentation).append("throw ");
		this.exception.javaLike(builder);
		builder.append(";\n");
	}
}
