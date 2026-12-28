package org.vineflower.javacodegen.creating;

import org.vineflower.javacodegen.ExpressionCreator;
import org.vineflower.javacodegen.FeatureSelector;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.CaseLabels;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.expression.NewExpression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

public class PatternSwitchContext implements SwitchContext {
	private static List<Type> POSSIBLE = List.of(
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


	private final List<Type> usedTypes = new ArrayList<>();
	private final FeatureSelector selector;
	// every branch needs a type of its own, so only the types beyond those can go to extra patterns
	private int branches;
	private int extraPatterns;

	public PatternSwitchContext(FeatureSelector selector) {
		this.selector = selector;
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
		this.branches = Math.min(rawIn, POSSIBLE.size());
		return this.branches;
	}

	@Override
	public Expression createDefault() {
		return new NewExpression(BasicType.OBJECT, List.of());
	}

	@Override
	public Expression makeCaseLiteral(ExpressionCreator expressionCreator) {
		Type type = POSSIBLE.get(expressionCreator.getRandom().nextInt(POSSIBLE.size()));
		while (this.usedTypes.contains(type)) {
			type = POSSIBLE.get(expressionCreator.getRandom().nextInt(POSSIBLE.size()));
		}
		boolean afterPattern = this.usedTypes.stream().anyMatch(t -> t != Type.NULL);
		if (type == Type.NULL && afterPattern && !this.selector.maybe(Feature.SWITCH_NULL_AFTER_PATTERN)) {
			List<Type> others = POSSIBLE.stream().filter(t -> t != Type.NULL && !this.usedTypes.contains(t)).toList();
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

		int spare = POSSIBLE.size() - this.branches - this.extraPatterns;
		List<Type> free = POSSIBLE.stream().filter(t -> t != Type.NULL && !this.usedTypes.contains(t)).toList();
		if (spare > 0 && !free.isEmpty() && this.selector.canChoose(Feature.UNNAMED) && this.selector.maybe(Feature.SWITCH_MULTI_PATTERN)) {
			List<CaseLabels.TypePattern> patterns = new ArrayList<>();
			patterns.add(new CaseLabels.TypePattern(new Var(Var.UNNAMED, type, FinalType.NOT_FINAL), null));
			int extra = Math.min(1 + expressionCreator.getRandom().nextInt(2), Math.min(spare, free.size()));
			List<Type> pool = new ArrayList<>(free);
			for (int i = 0; i < extra; i++) {
				Type other = pool.remove(expressionCreator.getRandom().nextInt(pool.size()));
				this.usedTypes.add(other);
				patterns.add(new CaseLabels.TypePattern(new Var(Var.UNNAMED, other, FinalType.NOT_FINAL), null));
			}
			this.extraPatterns += extra;
			return new CaseLabels.Patterns(patterns);
		}

		boolean unnamed = this.selector.maybe(Feature.UNNAMED);
		boolean guarded = !unnamed && this.selector.maybe(Feature.SWITCH_GUARD);
		// a guard can only read locals that are effectively final, its binding too
		Var var = new Var(unnamed ? Var.UNNAMED : localInVars.nextName(), type, guarded ? FinalType.IMPLICIT_FINAL : FinalType.NOT_FINAL);
		if (!unnamed) {
			localInVars.create(var, true);
		}

		Expression guard = null;
		if (guarded) {
			// whether the other locals will stay effectively final isn't known yet, so the guard only reads its binding and fields
			VarsEntry guardVars = new VarsEntry();
			localInVars.vars.keySet().stream().filter(Var::isField).forEach(field -> guardVars.create(field, true));
			guardVars.create(var, true);
			guardVars.freeze();
			// a guard that is the constant false doesn't compile
			try (var ignored = this.selector.enter(Frame.GUARD)) {
				guard = expressionCreator.buildLoopCondition(guardVars);
			}
		}
		return new CaseLabels.TypePattern(var, guard);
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
		return t -> t == BasicType.OBJECT;
	}
}
