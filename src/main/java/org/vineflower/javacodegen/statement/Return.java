package org.vineflower.javacodegen.statement;

import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.vars.VarsEntry;

/**
 * @param value null in a void method
 */
public record Return(
		VarsEntry breakOutVars,
		Expression value
) implements SimpleSingleNoFallThroughStatement {
	public Return {
		VarsEntry.freeze(breakOutVars);
	}

	@Override
	public String toString() {
		return "Return";
	}

	@Override
	public void javaLike(StringBuilder builder, String indentation) {
		builder.append(indentation).append("return");
		if (this.value != null) {
			builder.append(' ');
			this.value.javaLike(builder);
		}
		builder.append(";\n");
	}
}
