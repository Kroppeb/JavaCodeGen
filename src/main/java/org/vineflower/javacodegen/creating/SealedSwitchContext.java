package org.vineflower.javacodegen.creating;

import org.vineflower.javacodegen.ExpressionCreator;
import org.vineflower.javacodegen.FeatureSelector;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.types.SealedType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.Random;
import java.util.function.Predicate;

/**
 * A switch over a sealed interface, mostly without {@code default}.
 */
public class SealedSwitchContext implements SwitchContext {
	private final ExpressionCreator expressionCreator;
	private final SealedType type;
	private final SealedCases cases;
	private VarsEntry localInVars;

	public SealedSwitchContext(SealedType type, FeatureSelector selector, ExpressionCreator expressionCreator) {
		this.expressionCreator = expressionCreator;
		this.type = type;
		this.cases = new SealedCases(type, expressionCreator.getRandom().nextInt(4) == 0, expressionCreator.canSwitchOnRecordPatterns(), true, selector, expressionCreator);
	}

	@Override
	public Type getType(boolean isDefault) {
		return this.type;
	}

	@Override
	public void setVar(Var var) {
	}

	@Override
	public Expression createDefault() {
		return this.expressionCreator.createSelector(this.type, new VarsEntry().freeze(), 1);
	}

	@Override
	public int modifyCaseAmt(int rawIn) {
		return 1;
	}

	@Override
	public int modifyBranchAmt(int rawIn) {
		return this.cases.size() + (this.cases.hasDefault() ? 1 : 0);
	}

	@Override
	public VarsEntry mapInvars(VarsEntry scopeInVars) {
		return this.localInVars = new VarsEntry(scopeInVars);
	}

	@Override
	public Expression makeCaseLiteral(ExpressionCreator expressionCreator) {
		return this.cases.next(this.localInVars);
	}

	@Override
	public boolean shouldCaseCompleteNormally(Random random) {
		return false;
	}

	// for definite assignment and reachability, cases that match everything count as a default
	@Override
	public boolean modifyIncludesDefault(boolean includeDefault) {
		return true;
	}

	@Override
	public int changeDefaultPosition(int defaultPosition) {
		// the last branch, or none
		return this.cases.hasDefault() ? 1 : -1;
	}

	@Override
	public Predicate<Type> buildFilter() {
		return this.type::equals;
	}
}
