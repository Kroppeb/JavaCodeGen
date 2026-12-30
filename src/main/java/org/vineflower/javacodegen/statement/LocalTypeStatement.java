package org.vineflower.javacodegen.statement;

import org.vineflower.javacodegen.vars.VarsEntry;

/**
 * The declaration of a local class, record or enum.
 */
public record LocalTypeStatement(Declaration declaration, VarsEntry varsEntry) implements SimpleSingleCompletingStatement {
	@FunctionalInterface
	public interface Declaration {
		void javaLike(StringBuilder builder, String indentation);
	}

	@Override
	public void javaLike(StringBuilder builder, String indentation) {
		this.declaration.javaLike(builder, indentation);
		this.addDebugVarInfo(builder, indentation);
	}
}
