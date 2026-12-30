package org.vineflower.javacodegen.creating;

import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.Context;
import org.vineflower.javacodegen.Creator;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.statement.IfStatement;
import org.vineflower.javacodegen.statement.SimpleSingleNoFallThroughStatement;
import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.List;
import java.util.random.RandomGenerator;

import static org.vineflower.javacodegen.Creator.applyScopesToBreakOut;
import static org.vineflower.javacodegen.Creator.mergeBreakOuts;

public class IfCreator {

	public static IfStatement createIfStatement(
		Creator creator,
		RandomGenerator rng,
		boolean completesNormally,
		Context context,
		Creator.Params params,
		VarsEntry inVars
	) {
		if (completesNormally && rng.nextInt(params.size() < 5 ? 2 : 3) == 0) {
			return createSimpleIf(creator, rng, context, params, inVars);
		} else if (!completesNormally || rng.nextInt(3) == 0) {
			return createIfElse(creator, rng, context, params, inVars, false, completesNormally);
		} else {
			return createIfElse(creator, rng, context, params, inVars, true, rng.nextInt(3) != 0);
		}
	}

	public static IfStatement createSimpleIf(
		Creator creator,
		RandomGenerator rng,
		Context context,
		Creator.Params params,
		VarsEntry inVars
	) {
		var condition = context.expressionCreator.buildCondition(inVars);
		var ifBlock = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, context.expressionCreator.withBindings(inVars, true, condition), Frame.IF);

		return createIf(
			context,
			inVars,
			condition,
			ifBlock,
			null,
			ifBlock.breakOuts()
		);
	}

	public static IfStatement createIfElse(
		Creator creator,
		RandomGenerator rng,
		Context context,
		Creator.Params params,
		VarsEntry inVars,
		boolean ifCompletes,
		boolean elseCompletes
	) {
		var condition = context.expressionCreator.buildCondition(inVars);

		var ifBlock = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, context.expressionCreator.withBindings(inVars, true, condition), ifCompletes, Frame.IF);
		context.applyBreakOuts(ifBlock.breakOuts());

		var elseBlock = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, context.expressionCreator.withBindings(inVars, false, condition), elseCompletes, Frame.ELSE);

		var breakOuts = mergeBreakOuts(ifBlock.breakOuts(), elseBlock.breakOuts());

		return createIf(
			context,
			inVars,
			condition,
			ifBlock,
			elseBlock,
			breakOuts
		);
	}


	public static IfStatement createIf(
		Context context,
		VarsEntry scopeVars,
		Expression condition,
		Statement ifTrue,
		Statement ifFalse,
		List<? extends SimpleSingleNoFallThroughStatement> breakOuts) {
		return new IfStatement(
			condition,
			ifTrue,
			ifFalse,
			ifFalse != null ?
				VarsEntry.applyScopeTo(scopeVars, VarsEntry.merge(
					ifTrue.varsEntry(),
					ifFalse.varsEntry()
				)) :
				!ifTrue.completesNormally() ?
					context.expressionCreator.withBindings(scopeVars, false, condition) :
					VarsEntry.merge(
						VarsEntry.applyScopeTo(scopeVars,
							ifTrue.varsEntry()
						), scopeVars),
			applyScopesToBreakOut(scopeVars, breakOuts)
		);
	}
}
