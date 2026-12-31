package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.Type;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Which checked exceptions the code being generated can throw, and which it does as far as javac can tell.
 */
final class CheckedExceptions {
	/**
	 * @param allowed null for any
	 */
	private record Frame(@Nullable List<Type> allowed, Set<Type> thrown) {
		Frame(@Nullable List<Type> allowed) {
			this(allowed, new LinkedHashSet<>());
		}
	}

	private final List<Frame> frames = new ArrayList<>(List.of(new Frame(List.of())));

	/**
	 * Also for Exception and Throwable.
	 */
	static boolean isChecked(Type type) {
		return isException(type) && type != BasicType.RUNTIME_EXCEPTION && !Type.isSubtype(type, BasicType.RUNTIME_EXCEPTION);
	}

	static boolean isException(Type type) {
		return type instanceof BasicType basic && basic.isException() || type instanceof ClassType declared && declared.isException();
	}

	/**
	 * Starts a method or another body that has to declare what it throws.
	 */
	void enter(List<Type> declared) {
		this.frames.add(new Frame(declared));
	}

	/**
	 * Starts code whose exceptions don't go any further.
	 */
	void enterCaught() {
		this.frames.add(new Frame(null));
	}

	/**
	 * @return the checked exceptions that the code since the last start throws
	 */
	Set<Type> exit() {
		return this.frames.remove(this.frames.size() - 1).thrown();
	}

	private Frame current() {
		return this.frames.get(this.frames.size() - 1);
	}

	boolean allows(Type type) {
		List<Type> allowed = this.current().allowed();
		return !isChecked(type) || allowed == null || covers(allowed, type);
	}

	boolean allows(List<Type> types) {
		return types.stream().allMatch(this::allows);
	}

	/**
	 * Whether a method that declares these can throw this one.
	 */
	static boolean covers(List<Type> declared, Type type) {
		return !isChecked(type) || declared.stream().anyMatch(other -> Type.isSubtype(type, other));
	}

	/**
	 * Remembers that the code being generated throws these.
	 */
	void record(Iterable<Type> types) {
		for (Type type : types) {
			if (isChecked(type)) {
				this.current().thrown().add(type);
			}
		}
	}

	/**
	 * What the code throws so far, for {@link #reset} when the code after it isn't used.
	 */
	Set<Type> mark() {
		return Set.copyOf(this.current().thrown());
	}

	void reset(Set<Type> mark) {
		this.current().thrown().retainAll(mark);
	}
}
