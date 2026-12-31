package org.vineflower.javacodegen.statement;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.List;

/**
 * @param lock     null for {@code this}, or the class of Object without one
 * @param inStatic whether there is no {@code this} to lock on
 */
public record MonitorStatement(
		@Nullable Expression lock,
		boolean inStatic,
		Scope body
) implements Statement {

	@Override
	public boolean completesNormally() {
		return this.body.completesNormally();
	}

	@Override
	public VarsEntry varsEntry() {
		return this.body.varsEntry();
	}

	@Override
	public List<? extends SimpleSingleNoFallThroughStatement> breakOuts() {
		return this.body.breakOuts();
	}

	@Override
	public void javaLike(StringBuilder builder, String indentation) {
		builder.append(indentation).append("synchronized (").append(this.lock != null ? this.lock.toJava() : this.inStatic ? "Object.class" : "this").append(") \n");
		this.body.javaLike(builder, indentation);
		this.addDebugVarInfo(builder, indentation);
	}
}
