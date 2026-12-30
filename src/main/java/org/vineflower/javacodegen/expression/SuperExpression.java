package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.ClassType;

/**
 * {@code super}, only to access a member of.
 *
 * @param type  the superclass or interface
 * @param owner the interface, or the class whose superclass it is, needed inside an anonymous class; null to leave it out
 */
public record SuperExpression(ClassType type, String owner) implements Expression {
	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.owner == null ? "super" : this.owner + ".super");
	}
}
