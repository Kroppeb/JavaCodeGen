package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;

/**
 * @param binding the pattern variable, or null for a plain type test
 */
public record InstanceofExpression(Expression expression, Type checkedType, Var binding) implements Expression {
	@Override
	public Type type() {
		return PrimitiveTypes.BOOLEAN;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		Expression.nested(this.expression, builder);
		builder.append(" instanceof ");
		this.checkedType.javaLike(builder);
		if (this.binding != null) {
			builder.append(' ').append(this.binding.name());
		}
	}
}
