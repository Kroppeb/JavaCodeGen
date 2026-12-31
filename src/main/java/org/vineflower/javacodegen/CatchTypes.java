package org.vineflower.javacodegen;

import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Chooses what the catch clauses of a try statement catch, before the last one that catches everything. A clause for a
 * superclass can only come after those for its subclasses.
 */
final class CatchTypes {
	private final Random random;
	private final FeatureSelector selector;
	private final Set<Type> uncaught;
	private final List<Type> library = new ArrayList<>(BasicType.UNRELATED_EXCEPTIONS);
	private final List<Type> own;

	/**
	 * @param uncaught the checked exceptions that no clause catches yet, which loses the ones that these do
	 */
	CatchTypes(Random random, FeatureSelector selector, List<NestedClass> classes, Set<Type> uncaught) {
		this.random = random;
		this.selector = selector;
		this.uncaught = uncaught;
		this.library.addAll(BasicType.CHECKED_EXCEPTIONS);
		this.own = new ArrayList<>(classes.stream().map(NestedClass::type).filter(ClassType::isException).toList());
	}

	/**
	 * The types of one clause, which can't be subclasses of each other.
	 *
	 * @param count of the library alone there are enough for every clause; it can be fewer than this
	 */
	List<Type> next(int count) {
		List<Type> out = new ArrayList<>();
		while (out.size() < count) {
			List<Type> own = this.candidates(this.own, out);
			List<Type> library = this.candidates(this.library, out);
			if (own.isEmpty() && library.isEmpty()) {
				break;
			}
			List<Type> candidates = library.isEmpty() || !own.isEmpty() && this.selector.maybe(Feature.EXCEPTION_USED) ? own : library;
			List<Type> checked = Stream.concat(own.stream(), library.stream()).filter(CheckedExceptions::isChecked).toList();
			if (!checked.isEmpty() && this.random.nextInt(3) != 0) {
				candidates = checked;
			}
			Type type = candidates.get(this.random.nextInt(candidates.size()));
			this.library.remove(type);
			this.own.removeIf(other -> Type.isSubtype(other, type));
			this.uncaught.removeIf(other -> Type.isSubtype(other, type));
			out.add(type);
		}
		return out;
	}

	/**
	 * The class that a parameter for all of these has, besides the interfaces they share.
	 */
	static Type common(List<Type> types) {
		Stream<Type> own = Stream.of(types.get(0)).filter(ClassType.class::isInstance).map(ClassType.class::cast)
			.flatMap(type -> Stream.concat(Stream.of(type), type.allSupertypes())).filter(type -> !type.isInterface()).map(Type.class::cast);
		return Stream.of(own, BasicType.UNRELATED_EXCEPTIONS.stream(), BasicType.CHECKED_EXCEPTIONS.stream(), Stream.of(BasicType.RUNTIME_EXCEPTION)).<Type>flatMap(candidates -> candidates)
			.filter(candidate -> types.stream().allMatch(type -> Type.isSubtype(type, candidate))).findFirst().orElse(BasicType.EXCEPTION);
	}

	private List<Type> candidates(List<Type> types, List<Type> chosen) {
		return types.stream().filter(this::canCatch).filter(candidate -> chosen.stream().noneMatch(type -> Type.isSubtype(type, candidate))).toList();
	}

	/**
	 * A checked exception has to be one that the code can throw. A subclass of what it throws isn't enough: for a parameter
	 * of another catch clause, javac knows more precisely what it can be.
	 */
	private boolean canCatch(Type type) {
		return !CheckedExceptions.isChecked(type) || this.uncaught.stream().anyMatch(thrown -> Type.isSubtype(thrown, type));
	}
}
