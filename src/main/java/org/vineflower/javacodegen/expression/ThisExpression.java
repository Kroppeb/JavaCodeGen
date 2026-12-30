package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.ClassType;

/**
 * @param qualified whether the class name is needed, inside an anonymous class
 */
public record ThisExpression(ClassType type, boolean qualified) implements Expression {
	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.qualified ? this.type.name() + ".this" : "this");
	}
}
