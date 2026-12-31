package org.vineflower.javacodegen.creating;

import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.Context;
import org.vineflower.javacodegen.Creator;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.statement.ForStatement;
import org.vineflower.javacodegen.statement.SimpleSingleNoFallThroughStatement;
import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.statement.VarDefStatement;
import org.vineflower.javacodegen.statement.Scope;
import org.vineflower.javacodegen.types.IterableType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

import static org.vineflower.javacodegen.Creator.applyScopesToBreakOut;
import static org.vineflower.javacodegen.Creator.mergeBreakOutVars;

public class ForCreator {
	public static ForStatement createForStatement(Creator creator, RandomGenerator rng, boolean completesNormally, Context context, Creator.Params params, VarsEntry inVars) {
		// TODO: weirder for loops (i.e. init, cond, incr not using the same var)

		if (completesNormally) {
			if (rng.nextInt(5) == 0) {
				return ForCreator.createInfiniteForWithBreaks(creator, rng, context, params, inVars);
			} else {
				return ForCreator.createFiniteFor(creator, rng, context, params, inVars);
			}
		} else {
			return ForCreator.createInfiniteForWithoutBreaks(creator, rng, context, params, inVars);
		}
	}

	public static ForStatement createInfiniteForWithBreaks(Creator creator, RandomGenerator rng, Context context, Creator.Params params, VarsEntry inVars) {
		// infinite for with breaks
		context.catchesUnlabeledBreaks().mustBreak().canContinue();

		Type outerType = context.typeCreator.createNumericalType();
		VarsEntry vars = new VarsEntry(inVars);
		Var var = new Var(vars.nextName(), outerType, FinalType.NOT_FINAL);
		vars.create(var, true);
		vars.freeze();

		Expression update = context.expressionCreator.buildLoopUpdate(var);
		var body = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, vars, Frame.FOR);

		List<? extends SimpleSingleNoFallThroughStatement>[] breakOuts = context.splitBreakOuts(
			rng, body.breakOuts(), true, true, true);

		return ForCreator.createFor(
			inVars,
			creator.declare(var, inVars),
			null,
			body,
			update,
			breakOuts[1],
			breakOuts[2],
			breakOuts[0]
		);
	}


	public static ForStatement createFiniteFor(Creator creator, RandomGenerator rng, Context context, Creator.Params params, VarsEntry inVars) {
		// normal for
		context.catchesUnlabeledBreaks().canBreak().canContinue();

		if (context.selector.canChoose(Feature.GENERIC) && context.selector.maybe(Feature.FOR_ITERATOR)) {
			return ForCreator.createIteratorFor(creator, rng, context, params, inVars);
		}

		Type outerType = context.typeCreator.createNumericalType();
		VarsEntry vars = new VarsEntry(inVars);
		Var var = new Var(vars.nextName(), outerType, FinalType.NOT_FINAL);
		vars.create(var, true);
		vars.freeze();

		Expression update = context.expressionCreator.buildLoopUpdate(var);
		var body = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, vars, Frame.FOR);

		List<? extends SimpleSingleNoFallThroughStatement>[] breakOuts = context.splitBreakOuts(
			rng, body.breakOuts(), false, true, true);

		return ForCreator.createFor(
			inVars,
			creator.declare(var, inVars),
			context.expressionCreator.buildCondition(var),
			body,
			update,
			breakOuts[1],
			breakOuts[2],
			breakOuts[0]
		);
	}

	private static ForStatement createIteratorFor(Creator creator, RandomGenerator rng, Context context, Creator.Params params, VarsEntry inVars) {
		Type elementType = context.typeCreator.createValueTypeArgument();
		VarsEntry vars = new VarsEntry(inVars);
		// not assigned, so the loop ends
		Var iterator = new Var(vars.nextName(), IterableType.iterator(elementType), context.expressionCreator.chooseFinal(FinalType.IMPLICIT_FINAL));
		vars.create(iterator, true);
		vars.freeze();

		// the step to the next element is the update of the loop, or else what its body starts with
		boolean inUpdate = rng.nextInt(4) == 0;
		VarsEntry bodyVars = new VarsEntry(vars);
		PrimitiveTypes primitive = PrimitiveTypes.unboxed(elementType);
		Var element = new Var(vars.nextName(), primitive != null && rng.nextBoolean() ? primitive : elementType, context.expressionCreator.chooseFinal(FinalType.NOT_FINAL));
		if (!inUpdate) {
			bodyVars.create(element, true);
		}
		Statement body = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, bodyVars.freeze(), Frame.FOR);
		if (!inUpdate) {
			List<Statement> statements = new ArrayList<>();
			statements.add(new VarDefStatement(element.type(), List.of(new VarDefStatement.VarDeclaration(element, 0, context.expressionCreator.createNext(iterator), false)), bodyVars));
			statements.addAll(body instanceof Scope scope ? scope.statements() : List.of(body));
			body = new Scope(statements, VarsEntry.applyScopeTo(vars, body.varsEntry()), applyScopesToBreakOut(vars, body.breakOuts()));
		}

		List<? extends SimpleSingleNoFallThroughStatement>[] breakOuts = context.splitBreakOuts(
			rng, body.breakOuts(), false, true, true);

		return ForCreator.createFor(
			inVars,
			creator.declare(iterator, inVars),
			context.expressionCreator.createHasNext(iterator),
			body,
			inUpdate ? context.expressionCreator.createNext(iterator) : null,
			breakOuts[1],
			breakOuts[2],
			breakOuts[0]
		);
	}

	public static ForStatement createInfiniteForWithoutBreaks(Creator creator, RandomGenerator rng, Context context, Creator.Params params, VarsEntry inVars) {
		// infinite for without breaks
		context.catchesUnlabeledBreaks().canContinue();
		int breakCache = context.disableBreakGenerationForLabels();

		Type outerType = context.typeCreator.createNumericalType();
		VarsEntry vars = new VarsEntry(inVars);
		Var var = new Var(vars.nextName(), outerType, FinalType.NOT_FINAL);
		vars.create(var, true);
		vars.freeze();

		Expression update = context.expressionCreator.buildLoopUpdate(var);
		var body = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, vars, Frame.FOR);

		List<? extends SimpleSingleNoFallThroughStatement>[] breakOuts = context.splitBreakOuts(
			rng, body.breakOuts(), false, false, true);

		context.restoreBreakGeneration(breakCache);

		return ForCreator.createFor(
			inVars,
			creator.declare(var, inVars),
			null,
			body,
			update,
			breakOuts[1],
			breakOuts[2],
			breakOuts[0]
		);
	}
	public static ForStatement createFor(
		VarsEntry scopeVars,
		VarDefStatement.VarDeclaration varDec,
		Expression condition,
		Statement body,
		Expression incr,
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
			);
		}

		return new ForStatement(
			varDec,
			condition,
			incr,
			body,
			breaks,
			continues,
			outVars,
			applyScopesToBreakOut(scopeVars, breakOuts)
		);
	}

}
