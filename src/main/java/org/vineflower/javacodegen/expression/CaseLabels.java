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
	 * Several patterns in one case label, which can't have named bindings.
	 */
	public record Patterns(List<Pattern> patterns) implements Expression {
		@Override
		public Type type() {
			return null;
		}

		@Override
		public void javaLike(StringBuilder builder) {
			for (int i = 0; i < this.patterns.size(); i++) {
				if (i > 0) {
					builder.append(", ");
				}
				this.patterns.get(i).javaLike(builder);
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
				this.guard.javaLike(builder);
			}
		}
	}
}
