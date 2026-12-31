package org.vineflower.javacodegen.naming;

import org.vineflower.javacodegen.naming.SourceTokens.Range;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * Gives some variables the name of another one, or of a field. The generator gives each its own name, so this happens on
 * the source, where the scopes of all of them are known.
 */
public final class NameReuse {
	private static final Pattern VARIABLE = Pattern.compile("vvv\\d+");
	private static final Pattern FIELD = Pattern.compile("(?:field|static|part)\\d+");
	private static final int ATTEMPTS = 8;

	private final SourceTokens tokens;
	private final Random random;
	private final List<Variable> variables = new ArrayList<>();
	private final Map<String, List<Integer>> fields = new LinkedHashMap<>();

	/**
	 * A local variable, or a field of an anonymous class.
	 *
	 * @param scope     where it's in scope, at least
	 * @param classBody the innermost one around its declaration
	 */
	private record Variable(List<Integer> uses, boolean isField, Range scope, int classBody) {
		int declaration() {
			return this.uses.get(0);
		}

		boolean isUsedIn(Range range) {
			return this.uses.stream().anyMatch(range::contains);
		}
	}

	private NameReuse(String source, Random random) {
		this.tokens = new SourceTokens(source);
		this.random = random;
		Map<String, List<Integer>> found = new LinkedHashMap<>();
		for (int i = 0; i < this.tokens.size(); i++) {
			String text = this.tokens.text(i);
			if (VARIABLE.matcher(text).matches()) {
				found.computeIfAbsent(text, name -> new ArrayList<>()).add(i);
			} else if (FIELD.matcher(text).matches() && !this.tokens.isMethod(i)) {
				this.fields.computeIfAbsent(text, name -> new ArrayList<>()).add(i);
			}
		}
		found.values().forEach(this::addVariables);
	}

	/**
	 * @param chosen whether to give a variable another name, for each of them
	 */
	public static String apply(String source, Random random, BooleanSupplier chosen) {
		NameReuse out = new NameReuse(source, random);
		List<Variable> order = new ArrayList<>(out.variables);
		Collections.shuffle(order, random);
		for (Variable variable : order) {
			if (chosen.getAsBoolean()) {
				out.rename(variable);
			}
		}
		return out.tokens.source();
	}

	/**
	 * The parameters of a method and those of its overrides have the same names already.
	 */
	private void addVariables(List<Integer> uses) {
		List<Integer> left = uses;
		while (!left.isEmpty()) {
			int declaration = left.get(0);
			boolean isField = this.tokens.isField(declaration);
			int classBody = this.tokens.classBody(declaration);
			Range scope = isField ? this.tokens.body(classBody) : this.tokens.scope(declaration);
			this.variables.add(new Variable(left.stream().filter(scope::contains).toList(), isField, scope, classBody));
			left = left.stream().filter(use -> !scope.contains(use)).toList();
		}
	}

	private void rename(Variable variable) {
		List<String> fieldNames = List.copyOf(this.fields.keySet());
		for (int i = 0; i < ATTEMPTS; i++) {
			boolean likeField = !fieldNames.isEmpty() && this.random.nextBoolean();
			String name = likeField ? this.pick(fieldNames) : this.nameOf(this.pick(this.variables));
			if (!name.equals(this.nameOf(variable)) && this.canHaveName(variable, name)) {
				variable.uses().forEach(use -> this.tokens.rename(use, name));
				return;
			}
		}
	}

	private String nameOf(Variable variable) {
		return this.tokens.text(variable.declaration());
	}

	private boolean canHaveName(Variable variable, String name) {
		Collection<Integer> fieldUses = this.fields.get(name);
		if (fieldUses != null) {
			// a class in its scope can inherit a field with that name
			if (variable.uses().stream().anyMatch(use -> this.tokens.classBody(use) != variable.classBody())) {
				return false;
			}
			if (fieldUses.stream().anyMatch(use -> variable.scope().contains(use) && !this.tokens.isQualified(use))) {
				return false;
			}
			// a compact constructor has parameters with the names of the components
			if (name.startsWith("part") && this.tokens.isRecordBody(variable.classBody())) {
				return false;
			}
		}
		return this.variables.stream().filter(other -> other != variable && this.nameOf(other).equals(name)).allMatch(other -> canShareName(variable, other));
	}

	private static boolean canShareName(Variable a, Variable b) {
		if (!a.scope().overlaps(b.scope())) {
			return true;
		}
		Variable outer = a.scope().contains(b.scope()) ? a : b;
		Variable inner = outer == a ? b : a;
		if (!outer.scope().contains(inner.scope()) || outer.isUsedIn(inner.scope())) {
			return false;
		}
		return inner.isField() ? !inner.scope().equals(outer.scope()) : outer.isField() || inner.classBody() != outer.classBody();
	}

	private <T> T pick(List<T> list) {
		return list.get(this.random.nextInt(list.size()));
	}
}
