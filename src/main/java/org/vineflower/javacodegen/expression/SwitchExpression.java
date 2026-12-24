package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.types.Type;

import java.util.List;

public record SwitchExpression(Expression selector, List<Case> cases, Type type) implements Expression {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("switch (");
		this.selector.javaLike(builder);
		builder.append(") {\n");
		for (Case c : this.cases) {
			builder.append(LambdaExpression.BODY_INDENTATION);
			if (c.labels.isEmpty()) {
				builder.append("default");
			} else {
				builder.append("case ");
				for (int i = 0; i < c.labels.size(); i++) {
					if (i > 0) {
						builder.append(", ");
					}
					c.labels.get(i).javaLike(builder);
				}
			}
			builder.append(" -> ");
			if (c.block == null) {
				c.value.javaLike(builder);
				builder.append(";\n");
			} else {
				builder.append("{\n");
				for (Statement statement : c.block) {
					statement.javaLike(builder, LambdaExpression.BODY_INDENTATION + "\t");
				}
				if (c.value != null) {
					builder.append(LambdaExpression.BODY_INDENTATION).append("\tyield ");
					c.value.javaLike(builder);
					builder.append(";\n");
				}
				builder.append(LambdaExpression.BODY_INDENTATION).append("}\n");
			}
		}
		builder.append(LambdaExpression.BODY_INDENTATION).append('}');
	}

	/**
	 * @param labels empty for {@code default}
	 * @param block  null for {@code case X -> value;}
	 * @param value  the value, or what the block yields; null when the block doesn't complete normally
	 */
	public record Case(List<? extends Expression> labels, List<? extends Statement> block, Expression value) {
	}
}
