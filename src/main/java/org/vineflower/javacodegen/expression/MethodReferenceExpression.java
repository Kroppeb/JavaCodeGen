package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.FunctionalType;

/**
 * {@code receiver::method} or {@code owner::method}.
 *
 * @param receiver evaluated once, when the reference is; null when there's an owner
 * @param owner    a class name, or {@code this}
 */
public record MethodReferenceExpression(FunctionalType type, Expression receiver, String owner, String method) implements Expression {
	public MethodReferenceExpression {
		assert (receiver == null) != (owner == null);
	}

	@Override
	public void javaLike(StringBuilder builder) {
		if (this.receiver != null) {
			Expression.nested(this.receiver, builder);
		} else {
			builder.append(this.owner);
		}
		builder.append("::").append(this.method);
	}
}
