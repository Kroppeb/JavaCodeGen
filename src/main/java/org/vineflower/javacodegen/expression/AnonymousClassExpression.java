package org.vineflower.javacodegen.expression;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.Members;
import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.WildcardType;

import java.util.List;
import java.util.stream.Collectors;

/**
 * {@code new IntSupplier() { ... }}.
 *
 * @param diamond     whether javac infers the type arguments
 * @param fields      declared before the initializer and the methods
 * @param initializer the statements of an initializer block, null without one
 */
public record AnonymousClassExpression(
	FunctionalType type,
	boolean diamond,
	List<Members.Field> fields,
	@Nullable List<? extends Statement> initializer,
	List<Method> methods
) implements Expression {
	/**
	 * @param implementing whether the interface has the method
	 * @param result       returned after the body, null when that doesn't complete normally or for void
	 */
	public record Method(Members.Method declaration, boolean implementing, List<? extends Statement> body, @Nullable Expression result) {
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("new ").append(this.type.name());
		if (!this.type.typeArguments().isEmpty()) {
			builder.append('<').append(this.diamond ? "" : this.type.typeArguments().stream()
				.map(AnonymousClassExpression::withoutWildcard).map(Type::toJava).collect(Collectors.joining(", "))).append('>');
		}
		builder.append("() {\n");
		String indentation = LambdaExpression.BODY_INDENTATION;
		this.fields.forEach(field -> field.javaLike(builder, indentation));
		if (this.initializer != null) {
			builder.append(indentation).append("{\n");
			this.initializer.forEach(statement -> statement.javaLike(builder, indentation + "\t"));
			builder.append(indentation).append("}\n");
		}
		for (Method method : this.methods) {
			// those of the interface have to be public, and with a diamond only private ones can be new
			method.declaration.javaLike(method.implementing ? "public " : this.diamond ? "private " : "", method.body, method.result, builder, indentation);
		}
		builder.append("}");
	}

	/**
	 * A class can't implement an interface with a wildcard. The type of the method's parameter or result has its bound too.
	 */
	private static Type withoutWildcard(Type argument) {
		return argument instanceof WildcardType wildcard && wildcard.bound() != null ? wildcard.bound() : argument;
	}
}
