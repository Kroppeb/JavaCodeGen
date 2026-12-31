package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.Type;

/**
 * {@code int[].class}
 */
public record ClassLiteralExpression(Type of) implements Expression {
	private static final BasicType CLASS = new BasicType("Class");

	@Override
	public Type type() {
		return CLASS;
	}

	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		this.of.javaLike(builder);
		builder.append(".class");
	}
}
