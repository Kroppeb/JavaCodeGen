package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;

import java.util.List;

public sealed interface Pattern {
	void javaLike(StringBuilder builder);

	/**
	 * {@code Integer x}
	 *
	 * @param inferred whether to write the type as {@code var}, which only a component of a record can
	 */
	record Binding(Var var, boolean inferred) implements Pattern {
		/**
		 * {@code Integer _}
		 */
		public static Binding unnamed(Type type) {
			return new Binding(new Var(Var.UNNAMED, type, FinalType.NOT_FINAL), false);
		}

		@Override
		public void javaLike(StringBuilder builder) {
			if (this.var.finalType().isDeclared()) {
				builder.append("final ");
			}
			if (this.inferred) {
				builder.append("var");
			} else {
				this.var.type().javaLike(builder);
			}
			builder.append(' ').append(this.var.name());
		}
	}

	/**
	 * {@code _}, for a component of a record
	 */
	record Unnamed() implements Pattern {
		@Override
		public void javaLike(StringBuilder builder) {
			builder.append(Var.UNNAMED);
		}
	}

	/**
	 * {@code Point(int x, var y)}
	 *
	 * @param inferred whether to leave out the type arguments of a generic record
	 */
	record Deconstruction(RecordType type, boolean inferred, List<Pattern> components) implements Pattern {
		@Override
		public void javaLike(StringBuilder builder) {
			builder.append(this.inferred ? this.type.name() : this.type.toJava());
			builder.append('(');
			for (int i = 0; i < this.components.size(); i++) {
				if (i > 0) {
					builder.append(", ");
				}
				this.components.get(i).javaLike(builder);
			}
			builder.append(')');
		}
	}
}
