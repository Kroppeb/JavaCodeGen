package org.vineflower.javacodegen.vars;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.types.Type;

/**
 * A local variable or a field. Identity matters: two variables are never equal, even with the same name.
 * <p>
 * Effective finality doesn't depend on source order, so a variable that is modified anywhere
 * can never be captured by a lambda, and a captured one can never be modified afterwards.
 * That doesn't go for fields, which aren't captured.
 */
public final class Var {
	private final String name;
	private final Type type;
	private final FinalType finalType;
	private final Kind kind;
	private @Nullable Object constantValue;
	private boolean modified;
	private boolean captured;
	private boolean initialized;

	/**
	 * The name of an unnamed variable, which isn't added to the scope as it can't be read.
	 */
	public static final String UNNAMED = "_";

	public enum Kind {
		LOCAL,
		FIELD,
		STATIC_FIELD,
	}

	public Var(String name, Type type, FinalType finalType) {
		this(name, type, finalType, Kind.LOCAL);
	}

	public Var(String name, Type type, FinalType finalType, Kind kind) {
		this.name = name;
		this.type = type;
		this.finalType = finalType;
		this.kind = kind;
	}

	/**
	 * The same variable as code refers to it in another way.
	 */
	public Var withName(String name, FinalType finalType) {
		Var out = new Var(name, this.type, finalType, this.kind);
		out.constantValue = this.constantValue;
		return out;
	}

	/**
	 * @param value of its initializer, null when that isn't a constant expression
	 */
	public Var withConstantValue(@Nullable Object value) {
		this.constantValue = value;
		return this;
	}

	/**
	 * What reading it gives as a constant expression, or null.
	 */
	public @Nullable Object constantValue() {
		return this.finalType == FinalType.CONSTANT ? this.constantValue : null;
	}

	public Kind kind() {
		return this.kind;
	}

	public boolean isField() {
		return this.kind != Kind.LOCAL;
	}

	public String name() {
		return this.name;
	}

	public Type type() {
		return this.type;
	}

	public FinalType finalType() {
		return this.finalType;
	}

	public boolean canModify() {
		return !this.finalType.isFinal() && !this.captured;
	}

	/**
	 * Whether a statement can give this blank final its only value, after which it can still be captured.
	 */
	public boolean canInitialize(VarState state) {
		return this.finalType == FinalType.FINAL && !this.initialized && state.isDefiniteUnassigned();
	}

	/**
	 * For a blank final that no later code can assign, whatever its state there.
	 */
	void markInitialized() {
		this.initialized = true;
	}

	public void markModified() {
		if (!this.canModify()) {
			throw new IllegalStateException("Can't modify " + this.name);
		}
		this.modified = !this.isField();
	}

	public boolean canCapture() {
		return !this.modified;
	}

	public void markCaptured() {
		if (this.isField()) {
			return;
		}
		if (!this.canCapture()) {
			throw new IllegalStateException("Can't capture modified " + this.name);
		}
		this.captured = true;
	}

	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
	}

	@Override
	public String toString() {
		return "Var[" + this.name + ": " + this.type.toJava() + "]";
	}
}
