package org.vineflower.javacodegen.creating;

import org.vineflower.javacodegen.ExpressionCreator;
import org.vineflower.javacodegen.FeatureSelector;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.CaseLabels;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.expression.NewExpression;
import org.vineflower.javacodegen.expression.Pattern;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

public class PatternSwitchContext implements SwitchContext {
	private static final List<Type> BASIC = List.of(
		PrimitiveTypes.BOOLEAN.box(),
		PrimitiveTypes.BYTE.box(),
		PrimitiveTypes.CHAR.box(),
		PrimitiveTypes.SHORT.box(),
		PrimitiveTypes.INT.box(),
		PrimitiveTypes.LONG.box(),
		PrimitiveTypes.FLOAT.box(),
		PrimitiveTypes.DOUBLE.box(),
		Type.NULL
		// TODO: more types, array types generated on demand
	);

	private final List<Type> possible;
	private final List<Type> usedTypes = new ArrayList<>();
	private final FeatureSelector selector;
	// every branch needs a type of its own, so only the types beyond those can go to extra patterns
	private int branches;
	private int extraPatterns;

	/**
	 * @param declared the types of the class that can be matched too; an Object can't be tested for being a Record1<Integer>
	 */
	public PatternSwitchContext(FeatureSelector selector, List<Type> declared) {
		this.selector = selector;
		this.possible = new ArrayList<>(declared);
		this.possible.addAll(BASIC);
	}

	private VarsEntry localInVars;

	@Override
	public Type getType(boolean isDefault) {
		return BasicType.OBJECT;
	}

	@Override
	public void setVar(Var var) {

	}

	@Override
	public int modifyCaseAmt(int rawIn) {
		return 1;
	}

	@Override
	public int modifyBranchAmt(int rawIn) {
		this.branches = Math.min(rawIn, this.possible.size());
		return this.branches;
	}

	@Override
	public Expression createDefault() {
		return new NewExpression(BasicType.OBJECT, List.of());
	}

	@Override
	public Expression makeCaseLiteral(ExpressionCreator expressionCreator) {
		Type type = this.possible.get(expressionCreator.getRandom().nextInt(this.possible.size()));
		while (this.usedTypes.contains(type)) {
			type = this.possible.get(expressionCreator.getRandom().nextInt(this.possible.size()));
		}
		boolean afterPattern = this.usedTypes.stream().anyMatch(t -> t != Type.NULL);
		if (type == Type.NULL && afterPattern && !this.selector.maybe(Feature.SWITCH_NULL_AFTER_PATTERN)) {
			List<Type> others = this.possible.stream().filter(t -> t != Type.NULL && !this.usedTypes.contains(t)).toList();
			if (others.isEmpty()) {
				this.selector.force(Feature.SWITCH_NULL_AFTER_PATTERN);
			} else {
				type = others.get(expressionCreator.getRandom().nextInt(others.size()));
			}
		}

		this.usedTypes.add(type);

		if (type == Type.NULL) {
			return new LiteralExpression(BasicType.OBJECT, null);
		}

		int spare = this.possible.size() - this.branches - this.extraPatterns;
		List<Type> free = this.possible.stream().filter(t -> t != Type.NULL && !this.usedTypes.contains(t)).toList();
		if (spare > 0 && !free.isEmpty() && this.selector.canChoose(Feature.UNNAMED) && this.selector.maybe(Feature.SWITCH_MULTI_PATTERN)) {
			List<Expression> patterns = new ArrayList<>();
			patterns.add(new CaseLabels.GuardedPattern(Pattern.Binding.unnamed(type), null));
			int extra = Math.min(1 + expressionCreator.getRandom().nextInt(2), Math.min(spare, free.size()));
			List<Type> pool = new ArrayList<>(free);
			for (int i = 0; i < extra; i++) {
				Type other = pool.remove(expressionCreator.getRandom().nextInt(pool.size()));
				this.usedTypes.add(other);
				patterns.add(new CaseLabels.GuardedPattern(Pattern.Binding.unnamed(other), null));
			}
			this.extraPatterns += extra;
			return new CaseLabels.Several(patterns);
		}

		boolean deconstructed = type instanceof RecordType && expressionCreator.canSwitchOnRecordPatterns() && this.selector.maybe(Feature.RECORD_PATTERN);
		boolean unnamed = !deconstructed && this.selector.maybe(Feature.UNNAMED);
		boolean guarded = !unnamed && this.selector.maybe(Feature.SWITCH_GUARD);
		// a guard can only read locals that are effectively final, its bindings too
		FinalType bindingsFinal = guarded ? FinalType.IMPLICIT_FINAL : FinalType.NOT_FINAL;
		Pattern pattern;
		List<Var> bindings = new ArrayList<>();
		if (deconstructed) {
			pattern = expressionCreator.createRecordPattern((RecordType) type, localInVars, bindingsFinal, bindings);
		} else if (unnamed) {
			pattern = Pattern.Binding.unnamed(type);
		} else {
			Var var = new Var(localInVars.nextName(), type, expressionCreator.chooseFinal(bindingsFinal));
			bindings.add(var);
			pattern = new Pattern.Binding(var, false);
		}
		bindings.forEach(var -> localInVars.create(var, true));

		Expression guard = guarded ? expressionCreator.createGuard(localInVars, bindings, deconstructed) : null;
		return new CaseLabels.GuardedPattern(pattern, guard);
	}

	@Override
	public VarsEntry mapInvars(VarsEntry scopeInVars) {
		return localInVars = new VarsEntry(scopeInVars);
	}

	@Override
	public boolean shouldCaseCompleteNormally(Random random) {
		return false;
	}

	// Return switch pattern matching needs to cover all values, and as we can't analyze individual cases for returns yet we will simply always include a default branch
	@Override
	public boolean modifyIncludesDefault(boolean includeDefault) {
		return true;
	}

	@Override
	public int changeDefaultPosition(int defaultPosition) {
		return 1; // default is always last for patterns, otherwise we may end up with dominance issues.
	}

	@Override
	public Predicate<Type> buildFilter() {
		return ExpressionCreator::canBeAnything;
	}
}
