package org.vineflower.javacodegen.types;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A record declared in the generated class.
 *
 * @param typeArguments the type parameters themselves for the declaration, empty for a record that isn't generic
 * @param parent        the sealed interface it implements, or null
 */
public record RecordType(String name, List<Type> typeArguments, List<Component> components, @Nullable SealedType parent, Supertypes supertypes) implements Type {
	public record Component(String name, Type type) {
	}

	public boolean isGeneric() {
		return !this.typeArguments.isEmpty();
	}

	/**
	 * This declaration with other types for its type parameters.
	 */
	public RecordType withTypeArguments(List<Type> arguments) {
		Map<TypeVariable, Type> values = new HashMap<>();
		for (int i = 0; i < arguments.size(); i++) {
			values.put((TypeVariable) this.typeArguments.get(i), arguments.get(i));
		}
		return (RecordType) TypeVariable.substitute(this, values);
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
		if (this.isGeneric()) {
			builder.append('<').append(this.typeArguments.stream().map(Type::toJava).collect(Collectors.joining(", "))).append('>');
		}
	}

	/**
	 * @param result what the method of its interface returns, null without one
	 * @param body   its other members
	 */
	public void declarationJavaLike(@Nullable String result, String body, StringBuilder builder, String indentation) {
		builder.append(indentation).append("record ").append(this.name);
		if (this.isGeneric()) {
			builder.append(TypeVariable.declaration(this.typeArguments.stream().map(TypeVariable.class::cast).toList()));
		}
		builder.append('(');
		for (int i = 0; i < this.components.size(); i++) {
			Component component = this.components.get(i);
			if (i > 0) {
				builder.append(", ");
			}
			component.type().javaLike(builder);
			builder.append(' ').append(component.name());
		}
		builder.append(')').append(SealedType.implementsClause(this)).append(" {\n").append(body);
		if (result != null) {
			SealedType.implementationJavaLike(this.parent, result, builder, indentation + "\t");
		}
		builder.append(indentation).append("}\n\n");
	}
}
