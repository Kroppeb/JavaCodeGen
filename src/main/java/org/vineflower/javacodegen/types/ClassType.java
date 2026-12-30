package org.vineflower.javacodegen.types;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A class declared in the generated class. Its members aren't here, as those can have the class itself as their type.
 *
 * @param typeParameters empty for a class that isn't generic
 * @param typeArguments  the type parameters themselves for the declaration
 */
public record ClassType(String name, List<TypeVariable> typeParameters, List<Type> typeArguments) implements Type {
	public boolean isGeneric() {
		return !this.typeParameters.isEmpty();
	}

	public ClassType withTypeArguments(List<Type> arguments) {
		return new ClassType(this.name, this.typeParameters, arguments);
	}

	/**
	 * What the type parameters stand for.
	 */
	public Map<TypeVariable, Type> values() {
		Map<TypeVariable, Type> out = new HashMap<>();
		for (int i = 0; i < this.typeParameters.size(); i++) {
			out.put(this.typeParameters.get(i), this.typeArguments.get(i));
		}
		return out;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
		if (this.isGeneric()) {
			builder.append('<').append(this.typeArguments.stream().map(Type::toJava).collect(Collectors.joining(", "))).append('>');
		}
	}
}
