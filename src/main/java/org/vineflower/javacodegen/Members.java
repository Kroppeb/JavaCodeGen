package org.vineflower.javacodegen;

import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;

/**
 * What the class being generated has besides its test method, in the order of declaration.
 */
public final class Members {
	private final List<Field> fields = new ArrayList<>();

	/**
	 * @param initializer null for the default value
	 */
	public record Field(Var var, Expression initializer) {
	}

	int fieldCount() {
		return this.fields.size();
	}

	void add(Field field) {
		this.fields.add(field);
	}

	/**
	 * The fields declared so far that code in a static or instance member can use.
	 */
	VarsEntry visibleFields(boolean isStatic) {
		VarsEntry out = new VarsEntry();
		for (Field field : this.fields) {
			if (!isStatic || field.var().kind() == Var.Kind.STATIC_FIELD) {
				// a field without an initializer has its default value
				out.create(field.var(), true);
			}
		}
		return out;
	}

	void javaLike(StringBuilder builder, String indentation) {
		for (Field field : this.fields) {
			builder.append(indentation);
			if (field.var().kind() == Var.Kind.STATIC_FIELD) {
				builder.append("static ");
			}
			field.var().type().javaLike(builder);
			builder.append(' ').append(field.var().name());
			if (field.initializer() != null) {
				builder.append(" = ");
				field.initializer().javaLike(builder);
			}
			builder.append(";\n");
		}
		if (!this.fields.isEmpty()) {
			builder.append('\n');
		}
	}
}
