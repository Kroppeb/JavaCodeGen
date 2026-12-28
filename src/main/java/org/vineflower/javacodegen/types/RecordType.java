package org.vineflower.javacodegen.types;

import java.util.List;

/**
 * A record declared in the generated class.
 */
public record RecordType(String name, List<Component> components) implements Type {
	public record Component(String name, Type type) {
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
	}

	public void declarationJavaLike(StringBuilder builder, String indentation) {
		builder.append(indentation).append("record ").append(this.name).append('(');
		for (int i = 0; i < this.components.size(); i++) {
			Component component = this.components.get(i);
			if (i > 0) {
				builder.append(", ");
			}
			component.type().javaLike(builder);
			builder.append(' ').append(component.name());
		}
		builder.append(") {\n").append(indentation).append("}\n\n");
	}
}
