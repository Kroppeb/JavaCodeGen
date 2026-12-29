package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.ListType;

/**
 * {@code new ArrayList<>(elements)}.
 *
 * @param explicit whether to write the type argument, which is needed where javac has no type to infer it from
 * @param elements a list to copy, null for an empty list
 */
public record NewListExpression(ListType type, boolean explicit, Expression elements) implements Expression {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("new ArrayList<");
		if (this.explicit) {
			this.type.element().javaLike(builder);
		}
		builder.append(">(");
		if (this.elements != null) {
			this.elements.javaLike(builder);
		}
		builder.append(')');
	}
}
