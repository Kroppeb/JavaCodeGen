package org.vineflower.javacodegen.creating;

import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.Context;
import org.vineflower.javacodegen.Creator;
import org.vineflower.javacodegen.ExpressionCreator;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.expression.ArrayCreationExpression;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.types.ListType;
import org.vineflower.javacodegen.types.MapType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.statement.*;
import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;
import org.vineflower.javacodegen.statement.ForEachStatement;
import org.vineflower.javacodegen.statement.SimpleSingleNoFallThroughStatement;
import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.statement.VarDefStatement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

import static org.vineflower.javacodegen.Creator.applyScopesToBreakOut;
import static org.vineflower.javacodegen.Creator.mergeBreakOutVars;

public final class ForEachCreator {
	public static ForEachStatement createForEachStatement(Creator creator, RandomGenerator rng, Context context, Creator.Params params, VarsEntry inVars) {
		context.catchesUnlabeledBreaks().canBreak().canContinue();

		List<Var> arrayTypes = inVars != null ? inVars.vars.entrySet().stream()
			.filter(v -> v.getKey().type() instanceof ArrayType && v.getValue().isDefiniteAssigned())
			.map(Map.Entry::getKey).toList() : List.of();

		VarsEntry vars = new VarsEntry(inVars);
		Expression collection;
		Type base;
		Type elementType;

		List<Var> lists = ExpressionCreator.readable(inVars, ListType.class::isInstance);
		List<Type> iterated = new ArrayList<>();
		Expression iterable = context.selector.maybe(Feature.FOREACH_ITERABLE) ? context.expressionCreator.createIterable(vars, iterated) : null;
		boolean hasMap = !ExpressionCreator.readable(inVars, MapType.class::isInstance).isEmpty() || rng.nextInt(6) == 0;
		if (iterable == null && hasMap && context.selector.canChoose(Feature.GENERIC) && context.selector.canChoose(Feature.MAP) && context.selector.maybe(Feature.FOREACH_MAP)) {
			iterable = context.expressionCreator.createMapView(vars, iterated);
		}
		if (iterable != null) {
			collection = iterable;
			elementType = iterated.get(0);
			PrimitiveTypes primitive = PrimitiveTypes.unboxed(elementType);
			base = primitive != null && rng.nextBoolean() ? primitive : elementType;
		} else if (context.selector.canChoose(Feature.GENERIC) && context.selector.maybe(Feature.FOREACH_LIST)) {
			ListType list;
			if (lists.isEmpty() || rng.nextInt(4) == 0) {
				list = context.typeCreator.createListType();
				collection = context.expressionCreator.createListToIterate(list, vars);
			} else {
				Var var = lists.get(rng.nextInt(lists.size()));
				list = (ListType) var.type();
				collection = context.expressionCreator.read(var);
			}
			PrimitiveTypes primitive = PrimitiveTypes.unboxed(list.readType());
			elementType = ((ListType) collection.type()).readType();
			base = primitive != null && rng.nextBoolean() ? primitive : list.readType();
		} else if (arrayTypes.isEmpty() || rng.nextInt(10) == 0) {
			final ArrayType arrayType = context.typeCreator.createArrayType();
			collection = new ArrayCreationExpression(arrayType, new LiteralExpression(PrimitiveTypes.INT, rng.nextInt(4)));
			base = elementType = arrayType.componentType();
		} else {
			final Var var = arrayTypes.get(rng.nextInt(arrayTypes.size()));
			collection = context.expressionCreator.read(var);
			base = elementType = ((ArrayType) var.type()).componentType();
		}

		boolean unnamed = context.selector.maybe(Feature.UNNAMED);
		final Var var = new Var(unnamed ? Var.UNNAMED : vars.nextName(), base, unnamed ? FinalType.NOT_FINAL : creator.chooseFinal());
		if (!unnamed) {
			vars.create(var, true);
		}
		vars.freeze();
		boolean inferred = base.equals(elementType) && context.selector.maybe(Feature.VAR);

		var body = CreateUtils.createMaybeScopeRestoring(creator, rng, context, params, vars, Frame.FOREACH);

		List<? extends SimpleSingleNoFallThroughStatement>[] breakOuts = context.splitBreakOuts(
			rng, body.breakOuts(), false, true, true);

		return ForEachCreator.createForEach(
			inVars,
			collection,
			new VarDefStatement.VarDeclaration(var, 0, null, inferred),
			body,
			breakOuts[1],
			breakOuts[2],
			breakOuts[0]
		);
	}

	public static ForEachStatement createForEach(
		VarsEntry scopeVars,
		Expression collection,
		VarDefStatement.VarDeclaration varDecl,
		Statement body,
		List<? extends SimpleSingleNoFallThroughStatement> breaks,
		List<? extends SimpleSingleNoFallThroughStatement> continues,
		List<? extends SimpleSingleNoFallThroughStatement> breakOuts) {
		return new ForEachStatement(
			varDecl,
			collection,
			body,
			breaks,
			continues,
			VarsEntry.merge(
				VarsEntry.applyScopeTo(scopeVars, VarsEntry.merge(mergeBreakOutVars(breaks), body.varsEntry())),
				scopeVars),
			applyScopesToBreakOut(scopeVars, breakOuts)
		);
	}
}
