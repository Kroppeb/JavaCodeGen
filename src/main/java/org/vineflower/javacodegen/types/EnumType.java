package org.vineflower.javacodegen.types;

import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * An enum declared in the generated class.
 *
 * @param fields        final fields that the constructor sets
 * @param privateFields whether the fields are private, which before Java 11 takes a synthetic accessor to read
 * @param parent        the interface it implements, or null
 */
public record EnumType(String name, List<String> constants, List<RecordType.Component> fields, boolean privateFields, @Nullable SealedType parent) implements Type {
	/**
	 * Whether this is an enum, of the generated class or of the library.
	 */
	public static boolean isEnum(Type type) {
		return type instanceof EnumType || type == BasicType.ELEMENT_TYPE;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
	}

	/**
	 * @param arguments for each constant, what it passes to the constructor
	 * @param result    what the method of its interface returns, null without one
	 */
	public void declarationJavaLike(List<String> arguments, @Nullable String result, StringBuilder builder, String indentation) {
		String inner = indentation + "\t";
		builder.append(indentation).append("enum ").append(this.name).append(SealedType.implementsClause(this.parent)).append(" {\n").append(inner);
		for (int i = 0; i < this.constants.size(); i++) {
			builder.append(i > 0 ? ", " : "").append(this.constants.get(i)).append(arguments.get(i));
		}
		builder.append(this.fields.isEmpty() && result == null ? "\n" : ";\n");
		if (!this.fields.isEmpty()) {
			for (RecordType.Component field : this.fields) {
				builder.append(inner).append(this.privateFields ? "private " : "").append("final ").append(field.type().toJava())
					.append(' ').append(field.name()).append(";\n");
			}
			builder.append(inner).append(this.name).append('(');
			for (int i = 0; i < this.fields.size(); i++) {
				builder.append(i > 0 ? ", " : "").append(this.fields.get(i).type().toJava()).append(' ').append(this.fields.get(i).name());
			}
			builder.append(") {\n");
			for (RecordType.Component field : this.fields) {
				builder.append(inner).append("\tthis.").append(field.name()).append(" = ").append(field.name()).append(";\n");
			}
			builder.append(inner).append("}\n");
		}
		if (result != null) {
			SealedType.implementationJavaLike(this.parent, result, builder, inner);
		}
		builder.append(indentation).append("}\n\n");
	}
}
