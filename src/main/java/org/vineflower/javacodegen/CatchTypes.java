package org.vineflower.javacodegen;

import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

/**
 * Chooses what the catch clauses of a try statement catch, before the last one that catches everything. A clause for a
 * superclass can only come after those for its subclasses.
 */
final class CatchTypes {
	private final Random random;
	private final FeatureSelector selector;
	private final List<Type> library = new ArrayList<>(BasicType.UNRELATED_EXCEPTIONS);
	private final List<Type> own;

	CatchTypes(Random random, FeatureSelector selector, List<NestedClass> classes) {
		this.random = random;
		this.selector = selector;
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
			List<Type> own = unrelated(this.own, out);
			List<Type> library = unrelated(this.library, out);
			if (own.isEmpty() && library.isEmpty()) {
				break;
			}
			List<Type> candidates = library.isEmpty() || !own.isEmpty() && this.selector.maybe(Feature.EXCEPTION_USED) ? own : library;
			Type type = candidates.get(this.random.nextInt(candidates.size()));
			this.library.remove(type);
			this.own.removeIf(other -> Type.isSubtype(other, type));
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
		return Stream.concat(own, BasicType.UNRELATED_EXCEPTIONS.stream())
			.filter(candidate -> types.stream().allMatch(type -> Type.isSubtype(type, candidate))).findFirst().orElse(BasicType.RUNTIME_EXCEPTION);
	}

	private static List<Type> unrelated(List<Type> candidates, List<Type> chosen) {
		return candidates.stream().filter(candidate -> chosen.stream().noneMatch(type -> Type.isSubtype(type, candidate))).toList();
	}
}
