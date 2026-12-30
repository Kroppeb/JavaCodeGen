package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.vars.Var;

import java.util.List;

/**
 * Either an expression body, or a block body that is followed by {@code return result;} when it
 * completes normally and the type returns a value.
 *
 * @param varParameters whether to write the parameters as {@code (var x)} instead of {@code (x)}
 * @param result the returned value of a block body, null when the block doesn't complete normally or for void
 */
public record LambdaExpression(
	FunctionalType type,
	List<Var> parameters,
	boolean varParameters,
	Expression expressionBody,
	List<? extends Statement> blockBody,
	Expression result
) implements Expression {
	public LambdaExpression {
		assert (expressionBody == null) != (blockBody == null);
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append('(');
		for (int i = 0; i < this.parameters.size(); i++) {
			if (i > 0) {
				builder.append(", ");
			}
			builder.append(this.varParameters ? "var " : "").append(this.parameters.get(i).name());
		}
		builder.append(") -> ");
		if (this.expressionBody != null) {
			Expression.nested(this.expressionBody, builder);
		} else {
			builder.append("{\n");
			for (Statement statement : this.blockBody) {
				statement.javaLike(builder, BODY_INDENTATION);
			}
			if (this.result != null) {
				builder.append(BODY_INDENTATION).append("return ");
				this.result.javaLike(builder);
				builder.append(";\n");
			}
			builder.append('}');
		}
	}

	// Expressions render without knowing their indentation, so bodies get a fixed one.
	static final String BODY_INDENTATION = "\t\t\t";
}
