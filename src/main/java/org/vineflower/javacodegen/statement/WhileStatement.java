package org.vineflower.javacodegen.statement;

import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.List;

/**
 * @param doWhile   whether the condition comes after the body
 * @param condition null for {@code true}
 */
public record WhileStatement(
	boolean doWhile,
	Expression condition,
	Statement block,
	List<? extends SimpleSingleNoFallThroughStatement> breaks,
	List<? extends SimpleSingleNoFallThroughStatement> continues,
	VarsEntry varsEntry,
	List<? extends SimpleSingleNoFallThroughStatement> breakOuts
) implements Continuable {
	public WhileStatement {
		VarsEntry.freeze(varsEntry);
		this.initMarks(breaks, continues);
	}

	@Override
	public boolean completesNormally() {
		return this.condition != null || this.hasBreak();
	}


	@Override
	public void javaLike(StringBuilder builder, String indentation) {
		// check if we need a label
		this.addLabel(builder, indentation);

		if (this.doWhile) {
			builder.append(indentation).append("do\n");
			this.blockJavaLike(builder, indentation);
			builder.append(indentation);
			this.conditionJavaLike(builder);
			builder.append(";\n");
		} else {
			builder.append(indentation);
			this.conditionJavaLike(builder);
			builder.append(" \n");
			this.blockJavaLike(builder, indentation);
		}
		this.addDebugVarInfo(builder, indentation);
	}

	private void conditionJavaLike(StringBuilder builder) {
		builder.append("while (");
		if (this.condition != null) {
			this.condition.javaLike(builder);
		} else {
			builder.append("true");
		}
		builder.append(')');
	}

	private void blockJavaLike(StringBuilder builder, String indentation) {
		this.block.javaLike(builder, indentation + (this.block instanceof Scope ? "" : "\t"));
	}


	@Override
	public String toString() {
		return "WhileStatement@" + System.identityHashCode(this) + "[" +
			   "cond=" + this.condition + ']' +
			   "block=" + this.block + ']';
	}

}
