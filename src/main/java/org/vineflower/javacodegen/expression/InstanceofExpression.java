package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;

/**
 * @param pattern null for a plain type test
 */
public record InstanceofExpression(Expression expression, Type checkedType, Pattern pattern) implements Expression {
	@Override
	public Type type() {
		return PrimitiveTypes.BOOLEAN;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		Expression.nested(this.expression, builder);
		builder.append(" instanceof ");
		if (this.pattern != null) {
			this.pattern.javaLike(builder);
		} else {
			this.checkedType.javaLike(builder);
		}
	}
}
