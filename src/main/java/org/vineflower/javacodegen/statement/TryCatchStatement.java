package org.vineflower.javacodegen.statement;

import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.List;

public record TryCatchStatement(
	Scope tryStatement,
	List<CatchClause> catches,
	Scope finallyStatement,
	List<Resource> resources,
	VarsEntry varsEntry,
	List<? extends SimpleSingleNoFallThroughStatement> breakOuts
) implements Statement {
	public TryCatchStatement {
		VarsEntry.freeze(varsEntry);
	}

	@Override
	public boolean completesNormally() {
		if (this.finallyStatement != null && !this.finallyStatement.completesNormally()) {
			return false;
		} else if (this.tryStatement.completesNormally()) {
			return true;
		} else {
			for (CatchClause aCatch : this.catches) {
				if (aCatch.catchStatement().completesNormally()) {
					return true;
				}
			}

			return false;
		}
	}

	@Override
	public void javaLike(StringBuilder builder, String indentation) {
		builder.append(indentation).append("try");

		if (!this.resources.isEmpty()) {
			builder.append(" (");
			for (int i = 0; i < this.resources.size(); i++) {
				if (i > 0) {
					builder.append("; ");
				}
				this.resources.get(i).javaLike(builder);
			}
			builder.append(")");
		} else {
			builder.append(" ");
		}

		builder.append('\n');
		this.tryStatement.javaLike(builder, indentation );
		for (CatchClause aCatch : this.catches) {
			aCatch.javaLike(builder, indentation);
		}
		if (this.finallyStatement != null) {
			builder.append(indentation).append("finally ").append('\n');
			this.finallyStatement.javaLike(builder, indentation);
		}
		this.addDebugVarInfo(builder, indentation);
	}

	@FunctionalInterface
	public interface Resource {
		void javaLike(StringBuilder builder);
	}

	/**
	 * @param types more than one for a multi-catch; the variable then has the least upper bound as type
	 */
	public record CatchClause(Var catchVar, List<? extends Type> types, Scope catchStatement) {
		public void javaLike(StringBuilder builder, String indentation) {
			builder
				.append(indentation)
				.append("catch (")
				.append(this.catchVar.finalType().isDeclared() ? "final " : "");
			for (int i = 0; i < this.types.size(); i++) {
				if (i > 0) {
					builder.append(" | ");
				}
				this.types.get(i).javaLike(builder);
			}
			builder
				.append(" ")
				.append(this.catchVar.name())
				.append(")")
				.append('\n');
			this.catchStatement.javaLike(builder, indentation);
		}
	}
}
