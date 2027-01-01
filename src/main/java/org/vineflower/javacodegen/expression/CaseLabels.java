package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.Type;

import java.util.List;

/**
 * Case labels that aren't ordinary expressions.
 */
public final class CaseLabels {
	private CaseLabels() {
	}

	public enum Default implements Expression {
		INSTANCE;

		@Override
		public Type type() {
			return null;
		}

		@Override
		public void javaLike(StringBuilder builder) {
			builder.append("default");
		}
	}

	/**
	 * An enum constant, which before Java 21 has to be unqualified in a case label.
	 */
	public record EnumConstant(Type type, String name) implements Expression {
		@Override
		public boolean isAtomic() {
			return true;
		}

		@Override
		public void javaLike(StringBuilder builder) {
			builder.append(this.name);
		}
	}

	/**
	 * Several labels for one case. When those are patterns, they can't have named bindings.
	 */
	public record Several(List<? extends Expression> labels) implements Expression {
		@Override
		public Type type() {
			return null;
		}

		@Override
		public void javaLike(StringBuilder builder) {
			for (int i = 0; i < this.labels.size(); i++) {
				if (i > 0) {
					builder.append(", ");
				}
				this.labels.get(i).javaLike(builder);
			}
		}
	}

	/**
	 * A condition as it is written after {@code when}.
	 */
	public record Guard(Expression condition) implements Expression {
		@Override
		public Type type() {
			return this.condition.type();
		}

		@Override
		public void javaLike(StringBuilder builder) {
			// in `when a ? b : c -> {` and `when (Boolean) c -> {` c would be the parameter of a lambda
			if (this.condition instanceof TernaryExpression || this.condition instanceof CastExpression) {
				Expression.nested(this.condition, builder);
				return;
			}
			String text = this.condition.toJava();
			// javac (21 to 25) also does that to c in `when this.<A>b() == c -> {`, but not in parentheses
			if (text.contains(".<")) {
				builder.append('(').append(text).append(')');
			} else {
				builder.append(text);
			}
		}
	}

	/**
	 * @param guard the condition after {@code when}, or null
	 */
	public record GuardedPattern(Pattern pattern, Expression guard) implements Expression {
		@Override
		public Type type() {
			return null;
		}

		@Override
		public void javaLike(StringBuilder builder) {
			this.pattern.javaLike(builder);
			if (this.guard != null) {
				builder.append(" when ");
				new Guard(this.guard).javaLike(builder);
			}
		}
	}
}
