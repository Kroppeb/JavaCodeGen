package org.vineflower.javacodegen.statement;

import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.vars.VarsEntry;

/**
 * @param detail the value after the colon, or null
 */
public record AssertStatement(Expression condition, Expression detail, VarsEntry varsEntry) implements SimpleSingleCompletingStatement {
	public AssertStatement {
		VarsEntry.freeze(varsEntry);
	}

	@Override
	public void javaLike(StringBuilder builder, String indentation) {
		builder.append(indentation).append("assert ");
		this.condition.javaLike(builder);
		if (this.detail != null) {
			builder.append(" : ");
			this.detail.javaLike(builder);
		}
		builder.append(";\n");
		this.addDebugVarInfo(builder, indentation);
	}
}
