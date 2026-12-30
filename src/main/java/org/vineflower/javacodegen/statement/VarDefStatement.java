package org.vineflower.javacodegen.statement;

import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.List;

public record VarDefStatement(
	Type outerVarType,
	List<? extends VarDeclaration> varDeclarations,
	VarsEntry varsEntry
) implements SimpleSingleCompletingStatement, LabelImpossible {
	public VarDefStatement {
		VarsEntry.freeze(varsEntry);
	}

	@Override
	public void javaLike(StringBuilder builder, String indentation) {
		builder.append(indentation);
		this.varDeclarations.get(0).typeJavaLike(builder, this.outerVarType);
		boolean first = true;
		for (VarDeclaration varDeclaration : this.varDeclarations) {
			if (!first) {
				builder.append(", ");
			}
			varDeclaration.javaLike(builder);

			first = false;
		}
		builder.append(";\n");
		this.addDebugVarInfo(builder, indentation);
	}

	/**
	 * @param inferred whether to write the type as {@code var}
	 */
	public record VarDeclaration(
            Var var,
            int arrayDepth,
            Expression value, // nullable
            boolean inferred
	) {
		/**
		 * The declaration of a single variable.
		 */
		public void declarationJavaLike(StringBuilder builder) {
			this.typeJavaLike(builder, this.var.type());
			this.javaLike(builder);
		}

		void typeJavaLike(StringBuilder builder, Type type) {
			if (this.var.finalType().isDeclared()) {
				builder.append("final ");
			}
			if (this.inferred) {
				builder.append("var");
			} else {
				type.javaLike(builder);
			}
			builder.append(" ");
		}

		public void javaLike(StringBuilder builder) {
			this.var.javaLike(builder);
			builder.append("[]".repeat(this.arrayDepth));
			if (this.value != null) {
				builder.append(" = ");
				this.value.javaLike(builder);
			}
		}
	}

}
