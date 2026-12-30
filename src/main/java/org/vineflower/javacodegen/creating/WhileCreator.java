package org.vineflower.javacodegen.creating;

import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.Context;
import org.vineflower.javacodegen.Creator;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.statement.*;
import org.vineflower.javacodegen.vars.VarsEntry;
import org.vineflower.javacodegen.statement.SimpleSingleNoFallThroughStatement;
import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.statement.WhileStatement;

import java.util.List;
import java.util.random.RandomGenerator;

import static org.vineflower.javacodegen.Creator.applyScopesToBreakOut;
import static org.vineflower.javacodegen.Creator.mergeBreakOutVars;

public class WhileCreator {
	public static WhileStatement createWhileStatement(Creator creator, RandomGenerator rng, boolean doWhile, boolean completesNormally, Context context, Creator.Params params, VarsEntry inVars) {
		// TODO: weirder for loops (i.e. init, cond, incr not using the same var)

		if (completesNormally) {
			if (rng.nextInt(5) == 0 && params.createInfiniteLoops()) {
				return WhileCreator.createInfiniteWhileWithBreaks(creator, rng, doWhile, context, params, inVars);
			} else if (doWhile) {
				return WhileCreator.createFiniteDoWhile(creator, rng, context, params, inVars);
			} else {
				return WhileCreator.createFiniteWhile(creator, rng, context, params, inVars);
			}
		} else {
			return WhileCreator.createInfiniteWhileWithoutBreaks(creator, rng, doWhile, context, params, inVars);
		}
	}

	public static WhileStatement createInfiniteWhileWithBreaks(
		Creator creator,
		RandomGenerator rng,
		boolean doWhile,
		Context context,
		Creator.Params params,
		VarsEntry inVars) {
		// infinite for with breaks
		context.catchesUnlabeledBreaks().mustBreak().canContinue();

		var body = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, inVars, doWhile ? Frame.DO_WHILE : Frame.WHILE);

		List<? extends SimpleSingleNoFallThroughStatement>[] breakOuts = context.splitBreakOuts(
			rng, body.breakOuts(), true, true, true);

		return createWhile(
			context,
			context.expressionCreator.assignedLocals(),
			doWhile,
			inVars,
			null,
			body,
			breakOuts[1],
			breakOuts[2],
			breakOuts[0]
		);
	}


	public static WhileStatement createFiniteWhile(
		Creator creator,
		RandomGenerator rng,
		Context context,
		Creator.Params params,
		VarsEntry inVars) {
		// normal for
		context.catchesUnlabeledBreaks().canBreak().canContinue();
		int assignedBefore = context.expressionCreator.assignedLocals();


		final Expression condition = context.expressionCreator.buildLoopCondition(inVars);

		var body = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, context.expressionCreator.withBindings(inVars, true, condition), Frame.WHILE);

		List<? extends SimpleSingleNoFallThroughStatement>[] breakOuts = context.splitBreakOuts(
			rng, body.breakOuts(), false, true, true);

		return createWhile(
			context,
			assignedBefore,
			false,
			inVars,
			condition,
			body,
			breakOuts[1],
			breakOuts[2],
			breakOuts[0]
		);
	}

	public static WhileStatement createInfiniteWhileWithoutBreaks(
		Creator creator,
		RandomGenerator rng,
		boolean doWhile,
		Context context,
		Creator.Params params,
		VarsEntry inVars
	) {
		// infinite for without breaks
		context.catchesUnlabeledBreaks().canContinue();

		int breakCache = context.disableBreakGenerationForLabels();

		var body = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, inVars, doWhile ? Frame.DO_WHILE : Frame.WHILE);

		List<? extends SimpleSingleNoFallThroughStatement>[] breakOuts = context.splitBreakOuts(
			rng, body.breakOuts(), false, false, true);

		context.restoreBreakGeneration(breakCache);

		return createWhile(
			context,
			context.expressionCreator.assignedLocals(),
			doWhile,
			inVars,
			null,
			body,
			breakOuts[1],
			breakOuts[2],
			breakOuts[0]
		);
	}

	public static WhileStatement createFiniteDoWhile(
		Creator creator,
		RandomGenerator rng,
		Context context,
		Creator.Params params,
		VarsEntry inVars) {
		context.catchesUnlabeledBreaks().canBreak().canContinue();
		int assignedBefore = context.expressionCreator.assignedLocals();

		// the body has to complete normally, or without a continue the condition is never reached
		var body = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, inVars, true, Frame.DO_WHILE);

		List<? extends SimpleSingleNoFallThroughStatement>[] breakOuts = context.splitBreakOuts(
			rng, body.breakOuts(), false, true, true);

		VarsEntry atCondition = VarsEntry.applyScopeTo(inVars, VarsEntry.merge(body.varsEntry(), mergeBreakOutVars(breakOuts[2]))).freeze();
		Expression condition = context.expressionCreator.buildLoopCondition(atCondition);
		VarsEntry outVars = VarsEntry.applyScopeTo(inVars, VarsEntry.merge(mergeBreakOutVars(breakOuts[1]), atCondition)).freeze();
		return new WhileStatement(
			true,
			condition,
			body,
			breakOuts[1],
			breakOuts[2],
			withBindingsAfter(context, outVars, condition, breakOuts[1], assignedBefore),
			applyScopesToBreakOut(inVars, breakOuts[0])
		);
	}

	/**
	 * Pattern variables are in scope after a loop that only ends when its condition is false.
	 *
	 * @param assignedBefore how many locals were assigned before the loop: when it assigns one that had no value,
	 *                       javac wrongly says that the pattern variables might not have been initialized
	 */
	private static VarsEntry withBindingsAfter(Context context, VarsEntry outVars, Expression condition,
		List<? extends SimpleSingleNoFallThroughStatement> breaks, int assignedBefore) {
		boolean inScope = breaks.isEmpty() && context.expressionCreator.assignedLocals() == assignedBefore;
		return inScope ? context.expressionCreator.withBindings(outVars, false, condition) : outVars;
	}

	private static WhileStatement createWhile(
		Context context,
		int assignedBefore,
		boolean doWhile,
		VarsEntry scopeVars,
		Expression condition,
		Statement body,
		List<? extends SimpleSingleNoFallThroughStatement> breaks,
		List<? extends SimpleSingleNoFallThroughStatement> continues,
		List<? extends SimpleSingleNoFallThroughStatement> breakOuts) {

		VarsEntry outVars;
		if (condition == null) {
			outVars = VarsEntry.applyScopeTo(scopeVars, mergeBreakOutVars(breaks));
		} else {
			outVars = VarsEntry.merge(
				scopeVars,
				VarsEntry.applyScopeTo(scopeVars, VarsEntry.merge(mergeBreakOutVars(breaks), body.varsEntry()))
			).freeze();
			outVars = withBindingsAfter(context, outVars, condition, breaks, assignedBefore);
		}


		return new WhileStatement(
			doWhile,
			condition,
			body,
			breaks,
			continues,
			outVars,
			applyScopesToBreakOut(scopeVars, breakOuts)
		);

	}
}
