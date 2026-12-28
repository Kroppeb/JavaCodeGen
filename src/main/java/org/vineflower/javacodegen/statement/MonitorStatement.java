package org.vineflower.javacodegen.statement;

import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.List;

/**
 * @param inStatic whether there is no {@code this} to lock on
 */
public record MonitorStatement(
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
		builder.append(indentation).append(this.inStatic ? "synchronized (Object.class) \n" : "synchronized (this) \n");
		this.body.javaLike(builder, indentation);
		this.addDebugVarInfo(builder, indentation);
	}
}
