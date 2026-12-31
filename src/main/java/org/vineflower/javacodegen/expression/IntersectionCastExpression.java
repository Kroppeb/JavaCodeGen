package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

import java.util.Iterator;
import java.util.List;

/**
 * {@code (Runnable & Serializable) () -> ...}
 *
 * @param type  the one of the types that the value is used as
 * @param types in the order they're written in
 */
public record IntersectionCastExpression(Type type, List<Type> types, Expression expression) implements Expression {
	@Override
	public void javaLike(StringBuilder builder) {
		builder.append('(');
		for (Iterator<Type> i = this.types.iterator(); i.hasNext(); ) {
			i.next().javaLike(builder);
			builder.append(i.hasNext() ? " & " : ") ");
		}
		Expression.nested(this.expression, builder);
	}
}
