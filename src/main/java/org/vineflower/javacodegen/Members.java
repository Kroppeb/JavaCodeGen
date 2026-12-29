package org.vineflower.javacodegen;

import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.statement.Scope;
import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * What the class being generated has besides its test method, in the order of declaration.
 */
public final class Members {
	private final List<RecordType> records = new ArrayList<>();
	private final List<Field> fields = new ArrayList<>();
	private final List<Method> methods = new ArrayList<>();

	/**
	 * @param initializer null for the default value
	 */
	public record Field(Var var, Expression initializer) {
	}

	/**
	 * @param typeParameters empty for a method that isn't generic
	 * @param varargs    whether the last parameter, an array, is declared as {@code T...}
	 * @param returnType null for void
	 */
	public record Method(String name, boolean isStatic, List<TypeVariable> typeParameters, List<Var> parameters, boolean varargs, Type returnType, Scope body) {
		private void javaLike(StringBuilder builder, String indentation) {
			builder.append(indentation).append(this.isStatic ? "static " : "");
			if (!this.typeParameters.isEmpty()) {
				builder.append('<').append(this.typeParameters.stream().map(TypeVariable::name).collect(Collectors.joining(", "))).append("> ");
			}
			if (this.returnType == null) {
				builder.append("void");
			} else {
				this.returnType.javaLike(builder);
			}
			builder.append(' ').append(this.name).append('(');
			for (int i = 0; i < this.parameters.size(); i++) {
				Var parameter = this.parameters.get(i);
				if (i > 0) {
					builder.append(", ");
				}
				if (this.varargs && i == this.parameters.size() - 1) {
					((ArrayType) parameter.type()).componentType().javaLike(builder);
					builder.append("...");
				} else {
					parameter.type().javaLike(builder);
				}
				builder.append(' ').append(parameter.name());
			}
			builder.append(") {\n");
			this.body.statements().forEach(statement -> statement.javaLike(builder, indentation + "\t"));
			builder.append(indentation).append("}\n\n");
		}
	}

	void add(RecordType type) {
		this.records.add(type);
	}

	/**
	 * The records declared so far, generic ones with their type parameters as type arguments.
	 */
	List<RecordType> records() {
		return Collections.unmodifiableList(this.records);
	}

	int fieldCount() {
		return this.fields.size();
	}

	void add(Field field) {
		this.fields.add(field);
	}

	int methodCount() {
		return this.methods.size();
	}

	void add(Method method) {
		this.methods.add(method);
	}

	/**
	 * The methods declared so far that code in a static or instance member can call. A method only
	 * calls earlier ones, so there's no recursion.
	 */
	List<Method> callable(boolean fromStatic) {
		return this.methods.stream().filter(method -> !fromStatic || method.isStatic()).toList();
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
		this.records.forEach(type -> type.declarationJavaLike(builder, indentation));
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
		this.methods.forEach(method -> method.javaLike(builder, indentation));
	}
}
