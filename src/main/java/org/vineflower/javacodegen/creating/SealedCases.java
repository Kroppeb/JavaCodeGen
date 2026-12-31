package org.vineflower.javacodegen.creating;

import org.vineflower.javacodegen.ExpressionCreator;
import org.vineflower.javacodegen.FeatureSelector;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.expression.CaseLabels;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.expression.Pattern;
import org.vineflower.javacodegen.expression.StaticFieldAccessExpression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.SealedType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Case labels that together match every value of a sealed interface. They start as one pattern that matches everything,
 * and some patterns are then split into several that match the same.
 */
public final class SealedCases {
	// how deep the patterns that are split can be in each other
	private static final int MAX_DEPTH = 2;
	// how many patterns a record can be split into
	private static final int MAX_RECORD_PATTERNS = 5;

	/**
	 * What a pattern matches.
	 */
	private sealed interface Cover {
	}

	private record Everything(Type type) implements Cover {
	}

	private record Constant(EnumType type, String name) implements Cover {
	}

	private record Components(RecordType type, List<Cover> components) implements Cover {
	}

	/**
	 * @param covers  empty for {@code case null}
	 * @param guarded only when another case without a guard matches the same
	 */
	private record Case(List<Cover> covers, boolean guarded) {
	}

	private final SealedType type;
	private final boolean recordPatterns;
	private final FeatureSelector selector;
	private final ExpressionCreator expressions;
	private final Random random;
	private final List<Case> cases = new ArrayList<>();
	private final boolean hasDefault;
	private int next = 0;

	/**
	 * @param withDefault    whether a {@code default} matches the values of the last case instead, if there are others
	 * @param recordPatterns whether patterns can be record patterns
	 * @param guards         whether patterns can have guards
	 */
	public SealedCases(SealedType type, boolean withDefault, boolean recordPatterns, boolean guards, FeatureSelector selector, ExpressionCreator expressions) {
		this.type = type;
		this.recordPatterns = recordPatterns;
		this.selector = selector;
		this.expressions = expressions;
		this.random = expressions.getRandom();

		List<Cover> covers = this.split(type, MAX_DEPTH, true);
		this.hasDefault = withDefault && covers.size() > 1;
		if (this.hasDefault) {
			covers.remove(covers.size() - 1);
		}
		for (int i = 0; i < covers.size(); ) {
			int start = i++;
			while (i < covers.size() && this.canShareCase(covers.get(start), covers.get(i))) {
				i++;
			}
			List<Cover> shared = List.copyOf(covers.subList(start, i));
			if (guards && shared.size() == 1 && !(shared.get(0) instanceof Constant) && selector.maybe(Feature.SWITCH_GUARD)) {
				this.cases.add(new Case(shared, true));
			}
			this.cases.add(new Case(shared, false));
		}
		if (this.random.nextInt(4) == 0) {
			// not after the last case, which can match everything
			int index = selector.maybe(Feature.SWITCH_NULL_AFTER_PATTERN) ? this.random.nextInt(this.cases.size()) : 0;
			this.cases.add(index, new Case(List.of(), false));
		}
	}

	private boolean canShareCase(Cover first, Cover other) {
		if (first instanceof Constant && other instanceof Constant) {
			return this.random.nextInt(3) == 0;
		}
		return first instanceof Everything && other instanceof Everything
			&& this.selector.canChoose(Feature.UNNAMED) && this.selector.maybe(Feature.SWITCH_MULTI_PATTERN);
	}

	/**
	 * @return in an order where none is matched by an earlier one
	 */
	private List<Cover> split(Type type, int depth, boolean topLevel) {
		List<Cover> out = new ArrayList<>();
		if (type instanceof SealedType sealed && (topLevel || depth > 0)) {
			List<Type> permitted = new ArrayList<>(sealed.testable());
			Collections.shuffle(permitted, this.random);
			boolean incomplete = permitted.size() < sealed.permitted().size();
			boolean rest = incomplete || permitted.size() > 1 && this.random.nextInt(4) == 0;
			int count = rest ? 1 + this.random.nextInt(incomplete ? permitted.size() : permitted.size() - 1) : permitted.size();
			for (Type member : permitted.subList(0, count)) {
				out.addAll(this.split(member, depth - 1, topLevel));
			}
			if (rest) {
				out.add(new Everything(type));
			}
		} else if (type instanceof RecordType record && depth > 0 && this.recordPatterns && this.selector.maybe(Feature.RECORD_PATTERN)) {
			this.splitComponents(record, List.of(), depth, out);
			if (out.size() > MAX_RECORD_PATTERNS) {
				out.clear();
			}
		} else if (type instanceof EnumType declared && topLevel && this.type.equals(declared.parent()) && this.random.nextBoolean()) {
			// only a case label can be a constant, not a pattern in a record pattern; and only one that is sure to have the type of the selector
			declared.constants().forEach(constant -> out.add(new Constant(declared, constant)));
			Collections.shuffle(out, this.random);
		}
		if (out.isEmpty()) {
			out.add(new Everything(type));
		}
		return out;
	}

	private void splitComponents(RecordType record, List<Cover> before, int depth, List<Cover> out) {
		if (before.size() == record.components().size()) {
			out.add(new Components(record, before));
			return;
		}
		Type type = record.components().get(before.size()).type();
		List<Cover> covers = this.random.nextInt(3) != 0 ? this.split(type, depth - 1, false) : List.of(new Everything(type));
		for (Cover cover : covers) {
			List<Cover> components = new ArrayList<>(before);
			components.add(cover);
			this.splitComponents(record, components, depth, out);
		}
	}

	public boolean hasDefault() {
		return this.hasDefault;
	}

	/**
	 * The number of labels, besides {@code default}.
	 */
	public int size() {
		return this.cases.size();
	}

	/**
	 * @param vars receives the bindings
	 */
	public Expression next(VarsEntry vars) {
		Case current = this.cases.get(this.next++);
		if (current.covers.isEmpty()) {
			return new LiteralExpression(BasicType.OBJECT, null);
		}
		if (current.covers.size() > 1) {
			return new CaseLabels.Several(current.covers.stream().map(cover -> cover instanceof Everything everything
				? new CaseLabels.GuardedPattern(Pattern.Binding.unnamed(everything.type), null) : this.constant((Constant) cover)).toList());
		}
		Cover cover = current.covers.get(0);
		if (cover instanceof Constant constant) {
			return this.constant(constant);
		}
		// a guard can only read locals that are effectively final, its bindings too
		FinalType bindingsFinal = current.guarded ? FinalType.IMPLICIT_FINAL : FinalType.NOT_FINAL;
		List<Var> bindings = new ArrayList<>();
		Pattern pattern = this.pattern(cover, true, !current.guarded, vars, bindingsFinal, bindings);
		bindings.forEach(binding -> vars.create(binding, true));
		Expression guard = null;
		while (current.guarded && guard == null) {
			guard = this.expressions.createGuard(vars, bindings, cover instanceof Components);
		}
		return new CaseLabels.GuardedPattern(pattern, guard);
	}

	private Expression constant(Constant constant) {
		return new StaticFieldAccessExpression(constant.type, constant.name, constant.type);
	}

	private Pattern pattern(Cover cover, boolean topLevel, boolean canBeUnnamed, VarsEntry names, FinalType bindingsFinal, List<Var> bindings) {
		if (cover instanceof Components components) {
			return new Pattern.Deconstruction(components.type, this.expressions.chooseInferred(components.type),
				components.components.stream().map(component -> this.pattern(component, false, canBeUnnamed, names, bindingsFinal, bindings)).toList());
		}
		Type type = ((Everything) cover).type;
		if (canBeUnnamed && this.selector.maybe(Feature.UNNAMED)) {
			return topLevel ? Pattern.Binding.unnamed(type) : this.random.nextInt(3) == 0 ? Pattern.Binding.unnamed(type) : new Pattern.Unnamed();
		}
		Var var = new Var(names.nextName(), type, this.expressions.chooseFinal(bindingsFinal));
		bindings.add(var);
		return new Pattern.Binding(var, false);
	}
}
