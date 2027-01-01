package org.vineflower.javacodegen;

import org.jetbrains.annotations.NotNull;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.config.GeneratorConfig;
import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.creating.*;
import org.vineflower.javacodegen.expression.AssignExpression;
import org.vineflower.javacodegen.expression.BooleanBinaryOperatorExpression;
import org.vineflower.javacodegen.expression.CaseLabels;
import org.vineflower.javacodegen.expression.CompareBinaryOperatorExpression;
import org.vineflower.javacodegen.expression.ConstantValue;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.expression.NewExpression;
import org.vineflower.javacodegen.expression.NewListExpression;
import org.vineflower.javacodegen.expression.StaticMethodInvocationExpression;
import org.vineflower.javacodegen.expression.StaticTypes;
import org.vineflower.javacodegen.expression.SuperExpression;
import org.vineflower.javacodegen.expression.ThisExpression;
import org.vineflower.javacodegen.expression.UnaryOperatorExpression;
import org.vineflower.javacodegen.expression.VariableExpression;
import org.vineflower.javacodegen.naming.NameReuse;
import org.vineflower.javacodegen.statement.*;
import org.vineflower.javacodegen.types.ArrayType;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.EntryType;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.IterableType;
import org.vineflower.javacodegen.types.ListType;
import org.vineflower.javacodegen.types.MapType;
import org.vineflower.javacodegen.types.OptionalType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.SealedType;
import org.vineflower.javacodegen.types.Supertypes;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.*;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class Creator {
	private final Random random;
	private final Members members = new Members();
	private final GeneratorConfig config;
	private final FeatureSelector selector;
	private final TypeCreator typeCreator;
	private final ExpressionCreator expressionCreator;
	// Most statements don't shrink the size of their bodies, so with unlucky weights nesting could go on forever.
	private static final int MAX_STATEMENT_DEPTH = 30;
	private static final int MAX_ENUMS = 2;
	private static final int MAX_ENUM_CONSTANTS = 5;
	private static final int MIN_PERMITTED = 2;
	private static final int MAX_RECORDS = 2;
	private static final int MAX_CLASSES = 3;
	private static final int MAX_INTERFACES = 2;
	private static final int MAX_CLASS_FIELDS = 4;
	private static final int MAX_CLASS_CONSTRUCTORS = 3;
	private static final int MAX_CLASS_METHODS = 3;
	private static final int MAX_RESOURCES = 3;
	private static final int MAX_THROWN = 2;
	private static final int MAX_FIELDS = 6;
	private static final int MAX_METHODS = 3;
	// a call can be in a loop in another method, so big methods would often run out of fuel
	private static final double METHOD_SIZE = 0.5;
	private static final double RECORD_MEMBER_SIZE = 0.15;
	private static final double CLASS_MEMBER_SIZE = 0.2;
	private final String className;
	private int statementDepth = 0;
	// null for the class itself, its records and enums
	private @Nullable NestedClass nested;
	// whether the code being generated has no this, because the member is static or its constructor calls another one first
	private boolean inStatic = false;
	// how many anonymous subclasses are around the innermost record, enum or interface
	private int anonymousOutsideStatic = 0;
	// also in a local class in one
	private boolean inCompactConstructor = false;
	// the innermost class around a local record or enum, whose members hide those of the generated class; nested is null there
	private @Nullable NestedClass around;
	// identifies the code being generated that can't call any generated code from outside itself, or null
	private @Nullable Object isolation;
	// local classes that the code being generated can't extend or create an instance of
	private Set<NestedClass> uncreatable = Set.of();
	// the enum of the constant whose body it is in, also in a local class in that
	private @Nullable EnumMethods constantBodyOf;
	// the methods in that body
	private List<Members.Method> constantMethods = List.of();
	private boolean bodiesStarted = false;
	// of the method being generated, null when it isn't recursive
	private @Nullable Recursion recursion;
	private final CheckedExceptions exceptions = new CheckedExceptions();
	private final EnumCreator enumCreator;
	private final InterfaceCreator interfaces;
	private final LocalTypeCreator localTypes;

	public Creator(String className, GeneratorConfig config, long seed) {
		this.className = className;
		this.random = new Random(seed);
		this.config = config;
		this.selector = new FeatureSelector(config, seed, new Random(this.random.nextLong()));
		this.typeCreator = new TypeCreator(new Random(this.random.nextLong()), this.selector, this.members);
		this.expressionCreator = new ExpressionCreator(new Random(this.random.nextLong()), this.selector, this.typeCreator);
		this.expressionCreator.setCreator(this);
		this.enumCreator = new EnumCreator(new Random(this.random.nextLong()), this.selector, this.typeCreator, this);
		this.interfaces = new InterfaceCreator(new Random(this.random.nextLong()), this.selector, this.members, this.typeCreator, this.expressionCreator, this);
		this.localTypes = new LocalTypeCreator(new Random(this.random.nextLong()), this.selector, this.members, this.typeCreator, this.expressionCreator, this.enumCreator, this.interfaces, this);
	}

	SimpleSingleCompletingStatement createExpressionStatement(VarsEntry vars) {
		assert vars.isFrozen();
		VarsEntry postVars = new VarsEntry(vars);
		return new ExpressionStatement(postVars, this.expressionCreator.createStandaloneExpression(postVars));
	}

	private AssertStatement createAssertStatement(VarsEntry vars) {
		try (var ignored = this.selector.enter(Feature.ASSERT)) {
			Expression condition = this.expressionCreator.buildCondition(vars);
			Expression detail = this.random.nextBoolean() ? this.expressionCreator.createPrintable(vars) : null;
			return new AssertStatement(condition, detail, vars);
		}
	}

	VarDefStatement createVarDefStatement(VarsEntry inVars, int expectedVarCount) {
		var outerType = this.typeCreator.createType();
		var vars = new VarsEntry(inVars);
		FinalType finalType = this.chooseFinal();
		if (this.random.nextInt(5) != 0) {
			// simple single postFinallyVars
			boolean initialized = this.random.nextInt(3) != 0;
			boolean inferred = initialized && this.selector.maybe(Feature.VAR);
			Expression value = initialized ? this.createInitializer(outerType, inVars, inferred) : null;
			if (inferred) {
				VarDefStatement.VarDeclaration declaration = this.inferType(vars.nextName(), value, finalType);
				if (declaration != null) {
					vars.create(declaration.var(), true);
					return new VarDefStatement(declaration.var().type(), List.of(declaration), vars);
				}
			}
			final Var var = withInitializer(vars.nextName(), outerType, finalType, value);
			vars.create(var, value != null);
			vars.freeze();
			return new VarDefStatement(
				outerType,
				List.of(new VarDefStatement.VarDeclaration(var, 0, value, false)),
				vars);
		} else {
			int varCount = this.poisson(expectedVarCount) + 1;

			List<VarDefStatement.VarDeclaration> varDeclarations = new ArrayList<>(varCount);

			for (int i = 0; i < varCount; i++) {
				int depth = this.typeCreator.isReifiable(outerType) && this.random.nextInt(5) == 0 ? this.poisson(3) : 0;
				Type innerType = ArrayType.ofDepth(outerType, depth);
				Expression value = this.random.nextInt(3) == 0 ? null : this.createInitializer(innerType, inVars, false);
				final Var var = withInitializer(vars.nextName(), innerType, finalType, value);
				vars.create(var, value != null);
				varDeclarations.add(new VarDefStatement.VarDeclaration(var, depth, value, false));
			}

			vars.freeze();

			return new VarDefStatement(outerType, varDeclarations, vars);
		}

	}

	/**
	 * A {@code var} with the type of this value, which can be narrower than the one it was generated for.
	 *
	 * @return null when that type isn't known
	 */
	private VarDefStatement.VarDeclaration inferType(String name, Expression value, FinalType finalType) {
		Var var;
		if (value instanceof NewListExpression list && list.explicit()) {
			// its type is ArrayList, so other lists can't be assigned to it
			var = new Var(name, list.type(), FinalType.IMPLICIT_FINAL);
		} else {
			Type type = StaticTypes.ofInitializer(value);
			if (type == null) {
				return null;
			}
			var = withInitializer(name, type, finalType, value);
		}
		return new VarDefStatement.VarDeclaration(var, 0, value, true);
	}

	/**
	 * A variable with an initializer, as {@code var} if that gives it the right type.
	 */
	public VarDefStatement.VarDeclaration declare(Var var, VarsEntry vars) {
		boolean inferred = this.selector.maybe(Feature.VAR);
		Expression value = this.createInitializer(var.type(), vars, inferred);
		return new VarDefStatement.VarDeclaration(var, 0, value, inferred && var.type().equals(StaticTypes.ofInitializer(value)));
	}

	public FinalType chooseFinal() {
		return this.expressionCreator.chooseFinal(FinalType.NOT_FINAL);
	}

	private static Var withInitializer(String name, Type type, FinalType finalType, @Nullable Expression value) {
		boolean constant = finalType == FinalType.FINAL && value != null && isConstant(type, value);
		return new Var(name, type, constant ? FinalType.CONSTANT : finalType).withConstantValue(constant ? ConstantValue.of(type, value) : null);
	}

	/**
	 * Whether reading a final variable with this initializer is a constant expression.
	 */
	static boolean isConstant(Type type, Expression value) {
		return value.isConstant() && ConstantExpressions.canBeConstant(type);
	}

	/**
	 * @param inferred whether it's for a {@code var}, so javac can't infer type arguments from the declaration
	 */
	private Expression createInitializer(Type type, VarsEntry vars, boolean inferred) {
		try (var ignored = this.selector.enter(Frame.VAR_DEF)) {
			return inferred ? this.expressionCreator.createExpression(type, vars) : this.expressionCreator.createAssigned(type, vars);
		}
	}

	SimpleSingleCompletingStatement createSimpleSingleCompletingStatement(VarsEntry vars, boolean allowSingleVarDef) {
		// Var def statements aren't statements in the spec, so they can't be the body of an if or loop.
		Feature kind = allowSingleVarDef
			? this.selector.choose(Feature.EMPTY, Feature.VAR_DEF, Feature.EXPRESSION_STATEMENT, Feature.ASSERT)
			: this.selector.choose(Feature.EMPTY, Feature.EXPRESSION_STATEMENT, Feature.ASSERT);
		return switch (kind) {
			case EMPTY -> new EmptyStatement(vars);
			case VAR_DEF -> this.createVarDefStatement(vars, 3);
			case ASSERT -> this.createAssertStatement(vars);
			default -> this.createExpressionStatement(vars);
		};
	}

	public SimpleSingleNoFallThroughStatement createSimpleSingleNoFallThroughStatement(Context context, VarsEntry vars) {
		return context.createBreak(this.random, vars);
	}

	SingleStatement createSingleStatement(boolean completesNormally, boolean allowSingleVarDef, Context context, VarsEntry vars) {
		assert vars.isFrozen();
		if (completesNormally) {
			return this.createSimpleSingleCompletingStatement(vars, allowSingleVarDef);
		} else {
			return this.createSimpleSingleNoFallThroughStatement(context, vars);
		}
	}

	Statement createStatement(boolean completesNormally, boolean allowSingleVarDef, Context context, Params params, @NotNull VarsEntry vars) {
		assert vars.isFrozen();
		int neededBreaks = context.neededBreaks;

		Statement stat = null;
		boolean single = context.canBeSingle(completesNormally)
			&& (this.statementDepth >= MAX_STATEMENT_DEPTH || this.random.nextDouble() * this.random.nextDouble() * params.size <= .5);
		if (!single && this.statementDepth >= MAX_STATEMENT_DEPTH) {
			throw new GenerationRejected("Statements nested too deep");
		}
		if (!single) {
			Map<Feature, Double> options = new EnumMap<>(Feature.class);
			for (Feature feature : List.of(Feature.LABEL, Feature.IF, Feature.SCOPE, Feature.SYNC, Feature.TRY)) {
				options.put(feature, 1.0);
			}
			if (context.canHaveBreakShadowing()) {
				options.put(Feature.WHILE, 1.0);
				options.put(Feature.DO_WHILE, 1.0);
				options.put(Feature.FOR, 1.0);
				if (this.selector.canChoose(SWITCH_KINDS)) {
					options.put(Feature.SWITCH, 1.0);
				}
				if (completesNormally) {
					// foreach always completes normally
					options.put(Feature.FOREACH, 1.0);
				}
			}

			if (this.selector.canChoose(options.keySet().toArray(Feature[]::new))) {
				Feature kind = this.selector.choose(options);
				this.statementDepth++;
				try {
					stat = this.createStatementOfKind(kind, completesNormally, context, params, vars);
				} finally {
					this.statementDepth--;
				}
			} else if (!context.canBeSingle(completesNormally)) {
				throw new GenerationRejected("No statement allowed inside " + this.selector.frames());
			}
		}
		if (stat == null) {
			stat = this.createSingleStatement(completesNormally, allowSingleVarDef, context, vars);
		}

		assert neededBreaks == 0 || stat.breakOuts().stream().filter(s -> WrappedBreakOutStatement.base(s) instanceof Break && !WrappedBreakOutStatement.isDead(s)).count() >= neededBreaks;
		assert stat.completesNormally() == completesNormally;
		assert context.breakTargets > 0 || stat.breakOuts().stream().noneMatch(s -> WrappedBreakOutStatement.base(s) instanceof Break);
		assert stat.completesNormally() == (stat.varsEntry() != null);
		assert stat.varsEntry() == null || stat.varsEntry().isFrozen();
		assert stat.varsEntry() == null != completesNormally;
		return stat;
	}

	private Statement createStatementOfKind(Feature kind, boolean completesNormally, Context context, Params params, VarsEntry vars) {
		return switch (kind) {
			case LABEL -> LabeledCreator.createLabeledStatement(this, this.random, completesNormally, context, params, vars);
			case IF -> IfCreator.createIfStatement(this, this.random, completesNormally, context, params, vars);
			case WHILE, DO_WHILE -> WhileCreator.createWhileStatement(this, this.random, kind == Feature.DO_WHILE, completesNormally, context, params, vars);
			case FOR -> ForCreator.createForStatement(this, this.random, completesNormally, context, params, vars);
			case SCOPE -> this.createScope(completesNormally, false, context, params, vars);
			case SYNC -> this.createMonitorStatement(completesNormally, context, params, vars);
			case TRY -> this.createTryCatchStatement(completesNormally, context, params, vars);
			case FOREACH -> ForEachCreator.createForEachStatement(this, this.random, context, params, vars);
			case SWITCH -> this.createSwitchStatement(completesNormally, context, params, vars);
			default -> throw new IllegalStateException();
		};
	}

	public static List<? extends SimpleSingleNoFallThroughStatement> mergeBreakOuts(List<? extends SimpleSingleNoFallThroughStatement> as, List<? extends SimpleSingleNoFallThroughStatement> bs) {
		if (as == null) {
			return bs;
		} else if (bs == null) {
			return as;
		} else {
			List<SimpleSingleNoFallThroughStatement> stats = new ArrayList<>(as.size() + bs.size());
			stats.addAll(as);
			stats.addAll(bs);
			return stats;
		}
	}

	public static VarsEntry mergeBreakOutVars(List<? extends SimpleSingleNoFallThroughStatement> breakOut) {
		VarsEntry vars = VarsEntry.never();
		if (breakOut != null) {
			for (SimpleSingleNoFallThroughStatement s : breakOut) {
				vars = VarsEntry.merge(vars, s.breakOutVars());
			}
		}
		return vars;
	}

	public static List<? extends SimpleSingleNoFallThroughStatement> applyScopesToBreakOut(VarsEntry inVars, List<? extends SimpleSingleNoFallThroughStatement> breakOut) {
		return breakOut.stream().map(s -> applyScopeToBreakOut(s, inVars)).toList();
	}

	private static final Feature[] SWITCH_KINDS = {Feature.SWITCH_STRING, Feature.SWITCH_INT, Feature.SWITCH_ENUM, Feature.SWITCH_PATTERN};

	/**
	 * Those of the variables, otherwise any.
	 */
	private List<SealedType> sealedTypes(VarsEntry vars) {
		List<SealedType> out = this.members.isSealedUsable()
			? ExpressionCreator.readable(vars, SealedType.class::isInstance).stream().map(var -> (SealedType) var.type()).toList() : List.of();
		return out.isEmpty() || this.random.nextInt(4) == 0 ? this.typeCreator.createSealedTypes() : out;
	}

	private SwitchContext switchContext(Feature kind, VarsEntry vars) {
		return switch (kind) {
			case SWITCH_STRING -> new StringSwitchContext();
			case SWITCH_INT -> new IntegralSwitchContext(this.selector.canChoose(Feature.BOXED));
			case SWITCH_ENUM -> new EnumSwitchContext(this.expressionCreator, this.typeCreator.createEnumType());
			case SWITCH_PATTERN -> {
				List<SealedType> sealed = this.sealedTypes(vars);
				yield !sealed.isEmpty() && this.random.nextBoolean()
					? new SealedSwitchContext(sealed.get(this.random.nextInt(sealed.size())), this.selector, this.expressionCreator)
					: new PatternSwitchContext(this.selector, this.typeCreator.disjointTypes());
			}
			default -> throw new IllegalStateException();
		};
	}

	private Statement createSwitchStatement(boolean completesNormally, Context context, Params params, VarsEntry inVars) {
		Feature kind = this.selector.choose(SWITCH_KINDS);
		try (var ignored = this.selector.enter(kind)) {
			return this.createSwitchStatement(this.switchContext(kind, inVars), completesNormally, context, params, inVars);
		}
	}

	private Statement createSwitchStatement(SwitchContext switchContext, boolean completesNormally, Context context, Params params, VarsEntry inVars) {
		context.catchesUnlabeledBreaks();
		int breakCache = -1;
		List<Var> foundVars = ExpressionCreator.readable(inVars, switchContext.buildFilter());

		// TODO: move into a creator class

		boolean lastCompletesNormally;
		boolean includeDefault;
		int branchAmt;
		if (completesNormally) {
			context.breakTargets++;
			if (this.random.nextBoolean() && !context.needsBreakOuts()) {
				// allow there to be no branches
				branchAmt = this.poisson(3);
				if (branchAmt == 0 && !this.selector.maybe(Feature.SWITCH_EMPTY)) {
					branchAmt = 1;
				}
				lastCompletesNormally = true;
				includeDefault = false;
			} else {
				branchAmt = this.poisson(3) + 1;
				if (this.random.nextBoolean()) {
					lastCompletesNormally = true;
					includeDefault = this.random.nextBoolean();
				} else { // make sure we have some breaks
					context.neededBreaks++;
					lastCompletesNormally = false;
					includeDefault = true;
				}
			}
		} else {
			breakCache = context.disableBreakGenerationForLabels();
			branchAmt = this.poisson(3) + 1;
			lastCompletesNormally = false;
			includeDefault = true;
		}

		includeDefault = switchContext.modifyIncludesDefault(includeDefault);
		Type type;
		Expression expression;
		if (foundVars.isEmpty()) {
			type = switchContext.getType(true);
			expression = switchContext.createDefault();
		} else {
			Var var = foundVars.get(this.random.nextInt(foundVars.size()));
			switchContext.setVar(var);

			type = switchContext.getType(false);
			expression = this.expressionCreator.read(var);
		}

		// after the selector is chosen: how many labels a switch can have depends on its type
		branchAmt = switchContext.modifyBranchAmt(branchAmt); // TODO: default
		long preCache = context.cache(); // cache the initial context

		params.div(Math.sqrt(branchAmt));

		// not a set: a guard can contain a loop that a continue in it refers to, which has no hash code
		List<Object> labels = new ArrayList<>();

		VarsEntry previousCaseVars = VarsEntry.never();
		List<SwitchStatement.CaseBranch> caseBranches = new ArrayList<>();
		List<SimpleSingleNoFallThroughStatement> allBreakOuts = new ArrayList<>();
		if (includeDefault && branchAmt <= 1 && switchContext.modifyCaseAmt(2) == 1
			&& !this.selector.maybe(Feature.SWITCH_DEFAULT_ONLY)) {
			branchAmt = switchContext.modifyBranchAmt(2);
		}
		int needsDefault = includeDefault ? switchContext.changeDefaultPosition(this.random.nextInt(Math.max(branchAmt, 1)) + 1) : -1;
		if (includeDefault) {
			branchAmt = Math.max(branchAmt, 1);
		}

		for (int i = branchAmt; i > 0; i--) {
			int caseAmt = switchContext.modifyCaseAmt(this.random.nextInt(3) == 0 ? 1 + this.poisson(3) : 1);
			int defaultIdx = this.random.nextInt(caseAmt);
			long cache = context.partial(this.random, i);
			VarsEntry scopeInVars = VarsEntry.merge(inVars, previousCaseVars); // we don't care about variable names (yet)

			List<Expression> caseExprs = new ArrayList<>();

			scopeInVars = switchContext.mapInvars(scopeInVars);

			for (int j = 0; j < caseAmt; j++) {
				if (i == needsDefault && j == defaultIdx) {
					caseExprs.add(CaseLabels.Default.INSTANCE);
					continue;
				}

				// FIXME: this is unbelievably bad
				Expression label;
				do {
					label = this.expressionCreator.maybeConstantLabel(switchContext.makeCaseLiteral(this.expressionCreator), type, inVars);
				} while (labels.contains(ConstantExpressions.labelKey(label)));
				labels.add(ConstantExpressions.labelKey(label));
				caseExprs.add(label);
			}

			boolean shouldCaseCompleteNormally = i == 1 ? lastCompletesNormally : completesNormally && switchContext.shouldCaseCompleteNormally(this.random);

			scopeInVars.freeze();

			List<Statement> statements;
			// a case that completes normally and isn't the last falls through into the next
			boolean fallsThrough = i > 1 && shouldCaseCompleteNormally;
			try (var ignored = this.selector.enter(Frame.SWITCH);
				 var ignored2 = fallsThrough ? this.selector.enter(Frame.FALLTHROUGH) : null) {
				if (this.random.nextBoolean()) {
					// create scope, and unbox it
					// a local class would be in scope in later cases, where what it captures may not have a value
					Scope fakeScope = this.createScope(shouldCaseCompleteNormally, false, false, context, params, scopeInVars);
					statements = new ArrayList<>(fakeScope.statements());
				} else {
					// single statement (maybe a scope), which can be a declaration
					statements = new ArrayList<>(List.of(this.createMaybeScope(shouldCaseCompleteNormally, true, context, params, scopeInVars)));
					this.maybeReadOwnLocals(statements, scopeInVars);
				}
			}
			if (!statements.isEmpty()) {
				previousCaseVars = statements.get(statements.size() - 1).varsEntry();
			}

			caseBranches.add(new SwitchStatement.CaseBranch(caseExprs, statements));

			context.restore(cache);
			for (Statement statement : statements) {
				var subBreakOuts = statement.breakOuts();
				if (subBreakOuts != null) {
					context.applyBreakOuts(subBreakOuts);
					allBreakOuts.addAll(subBreakOuts);
				}
			}
		}

		context.restore(preCache);
		var breakOuts = context.splitBreakOuts(
			this.random, applyScopesToBreakOut(inVars, allBreakOuts),
			completesNormally && !lastCompletesNormally, completesNormally, false);

		if(!completesNormally){
			context.restoreBreakGeneration(breakCache);
		}

		return new SwitchStatement(
			expression,
			caseBranches,
			includeDefault,
			breakOuts[1],
			completesNormally
				? VarsEntry.merge(VarsEntry.merge(inVars, previousCaseVars), mergeBreakOutVars(breakOuts[1]))
				: VarsEntry.never(),
			breakOuts[0]
		);
	}

	private Statement createMonitorStatement(boolean completesNormally, Context context, Params params, VarsEntry vars) {
		Expression lock = this.selector.maybe(Feature.SYNC_VALUE) ? this.expressionCreator.createLock(vars) : null;
		Scope st;
		try (var ignored = this.selector.enter(Frame.SYNC)) {
			st = this.createScope(completesNormally, false, context, params, vars);
		}

		return new MonitorStatement(lock, this.inStatic && !this.expressionCreator.isInAnonymousClass(), st);
	}

	/**
	 * @param uncaught the checked exceptions that the code before it throws, which loses the ones that these catch
	 */
	private List<TryCatchStatement.CatchClause> makeCatches(
		boolean atLeastOneCompletesNormally, Set<Type> uncaught, Context context, Params params, VarsEntry vars) {
		int catchCount = 1;
		while (catchCount < 4 && this.selector.maybe(Feature.CATCH_EXTRA)) {
			catchCount++;
		}
		List<TryCatchStatement.CatchClause> catches = new ArrayList<>(catchCount);
		// no clause catches a subclass of what an earlier one does, so none is unreachable
		CatchTypes catchTypes = new CatchTypes(this.random, this.selector, this.members.classes(), uncaught);

		Params sub = params.div(Math.sqrt(catchCount));

		for (; catchCount > 0; catchCount--) {
			boolean shouldComplete = false;
			if (atLeastOneCompletesNormally) {
				if (this.random.nextInt(catchCount / 2 + 1) == 0) {
					atLeastOneCompletesNormally = this.random.nextBoolean();
					shouldComplete = true;
				}
			}

			final List<Type> types;
			Var var;
			VarsEntry entry = new VarsEntry(vars);
			boolean multi = catchCount > 1 && this.selector.maybe(Feature.CATCH_MULTI);
			boolean unnamed = this.selector.maybe(Feature.UNNAMED);
			String name = unnamed ? Var.UNNAMED : entry.nextName();
			if (catchCount == 1) {
				types = List.of(this.lastCaught(uncaught));
				uncaught.removeIf(type -> Type.isSubtype(type, types.get(0)));
				var = new Var(name, types.get(0), unnamed ? FinalType.NOT_FINAL : this.chooseFinal());
			} else if (multi) {
				types = catchTypes.next(2 + this.random.nextInt(2));
				// a multi-catch parameter is implicitly final
				var = new Var(name, CatchTypes.common(types), FinalType.IMPLICIT_FINAL);
			} else {
				types = catchTypes.next(1);
				var = new Var(name, types.get(0), unnamed ? FinalType.NOT_FINAL : this.chooseFinal());
			}
			if (!unnamed) {
				entry.create(var, true);
			}
			entry.freeze();
			long cache = context.partial(this.random, catchCount);
			Scope catchScope;
			try (var ignored = this.selector.enter(Frame.CATCH)) {
				catchScope = this.createScope(shouldComplete, false, context, sub, entry);
			}
			var clause = new TryCatchStatement.CatchClause(var, types, catchScope);
			catches.add(clause);
			context.restore(cache);
			context.applyBreakOuts(clause.catchStatement().breakOuts());
		}

		return catches;
	}

	/**
	 * @param uncaught the checked exceptions that it has to catch when they can't go any further
	 */
	private Type lastCaught(Set<Type> uncaught) {
		if (this.selector.maybe(Feature.CATCH_THROWABLE)) {
			return BasicType.THROWABLE;
		} else if (uncaught.contains(BasicType.THROWABLE) && !this.exceptions.allows(BasicType.THROWABLE)) {
			this.selector.force(Feature.CATCH_THROWABLE);
			return BasicType.THROWABLE;
		}
		return this.random.nextInt(3) == 0 && this.exceptions.allows(List.copyOf(uncaught)) ? BasicType.RUNTIME_EXCEPTION : BasicType.EXCEPTION;
	}

	/**
	 * @param vars receives the variable, when it declares one
	 */
	private TryCatchStatement.Resource createResource(VarsEntry vars) {
		List<Var> existing = ExpressionCreator.readable(ExpressionCreator.capturable(vars), type -> type == BasicType.SCANNER || this.canClose(type)).stream()
			.filter(var -> !var.isField() || var.finalType().isDeclared()).toList();
		if (!existing.isEmpty() && this.selector.maybe(Feature.TRY_RESOURCE_VARIABLE)) {
			Var var = existing.get(this.random.nextInt(existing.size()));
			// from now on nothing can modify it, like when a lambda reads it
			var.markCaptured();
			this.recordClose(var.type());
			return this.expressionCreator.read(var)::javaLike;
		}
		List<Type> types = new ArrayList<>(List.of(BasicType.SCANNER));
		this.members.classes().stream().map(declaration -> this.typeCreator.withTypeArguments(declaration.type())).filter(this::canClose).forEach(types::add);
		this.members.records().stream().map(this.typeCreator::withTypeArguments).filter(this::canClose).forEach(types::add);
		this.members.enums().stream().filter(this::canClose).forEach(types::add);
		Type type = types.get(this.random.nextInt(types.size()));
		VarDefStatement.VarDeclaration declaration;
		if (type == BasicType.SCANNER) {
			declaration = new VarDefStatement.VarDeclaration(new Var(vars.nextName(), type, FinalType.IMPLICIT_FINAL), 0,
				new NewExpression(BasicType.SCANNER, List.of(this.expressionCreator.createRandomString(3))), this.selector.maybe(Feature.VAR));
		} else {
			declaration = this.declare(new Var(vars.nextName(), type, this.expressionCreator.chooseFinal(FinalType.IMPLICIT_FINAL)), vars.copy().freeze());
		}
		vars.create(declaration.var(), true);
		this.recordClose(type);
		return declaration::declarationJavaLike;
	}

	private boolean canClose(Type type) {
		return !this.isIsolated() && this.closeMethod(type) instanceof Members.Method close && this.exceptions.allows(close.thrown());
	}

	private void recordClose(Type type) {
		if (this.closeMethod(type) instanceof Members.Method close) {
			this.exceptions.record(close.thrown());
		}
	}

	private @Nullable Members.Method closeMethod(Type type) {
		return ClassType.of(type) instanceof ClassType declared ? this.members.declaration(declared).closeMethod(declared) : null;
	}

	private Statement createTryCatchStatement(boolean completesNormally, Context context, Params params, VarsEntry inVars) {
		// a frame for the whole statement, which collects its options
		try (var ignored = this.selector.enter(Feature.TRY)) {
			boolean withFinally = this.selector.maybe(Feature.TRY_FINALLY);
			boolean withResource = this.selector.maybe(Feature.TRY_RESOURCE);
			return this.createTryCatchStatement(withFinally, withResource, completesNormally, context, params, inVars);
		}
	}

	private Statement createTryCatchStatement(boolean withFinally, boolean withResource, boolean completesNormally, Context context, Params params, VarsEntry inVars) {
		// 0 => only catch, 1 => only finally, 2 => both
		int tryCatchFinallyCase = withFinally ? 1 + this.random.nextInt(2) : 0;

		boolean tryComplete = completesNormally;
		boolean catchComplete = completesNormally;
		boolean finallyComplete = completesNormally;
		double paramDiv;
		double contextDiv;
		switch (tryCatchFinallyCase) {
			case 0 -> {
				switch (this.random.nextInt(3)) {
					case 0 -> tryComplete = false;
					case 1 -> catchComplete = false;
				}
				paramDiv = 1.4;
				contextDiv = 2.3;
			}
			case 1 -> {
				switch (this.random.nextInt(3)) {
					case 0 -> tryComplete = true;
					case 1 -> finallyComplete = true;
				}
				paramDiv = 1.4;
				contextDiv = 1.6;
			}
			case 2 -> {
				if (completesNormally) {
					switch (this.random.nextInt(3)) {
						case 0 -> tryComplete = false;
						case 1 -> catchComplete = false;
					}
				} else {
					if (this.random.nextBoolean()) {
						finallyComplete = true;
					} else {
						tryComplete = this.random.nextBoolean();
						catchComplete = this.random.nextBoolean();
					}
				}
				paramDiv = 1.6;
				contextDiv = 2.9;
			}
			default -> throw new IllegalStateException();
		}

		// what the rest throws is lost when the finally block jumps
		boolean finallyDiscards = tryCatchFinallyCase != 0 && !finallyComplete;
		if (finallyDiscards) {
			this.exceptions.enterCaught();
		}
		boolean withCatches = tryCatchFinallyCase != 1;
		if (withCatches) {
			this.exceptions.enterCaught();
		}

		VarsEntry vars = inVars;
		List<TryCatchStatement.Resource> resources = new ArrayList<>();
		if (withResource) {
			do {
				vars = new VarsEntry(vars);
				resources.add(this.createResource(vars));
				vars.freeze();
			} while (resources.size() < MAX_RESOURCES && this.selector.maybe(Feature.TRY_RESOURCE_EXTRA));
		}

		Params sub = params.div(paramDiv);
		long preTryCache = context.partial(this.random, contextDiv);

		Scope tryStat;
		try (var ignored = this.selector.enter(Frame.TRY_BLOCK)) {
			tryStat = this.createScope(tryComplete, false, context, sub, vars.withoutUnassigned());
		}

		context.restore(preTryCache);
		context.applyBreakOuts(tryStat.breakOuts());
		contextDiv -= 1;


		VarsEntry postTryVars = VarsEntry.merge(inVars, tryStat.varsEntry()).freeze();

		List<TryCatchStatement.CatchClause> catchClauses;
		if (!withCatches) {
			catchClauses = List.of();
		} else {
			long preCatch = context.partial(this.random, contextDiv / 2.301); // epsilon for rounding
			Set<Type> uncaught = this.exceptions.exit();
			catchClauses = this.makeCatches(catchComplete, uncaught, context, sub, postTryVars);
			this.exceptions.record(uncaught);
			context.restore(preCatch);
			for (TryCatchStatement.CatchClause catchClause : catchClauses) {
				context.applyBreakOuts(catchClause.catchStatement().breakOuts());
			}
		}
		if (finallyDiscards) {
			this.exceptions.exit();
		}

		Scope finallyStat;
		List<? extends SimpleSingleNoFallThroughStatement> breakOuts;
		VarsEntry postVars;

		if (tryCatchFinallyCase == 0) {
			// no finally, breakouts are from try and catch
			finallyStat = null;
			breakOuts = catchClauses.isEmpty() ? tryStat.breakOuts() : Stream.concat(
				tryStat.breakOuts().stream(),
				catchClauses.stream()
					.map(TryCatchStatement.CatchClause::catchStatement)
					.map(Statement::breakOuts)
					.filter(Objects::nonNull)
					.flatMap(Collection::stream)
			).toList();
			postVars = catchClauses.isEmpty() ? tryStat.varsEntry() : VarsEntry.merge(
				tryStat.varsEntry(),
				catchClauses.stream()
					.map(TryCatchStatement.CatchClause::catchStatement)
					.map(Statement::varsEntry)
					.filter(Objects::nonNull)
					.reduce(VarsEntry::merge).orElse(VarsEntry.never()));
			postVars = VarsEntry.applyScopeTo(inVars, postVars);
		} else {
			VarsEntry mergedTryBreakOutsVars = mergeBreakOutVars(tryStat.breakOuts());
			final List<? extends SimpleSingleNoFallThroughStatement> mergedCatchBreakOuts = catchClauses.stream()
				.map(TryCatchStatement.CatchClause::catchStatement)
				.map(Statement::breakOuts)
				.filter(Objects::nonNull)
				.flatMap(Collection::stream)
				.toList();
			VarsEntry mergedCatchBreakOutVars = mergeBreakOutVars(mergedCatchBreakOuts);
			final VarsEntry postCatchVars = catchClauses.stream()
				.map(TryCatchStatement.CatchClause::catchStatement)
				.map(Statement::varsEntry)
				.filter(Objects::nonNull)
				.reduce(VarsEntry::merge).orElse(VarsEntry.never());
			VarsEntry assigned = VarsEntry.merge(postTryVars, mergedCatchBreakOutVars, mergedTryBreakOutsVars, postCatchVars);
			assigned.closeAssigned();
			VarsEntry preFinally = assigned.withoutUnassigned();
			// catch vars are already gone cause of the merge with try

			if (!finallyComplete) {
				// if finally doesn't complete, all breakouts are from finally only
				context.restore(preTryCache);
			}

			try (var ignored = this.selector.enter(Frame.FINALLY)) {
				finallyStat = this.createScope(finallyComplete, false, context, sub, preFinally);
			}

			if (completesNormally) {
				postVars = VarsEntry.applyScopeTo(inVars, finallyStat.varsEntry());
			} else {
				postVars = VarsEntry.never();
			}

			if (finallyComplete) {
				// finally completes normally, breakouts are from try, catch and finally
				breakOuts = Stream.concat(
					finallyStat.breakOuts().stream(),
					Stream.concat(
							tryStat.breakOuts().stream(),
							mergedCatchBreakOuts.stream()
						)
						.map(stat -> applyFinallyToBreakOut(stat, inVars, preFinally, finallyStat.varsEntry())
						)).toList();
			} else {
				// finally doesn't complete normally, real breakouts are from finally only
				breakOuts = Stream.concat(
					Stream.concat(
							tryStat.breakOuts().stream(),
							mergedCatchBreakOuts.stream()
						)
						.map(WrappedBreakOutStatement::markDead),
					finallyStat.breakOuts().stream()
				).toList();
			}
		}

		final TryCatchStatement tryCatchStatement = new TryCatchStatement(
			tryStat,
			catchClauses,
			finallyStat,
			resources,
			postVars,
			breakOuts
		);

		assert tryCatchStatement.completesNormally() == completesNormally;
		return tryCatchStatement;

	}

	private static WrappedBreakOutStatement applyFinallyToBreakOut(
		SimpleSingleNoFallThroughStatement stat,
		VarsEntry scopeVars,
		VarsEntry preFinallyVars,
		VarsEntry finallyVars) {
		if (stat instanceof WrappedBreakOutStatement wrapped && wrapped.dead()) {
			return wrapped;
		}
		return new WrappedBreakOutStatement(stat, VarsEntry.applyFinallyTo(
			preFinallyVars,
			finallyVars,
			VarsEntry.applyScopeTo(scopeVars, stat.varsEntry())));
	}

	private static WrappedBreakOutStatement applyScopeToBreakOut(
		SimpleSingleNoFallThroughStatement stat,
		VarsEntry scopeVars) {
		if (stat instanceof WrappedBreakOutStatement wrapped && wrapped.dead()) {
			return wrapped;
		}
		// todo: optimize if no wrapping is needed?
		return new WrappedBreakOutStatement(stat, VarsEntry.applyScopeTo(scopeVars, stat.breakOutVars()));
	}

	public Statement createMaybeScope(boolean completesNormally, boolean allowSingleVarDef, Context context, Params params, VarsEntry vars) {
		if (this.random.nextInt(params.size < 3 ? 2 : 4) == 0) {
			return this.createStatement(completesNormally, allowSingleVarDef, context, params, vars);
		} else {
			return this.createScope(completesNormally, false, context, params, vars);
		}
	}

	Scope createScope(boolean completesNormally, boolean root, Context context, Params params, VarsEntry inVars) {
		Members.TypeCounts outer = this.members.typeCounts();
		try {
			return this.createScope(completesNormally, root, true, context, params, inVars);
		} finally {
			this.members.removeTypesSince(outer);
		}
	}

	/**
	 * @param declaresTypes whether it can declare local types, which then exist until the caller removes them
	 */
	private Scope createScope(boolean completesNormally, boolean root, boolean declaresTypes, Context context, Params params, VarsEntry inVars) {
		assert inVars.isFrozen();
		// can't have an empty scope if we are not supposed to complete normally,
		// or if we need to have any breaks
		int targetSize = params.targetSize(this.random) + (completesNormally && !context.needsBreakOuts() ? 0 : 1);
		if (targetSize == 0) {
			return new Scope(List.of(), inVars, List.of());
		}

		int classCount = this.members.classes().size();
		List<Statement> statements = new ArrayList<>();
		VarsEntry vars = inVars;

		Params sub = params.div(Math.sqrt(targetSize));

		boolean stolenBreak = false;
		if (!completesNormally && context.neededBreaks > 0 && this.random.nextBoolean()) {
			context.neededBreaks--;
			stolenBreak = true;
		}

		if (root) {
			Statement subStatement = this.createVarDefStatement(vars, 4 + this.random.nextInt(4));
			statements.add(subStatement);
			vars = subStatement.varsEntry();
		}

		// all but the last statement have to complete normally
		for (int i = targetSize; i > 1; i--) {
			if (declaresTypes) {
				statements.addAll(this.localTypes.maybeDeclare(vars));
			}
			long cache = context.partial(this.random, i);
			Statement statement = this.createStatement(true, true, context, sub, vars);
			statements.add(statement);
			context.restore(cache);
			context.applyBreakOuts(statement.breakOuts());
			vars = statement.varsEntry();

			assert vars.isFrozen();
			assert context.breakTargets > 0 || statement.breakOuts().stream().noneMatch(s -> WrappedBreakOutStatement.base(s) instanceof Break);
		}

		// last statement can be breaking
		{
			if (stolenBreak) {
				// add the needed break back
				context.neededBreaks++;
			}
			if (declaresTypes) {
				statements.addAll(this.localTypes.maybeDeclare(vars));
			}
			VarsEntry before = vars;
			Statement statement = this.createStatement(completesNormally, true, context, sub, vars);
			statements.add(statement);
			vars = statement.varsEntry();
			List<Statement> created = this.localTypes.createUnused(classCount, vars == null ? before : vars);
			statements.addAll(vars == null ? statements.size() - 1 : statements.size(), created);

			assert vars == null || vars.isFrozen();
			assert context.breakTargets > 0 || statement.breakOuts().stream().noneMatch(s -> WrappedBreakOutStatement.base(s) instanceof Break);
		}

		this.maybeReadOwnLocals(statements, inVars);

		return new Scope(
			statements,
			VarsEntry.applyScopeTo(inVars, vars),
			statements.stream()
				.map(Statement::breakOuts)
				.filter(Objects::nonNull)
				.flatMap(List::stream)
				.map(s -> applyScopeToBreakOut(s, inVars))
				.toList()
		);
	}


	/**
	 * Reads the locals the statements declared, if they complete normally or end in a break. A block that ends in
	 * another jump already has code after every store: the jump. javac leaves out a break to the next instruction.
	 */
	private void maybeReadOwnLocals(List<Statement> statements, VarsEntry inVars) {
		if (statements.isEmpty()) {
			return;
		}
		Statement last = statements.get(statements.size() - 1);
		VarsEntry vars = last instanceof Break jump ? jump.breakOutVars() : last.varsEntry();
		if (vars == null) {
			return;
		}
		List<Expression> ownLocals = ExpressionCreator.readable(vars, type -> true).stream()
			.filter(var -> !inVars.vars.containsKey(var))
			.map(this.expressionCreator::read)
			.toList();
		if (!ownLocals.isEmpty() && this.selector.maybe(Feature.READ_LOCALS)) {
			statements.add(last instanceof Break ? statements.size() - 1 : statements.size(),
				new ExpressionStatement(vars, new StaticMethodInvocationExpression(BasicType.OBJECTS, "hash", ownLocals, PrimitiveTypes.INT)));
		}
	}

	/**
	 * A body that jumps can't leave: a lambda or a switch expression case.
	 *
	 * @param returnAllowed whether a return is valid, i.e. the body is that of a lambda
	 * @param returnType    null for {@code return;}
	 */
	public Scope createBody(boolean completesNormally, boolean returnAllowed, Type returnType, double size, VarsEntry vars) {
		Params params = this.params(size);
		Context context = new Context(this.typeCreator, this.expressionCreator, this.selector, params, returnAllowed, returnType);
		Scope scope = this.createScope(completesNormally, false, context, params, vars.withoutUnassigned());
		assert !context.needsBreakOuts();
		assert context.continueTargets == 0;
		assert context.breakTargets == 0;
		return scope;
	}

	public record Params(boolean createLabels, boolean createInfiniteLoops, double size) {
		Params div(double scale) {
			return new Params(this.createLabels, this.createInfiniteLoops, this.size / scale);
		}

		// poisson distribution
		int targetSize(RandomGenerator randomGenerator) {
			return poisson(this.size, randomGenerator);
		}
	}

	private Params params(double size) {
		return new Params(this.config.labels(), this.config.infiniteLoops(), size);
	}

	/**
	 * @param swarm what swarm testing changed for this seed, null when it is off
	 */
	public record GeneratedMethod(Members members, Scope body, String swarm) {
	}

	/**
	 * Generates the body of {@code void test(Random rnd)}, and the members it uses.
	 *
	 * @throws GenerationRejected if the configuration left no valid choice somewhere
	 */
	public GeneratedMethod method() {
		VarsEntry.resetId();
		Params params = this.params(this.config.size());
		Context context = new Context(this.typeCreator, this.expressionCreator, this.selector, params, true, null);

		SealedType sealed = this.selector.maybe(Feature.SEALED) ? new SealedType("Sealed1", List.of(), this.random.nextBoolean()) : null;
		SealedType genericSealed = this.selector.canChoose(Feature.GENERIC) && this.selector.maybe(Feature.SEALED_GENERIC)
			? new SealedType("Sealed2", this.random.nextInt(3) == 0 ? TypeVariable.unbounded("T", "U") : TypeVariable.unbounded("T"), this.random.nextBoolean()) : null;
		while (this.members.enums().size() < MAX_ENUMS && this.selector.maybe(Feature.ENUM)) {
			this.members.add(this.createEnum(genericSealed != null && this.random.nextInt(3) == 0 ? this.fixTypeArguments(genericSealed) : sealed));
		}
		// the arguments of an enum's constants can't use the interface: that has the constants themselves as its values
		this.members.setSealed(sealed, genericSealed);
		while (this.members.records().size() < MAX_RECORDS && this.selector.maybe(Feature.RECORD)) {
			this.members.add(this.createRecord(null));
		}
		if (sealed != null) {
			while (sealed.permitted().size() < MIN_PERMITTED) {
				this.members.add(this.createRecord(sealed));
			}
		}
		if (genericSealed != null) {
			// one of them for any type arguments, so there's always a value
			this.members.add(this.createGenericSealedRecord(genericSealed, false));
			while (genericSealed.permitted().size() < MIN_PERMITTED) {
				this.members.add(this.createGenericSealedRecord(genericSealed, this.random.nextBoolean()));
			}
		}
		this.createRecordBodies();
		if (sealed != null && this.selector.maybe(Feature.SEALED_METHOD)) {
			this.createSealedMethod(sealed, "value");
		}
		if (genericSealed != null && this.selector.maybe(Feature.SEALED_METHOD)) {
			this.createSealedMethod(genericSealed, "genericValue");
		}
		this.declareClasses();
		this.members.classes().forEach(this::maybeMakeAbstract);
		this.members.records().forEach(type -> this.implementInterfaces(type, null));
		this.members.enumMethods().forEach(declaration -> this.implementInterfaces(declaration, null));
		this.members.enumMethods().forEach(declaration -> this.inStaticType(() -> this.enumCreator.declareMethods(declaration)));
		while (this.members.fieldCount() < MAX_FIELDS && this.selector.maybe(Feature.FIELD)) {
			this.members.add(this.createField());
		}

		while (this.members.methodCount() < MAX_METHODS && this.selector.maybe(Feature.METHOD)) {
			this.members.declare(this.declareMethod());
		}
		this.createBodies();

		this.inStatic = false;
		VarsEntry root = this.members.visibleFields(false);
		root.create(new Var(RANDOM_PARAMETER, BasicType.RANDOM, FinalType.IMPLICIT_FINAL), true);
		root.freeze();

		final Scope scope = this.createScope(false, true, context, params, root);
		assert !context.needsBreakOuts();
		assert context.continueTargets == 0;
		assert context.breakTargets == 0;
		assert scope.breakOuts().stream().allMatch(s -> {
			var base = WrappedBreakOutStatement.base(s);
			return base instanceof Return || base instanceof Throw;
		});
		return new GeneratedMethod(this.members, scope, this.selector.swarmDescription());
	}

	/**
	 * @param surroundings for a local record, otherwise null
	 * @return null when it implements none
	 */
	@Nullable NestedClass implementInterfaces(RecordType type, @Nullable NestedClass.Surroundings surroundings) {
		NestedClass out = this.interfaces.implement(type, type.supertypes(), type.typeArguments().stream().map(TypeVariable.class::cast).toList(), false, surroundings);
		if (out != null) {
			this.members.addImplementation(out);
		}
		return out;
	}

	void implementInterfaces(EnumMethods declaration, @Nullable NestedClass.Surroundings surroundings) {
		NestedClass out = this.interfaces.implement(declaration.type(), declaration.type().supertypes(), List.of(), this.selector.canChoose(Feature.ENUM_BODY), surroundings);
		if (out != null) {
			declaration.setImplementation(out);
			this.members.addImplementation(out);
		}
	}

	/**
	 * The nested classes and interfaces, which can use those before them.
	 */
	private void declareClasses() {
		List<Runnable> declarations = new ArrayList<>();
		while (declarations.size() < MAX_INTERFACES && this.selector.maybe(Feature.INTERFACE)) {
			declarations.add(() -> {
				NestedClass outer = this.chooseOuter(true);
				List<NestedClass> out = new ArrayList<>();
				this.inPlace(null, outer, true, List.of(), () -> out.add(this.interfaces.declare(null, outer)));
				this.members.add(out.get(0));
			});
		}
		for (int i = 0; i < MAX_CLASSES && this.selector.maybe(Feature.CLASS); i++) {
			declarations.add(this.random.nextInt(declarations.size() + 1), this::declareMemberClass);
		}
		declarations.forEach(Runnable::run);
	}

	private void declareMemberClass() {
		NestedClass outer = this.chooseOuter(false);
		if (outer == null) {
			this.members.add(this.declareClass(null, null, this.selector.maybe(Feature.CLASS_INNER)));
			return;
		}
		boolean isInner = this.canBeOuter(outer, false) && (!this.canBeOuter(outer, true) || this.selector.maybe(Feature.CLASS_INNER)) && canHaveInner(outer);
		List<NestedClass> out = new ArrayList<>();
		this.inPlace(isInner ? outer : null, outer, !isInner, List.of(), () -> out.add(this.declareClass(null, outer, isInner)));
		NestedClass declaration = out.get(0);
		this.members.add(declaration);
		if (!outer.isInterface() && this.random.nextInt(3) == 0) {
			outer.addField(new Var("field" + (outer.fields().size() + 1), this.typeCreator.withTypeArguments(declaration.type()), FinalType.NOT_FINAL, Var.Kind.FIELD),
				this.selector.maybe(Feature.CLASS_PRIVATE));
		}
	}

	/**
	 * The nested class or interface that gets another one as its member, null for the generated class itself.
	 *
	 * @param isStatic whether the member can't be an inner class
	 */
	private @Nullable NestedClass chooseOuter(boolean isStatic) {
		List<NestedClass> candidates = this.members.classes().stream().filter(outer -> this.canBeOuter(outer, isStatic)).toList();
		return candidates.isEmpty() || !this.selector.maybe(Feature.CLASS_NESTED) ? null : candidates.get(this.random.nextInt(candidates.size()));
	}

	/**
	 * An inner class only can have static members from Java 16.
	 */
	private boolean canBeOuter(NestedClass outer, boolean isStatic) {
		return !outer.isInner() || this.config.javaVersion() >= 16 || !isStatic && canHaveInner(outer);
	}

	/**
	 * The type of an inner class of a generic one would have the type arguments of that one too.
	 */
	private static boolean canHaveInner(NestedClass outer) {
		return !outer.isInterface() && !outer.type().isGeneric();
	}

	/**
	 * @param outer the nested class it's a member of, or null
	 */
	static String nestedName(@Nullable NestedClass outer, String name) {
		return outer == null ? name : outer.type().name() + "." + name;
	}

	/**
	 * The code of the methods and nested classes, in any order. Each can only call what comes before it, for a method
	 * including all of its overrides, so the only recursion is that of the methods with a parameter for its depth.
	 */
	private void createBodies() {
		this.bodiesStarted = true;
		// a class can only be created once its constructors have their code, so those mostly come early
		Map<Runnable, Double> order = new LinkedHashMap<>();
		this.members.methods().forEach(method -> {
			// other code can only call the recursive ones once all of them are complete
			double scale = Recursion.depthOf(method) != null ? 0.4 : 1;
			order.put(() -> this.members.define(method, this.createBody(method)), this.random.nextDouble() * scale);
		});
		for (NestedClass declaration : Stream.concat(this.members.classes().stream(), this.members.implementations().stream()).toList()) {
			for (Members.Method method : declaration.methods()) {
				if (!declaration.isAbstract(method)) {
					// code can only use those of Object implicitly once all of them are complete
					double scale = NestedClass.OBJECT_METHODS.contains(method.name()) ? 0.3 : 1;
					order.put(() -> this.inClass(declaration, () -> this.createClassMethod(declaration, method)), this.random.nextDouble() * scale);
				}
			}
		}
		this.members.enumMethods().forEach(declaration -> this.enumCreator.bodies(declaration, false).forEach(body -> order.put(body, this.random.nextDouble())));
		// a constructor of a class can create instances of a class before it
		double last = 0;
		Map<NestedClass, Double> initializations = new HashMap<>();
		for (NestedClass declaration : this.members.classes()) {
			if (declaration.isInterface()) {
				continue;
			}
			if (this.canHaveStatic(declaration) && this.selector.maybe(Feature.CLASS_STATIC_BLOCK)) {
				order.put(() -> this.inPlace(null, declaration, true, List.of(), () -> declaration.setStaticBlock(
					this.createBody(true, false, null, this.config.size() * CLASS_MEMBER_SIZE, this.visibleStaticFields().freeze()))), this.random.nextDouble());
			}
			last += this.random.nextDouble() * 0.3;
			NestedClass outer = declaration.outer();
			// then the outer class can create one to initialize itself
			boolean first = outer != null && initializations.containsKey(outer) && declaration.parent() == null && this.random.nextBoolean();
			double position = first ? Math.nextDown(initializations.get(outer)) : last;
			initializations.put(declaration, position);
			order.put(() -> this.inClass(declaration, () -> this.createInitialization(declaration)), position);
		}
		order.entrySet().stream().sorted(Map.Entry.comparingByValue()).map(Map.Entry::getKey).toList().forEach(body -> {
			Map<String, Integer> numbers = this.members.typeNumbers();
			body.run();
			this.members.resetTypeNumbers(numbers);
		});
	}

	Members.Enum createEnum(@Nullable SealedType sealed) {
		this.inStatic = true;
		List<String> constants = List.of("A", "B", "C", "D", "E").subList(0, 1 + this.random.nextInt(MAX_ENUM_CONSTANTS));
		List<RecordType.Component> fields = new ArrayList<>();
		if (this.selector.maybe(Feature.ENUM_FIELD)) {
			for (int i = 1 + this.random.nextInt(2); i > 0; i--) {
				Type type = this.random.nextInt(4) == 0 ? BasicType.STRING : this.typeCreator.createPrimitiveType();
				fields.add(new RecordType.Component("value" + (fields.size() + 1), type));
			}
		}
		EnumType type = new EnumType(this.members.nextTypeName("Enum"), constants, fields, this.random.nextBoolean(), this.isPermitted() ? sealed : null, new Supertypes());
		this.permit(type);
		VarsEntry vars = new VarsEntry().freeze();
		return new Members.Enum(type, constants.stream()
			.map(constant -> fields.stream().map(field -> this.expressionCreator.createFieldInitializer(field.type(), vars)).toList())
			.toList(), new EnumMethods(type));
	}

	/**
	 * Whether a type implements the sealed interface, if there is one.
	 */
	private boolean isPermitted() {
		return this.random.nextInt(4) != 0;
	}

	private void permit(Type type) {
		SealedType parent = SealedType.parentOf(type);
		if (parent != null) {
			parent.permit(type);
		}
	}

	/**
	 * Implements it everywhere before anything can call it, so it can't end up calling itself.
	 */
	private void createSealedMethod(SealedType sealed, String name) {
		this.inStatic = true;
		Type returnType = sealed.isGeneric() && this.random.nextInt(3) != 0 ? sealed.typeArguments().get(this.random.nextInt(sealed.typeArguments().size()))
			: this.random.nextInt(4) == 0 ? BasicType.STRING : this.typeCreator.createPrimitiveType();
		// not set yet: the implementations can't call it
		SealedType.Method method = new SealedType.Method(name, returnType);
		for (Type type : sealed.declaredPermitted()) {
			List<RecordType.Component> fields = type instanceof RecordType record ? record.components() : ((EnumType) type).fields();
			VarsEntry vars = new VarsEntry();
			fields.forEach(field -> vars.create(new Var(field.name(), field.type(), FinalType.IMPLICIT_FINAL), true));
			if (type instanceof RecordType record) {
				this.typeCreator.setTypeVariables(record.typeArguments().stream().map(TypeVariable.class::cast).toList());
			}
			this.members.implement(type, this.expressionCreator.createExpression(SealedType.parentOf(type).returnTypeOf(method), vars.freeze()));
			this.typeCreator.setTypeVariables(List.of());
		}
		sealed.setMethod(method);
	}

	boolean isSealedUsable() {
		return this.members.isSealedUsable();
	}

	/**
	 * How many names of records there have been, also those that are out of scope now.
	 */
	int localRecords() {
		return this.members.typeNumbers().getOrDefault("Record", 0);
	}

	List<EnumType> enums() {
		return this.members.enums();
	}

	List<EnumMethods> enumMethods() {
		return this.members.enumMethods();
	}

	/**
	 * The enum of the constant whose body the code being generated is in, or null.
	 */
	@Nullable EnumMethods constantBodyOf() {
		return this.constantBodyOf;
	}

	/**
	 * The method that a call on the constant itself selects, for one of the enum.
	 */
	Members.Method asOverridden(Members.Method method) {
		return this.constantMethods.stream().filter(override -> override.name().equals(method.name())).findFirst().orElse(method);
	}

	/**
	 * Rather than in another class in it, where {@code super} is something else.
	 */
	boolean isDirectlyInConstantBody() {
		return this.constantBodyOf != null && this.nested == null && !this.expressionCreator.isInAnonymousClass();
	}

	/**
	 * Whether a local class in the body of a constant has a method with the same name as one of the enum.
	 */
	boolean isHiddenInConstantBody(String name) {
		return this.nested != null && this.isMethodHidden(name);
	}

	/**
	 * The static fields of the generated class that no class around the code hides.
	 */
	VarsEntry visibleStaticFields() {
		VarsEntry out = new VarsEntry();
		this.members.visibleFields(true).vars.keySet().stream()
			.filter(field -> Stream.concat(Stream.iterate(this.innermostClass(), Objects::nonNull, NestedClass::around), this.expressionCreator.anonymousSuperclasses().stream())
				.noneMatch(declaration -> declaration.hidesField(field.name())))
			.forEach(field -> out.create(field, true));
		return out;
	}

	/**
	 * Implements the generic sealed interface with a type for each of its type parameters.
	 */
	private SealedType fixTypeArguments(SealedType declaration) {
		return declaration.withTypeArguments(declaration.typeParameters().stream().map(parameter -> this.createFixedTypeArgument()).toList());
	}

	/**
	 * Only of these few, so that different records and variables often have the same one.
	 */
	private Type createFixedTypeArgument() {
		return this.selector.canChoose(Feature.BOXED) && this.random.nextBoolean() ? (this.random.nextBoolean() ? PrimitiveTypes.INT : PrimitiveTypes.LONG).box() : BasicType.STRING;
	}

	/**
	 * A record that implements the generic sealed interface.
	 *
	 * @param fixed whether some type parameters of the interface get a type, rather than all of them one of the record
	 */
	private RecordType createGenericSealedRecord(SealedType sealed, boolean fixed) {
		List<Type> arguments = new ArrayList<>(sealed.typeArguments());
		if (fixed) {
			int first = this.random.nextInt(arguments.size());
			for (int i = 0; i < arguments.size(); i++) {
				if (i == first || this.random.nextBoolean()) {
					arguments.set(i, this.createFixedTypeArgument());
				}
			}
		}
		List<TypeVariable> typeParameters = arguments.stream().filter(TypeVariable.class::isInstance).map(TypeVariable.class::cast).toList();
		return this.createRecord(typeParameters, sealed.withTypeArguments(arguments));
	}

	/**
	 * @param permitted the sealed interface it has to implement, or null
	 */
	RecordType createRecord(@Nullable SealedType permitted) {
		SealedType generic = this.members.genericSealed();
		if (permitted == null && generic != null && this.random.nextInt(3) == 0) {
			return this.createGenericSealedRecord(generic, this.random.nextInt(3) != 0);
		}
		List<TypeVariable> typeParameters = permitted != null ? List.of() : this.createTypeParameters(Feature.RECORD_GENERIC);
		SealedType parent = permitted != null || typeParameters.isEmpty() && this.isPermitted() ? this.members.sealed() : null;
		return this.createRecord(typeParameters, parent);
	}

	private RecordType createRecord(List<TypeVariable> typeParameters, @Nullable SealedType parent) {
		int count = 1 + this.random.nextInt(3);
		List<Type> types = typeParameters.isEmpty()
			? Stream.generate(this.typeCreator::createComponentType).limit(count).toList()
			: this.typeCreator.createGenericComponentTypes(typeParameters, count);
		List<RecordType.Component> components = new ArrayList<>();
		for (Type type : types) {
			components.add(new RecordType.Component("part" + (components.size() + 1), type));
		}
		RecordType type = new RecordType(this.members.nextTypeName("Record"), List.copyOf(typeParameters), components, parent, new Supertypes());
		this.permit(type);
		return type;
	}

	/**
	 * Constructors and accessors can only use the records before their own. They can't create records for the sealed
	 * interface either, as those could take a later one: else constructors could keep calling each other.
	 */
	private void createRecordBodies() {
		this.members.setSealedUsable(false);
		this.inStatic = true;
		for (RecordType type : this.members.removeRecords()) {
			this.members.define(type, this.createRecordBody(type));
			this.members.add(type);
		}
		this.members.setSealedUsable(true);
	}

	Members.RecordBody createRecordBody(RecordType type) {
		List<TypeVariable> surrounding = this.typeCreator.typeVariables();
		boolean inOtherConstructor = this.inCompactConstructor;
		this.typeCreator.setTypeVariables(type.typeArguments().stream().map(TypeVariable.class::cast).toList());
		try (var ignored = this.selector.enter(Feature.METHOD)) {
			this.inCompactConstructor = true;
			Scope constructor = this.selector.maybe(Feature.RECORD_CONSTRUCTOR)
				? this.createRecordMember(true, false, null, componentVars(type, FinalType.NOT_FINAL, Var.Kind.LOCAL)) : null;
			this.inCompactConstructor = inOtherConstructor;
			Map<Members.Method, Scope> accessors = new LinkedHashMap<>();
			for (RecordType.Component component : type.components()) {
				if (this.selector.maybe(Feature.RECORD_ACCESSOR)) {
					accessors.put(new Members.Method(type, component.name(), false, List.of(), List.of(), false, component.type()),
						this.createRecordMember(false, true, component.type(), componentVars(type, FinalType.IMPLICIT_FINAL, Var.Kind.FIELD)));
				}
			}
			return new Members.RecordBody(constructor, accessors);
		} finally {
			this.inCompactConstructor = inOtherConstructor;
			this.typeCreator.setTypeVariables(surrounding);
		}
	}

	private Scope createRecordMember(boolean completesNormally, boolean returnAllowed, @Nullable Type returnType, VarsEntry vars) {
		return this.createBody(completesNormally, returnAllowed, returnType, this.config.size() * RECORD_MEMBER_SIZE, vars);
	}

	private static VarsEntry componentVars(RecordType type, FinalType finalType, Var.Kind kind) {
		VarsEntry out = new VarsEntry();
		type.components().forEach(component -> out.create(new Var(component.name(), component.type(), finalType, kind), true));
		return out.freeze();
	}

	List<TypeVariable> createTypeParameters(Feature feature) {
		if (!this.selector.canChoose(Feature.GENERIC) || !this.selector.maybe(feature)) {
			return List.of();
		}
		// not the name of one that the code already has
		List<String> names = Stream.of("T", "U", "V", "W", "X", "Y", "Z")
			.filter(name -> this.typeCreator.typeVariables().stream().noneMatch(variable -> variable.name().equals(name))).toList();
		TypeVariable first = this.createTypeParameter(names.get(0));
		return this.random.nextInt(3) == 0 ? List.of(first, this.createTypeParameter(names.get(1))) : List.of(first);
	}

	private TypeVariable createTypeParameter(String name) {
		if (!this.selector.maybe(Feature.GENERIC_BOUND)) {
			return new TypeVariable(name, TypeVariable.Bound.NONE);
		}
		// only a boxed type is both a Number and Comparable
		List<TypeVariable.Bound> bounds = this.selector.canChoose(Feature.BOXED)
			? List.of(TypeVariable.Bound.NUMBER, TypeVariable.Bound.COMPARABLE, TypeVariable.Bound.NUMBER_AND_COMPARABLE)
			: List.of(TypeVariable.Bound.COMPARABLE);
		return new TypeVariable(name, bounds.get(this.random.nextInt(bounds.size())));
	}

	List<RecordType> records() {
		return this.members.records();
	}

	/**
	 * A nested class without any code.
	 *
	 * @param surroundings for a local class, otherwise null
	 * @param outer        the nested class it's a member of, or null
	 * @param isInner      whether it's a member with an instance of the class it's in
	 */
	NestedClass declareClass(@Nullable NestedClass.Surroundings surroundings, @Nullable NestedClass outer, boolean isInner) {
		List<TypeVariable> surrounding = this.typeCreator.typeVariables();
		List<TypeVariable> typeParameters = this.createTypeParameters(Feature.CLASS_GENERIC);
		boolean isStatic = surroundings == null && outer == null ? !isInner : !this.hasOuterInstance();
		this.typeCreator.setTypeVariables(Stream.concat(surrounding.stream(), typeParameters.stream()).toList());
		try {
			// a generic class can't be an exception, nor can one in an instance of a generic class
			boolean canBeException = typeParameters.isEmpty() && (surroundings == null || surroundings.reifiable());
			ClassType supertype = this.chooseSuperclass(isStatic, surroundings != null, canBeException);
			NestedClass parent = supertype == null ? null : this.members.declaration(supertype);
			List<ClassType> interfaces = this.interfaces.chooseInterfaces(parent, false, true);
			List<Type> libraryTypes = new ArrayList<>();
			if (supertype == null && canBeException && this.selector.maybe(Feature.EXCEPTION)) {
				boolean checked = this.selector.maybe(Feature.EXCEPTION_CHECKED);
				List<BasicType> specific = checked ? BasicType.CHECKED_EXCEPTIONS : BasicType.UNRELATED_EXCEPTIONS;
				libraryTypes.add(this.random.nextInt(2) != 0 ? specific.get(this.random.nextInt(specific.size()))
					: checked ? BasicType.EXCEPTION : BasicType.RUNTIME_EXCEPTION);
			}
			libraryTypes.addAll(this.interfaces.chooseLibraryInterfaces(parent, interfaces, true));
			if ((parent == null || parent.type().elementAs(true) == null) && this.selector.canChoose(Feature.GENERIC) && this.selector.maybe(Feature.ITERATOR)) {
				libraryTypes.add(IterableType.iterator(this.typeCreator.createValueTypeArgument()));
			}
			ClassType type = new ClassType(nestedName(outer, this.members.nextTypeName("Class")), typeParameters, List.copyOf(typeParameters), supertype, interfaces, List.copyOf(libraryTypes), false);
			NestedClass out = new NestedClass(type, parent, interfaces.stream().map(this.members::declaration).toList(), isStatic, surroundings, outer, isInner);
			while (out.fields().size() < MAX_CLASS_FIELDS && this.selector.maybe(Feature.CLASS_FIELD)) {
				this.declareClassField(out);
			}
			int constructors = 0;
			while (constructors < MAX_CLASS_CONSTRUCTORS && this.selector.maybe(Feature.CLASS_CONSTRUCTOR)) {
				constructors++;
			}
			boolean needsConstructor = !blankFields(out).isEmpty() || supertype != null && !hasImplicitCall(out.parent());
			if (constructors == 0 && needsConstructor) {
				constructors = 1;
			}
			for (int i = 0; i < constructors; i++) {
				this.declareConstructor(out, constructors > 1);
			}
			for (Members.Method inherited : out.inheritedMethods(type)) {
				boolean canOverride = !inherited.name().equals(NestedClass.HAS_NEXT) && !(surroundings != null && NestedClass.OBJECT_METHODS.contains(inherited.name()));
				if (canOverride && this.selector.maybe(Feature.CLASS_OVERRIDE) || out.leavesAbstract(inherited.name())) {
					out.addMethod(this.createOverride(type, inherited, type), false);
				}
			}
			this.interfaces.createLibraryMethods(type, type).forEach(method -> out.addMethod(method, false));
			if (surroundings == null) {
				// not those of a superclass, which it overrides already or not
				this.interfaces.chooseObjectMethods(NestedClass.OBJECT_METHODS.stream().sorted().filter(name -> !out.hidesMethod(name)).toList())
					.forEach(name -> out.addMethod(this.interfaces.createObjectMethod(type, name), false));
			}
			if (libraryTypes.stream().anyMatch(IterableType::isIterator)) {
				Var left = new Var(REMAINING_FIELD, PrimitiveTypes.INT, FinalType.IMPLICIT_FINAL, Var.Kind.FIELD);
				out.addField(left, true);
				out.initialize(left, new LiteralExpression(PrimitiveTypes.INT, this.random.nextInt(4)));
			}
			int inherited = this.countMethods(out.parent());
			for (int i = inherited + 1; i <= inherited + MAX_CLASS_METHODS && this.selector.maybe(Feature.CLASS_METHOD); i++) {
				List<Type> types = this.createParameterTypes(List.of());
				boolean varargs = this.maybeAddVarargs(types);
				Type returnType = this.random.nextInt(4) == 0 ? null : this.typeCreator.createType();
				out.addMethod(new Members.Method(type, "method" + i, false, List.of(), this.createParameters(types), varargs, returnType, this.chooseThrown()),
					this.selector.maybe(Feature.CLASS_PRIVATE));
			}
			return out;
		} finally {
			this.typeCreator.setTypeVariables(surrounding);
		}
	}

	private int countMethods(@Nullable NestedClass declaration) {
		return declaration == null ? 0 : declaration.methods().stream().map(Members.Method::name).filter(name -> name.startsWith("method"))
			.mapToInt(name -> Integer.parseInt(name.substring("method".length()))).reduce(this.countMethods(declaration.parent()), Math::max);
	}

	/**
	 * @param isStatic whether it's for a static class, which has no outer instance to give to an inner one
	 * @param isLocal  whether it gets its code right away, so an instance of the superclass has to exist by now
	 * @param canBeException whether it can extend an exception
	 * @return null for none
	 */
	private @Nullable ClassType chooseSuperclass(boolean isStatic, boolean isLocal, boolean canBeException) {
		List<ClassType> candidates = this.members.classes().stream().filter(declaration -> !declaration.isInterface() && (declaration.outer() == null ? declaration.isStatic() || !isStatic : this.hasInstanceFor(declaration)))
			.filter(declaration -> declaration.isInitializable() || !isLocal)
			.filter(declaration -> canBeException || !declaration.type().isException())
			.filter(declaration -> !this.extendsGenericAround(declaration))
			.filter(declaration -> !isLocalOutside(this.expressionCreator.lambda(), declaration) && !this.uncreatable.contains(declaration))
			.map(declaration -> this.typeCreator.withTypeArguments(declaration.type()))
			// two constructors can have the same parameters with these type arguments
			.filter(candidate -> this.members.declaration(candidate).constructors().stream().anyMatch(constructor -> this.isSelectable(constructor, candidate))).toList();
		return candidates.isEmpty() || !this.selector.maybe(Feature.CLASS_EXTENDS) ? null : candidates.get(this.random.nextInt(candidates.size()));
	}

	/**
	 * Whether this is a generic class around the code being generated, or extends one. javac gives the wrong type to this
	 * in a class there that extends it.
	 */
	boolean extendsGenericAround(NestedClass declaration) {
		return this.nestedInstances().stream().anyMatch(outer -> outer.type().isGeneric() && declaration.withSupertypes().anyMatch(supertype -> supertype == outer));
	}

	/**
	 * Whether this is a local class or interface around the code being generated, or extends one.
	 */
	boolean extendsLocalAround(NestedClass declaration) {
		return Stream.iterate(this.innermostClass(), Objects::nonNull, NestedClass::around)
			.anyMatch(outer -> outer.isLocal() && declaration.withSupertypes().anyMatch(supertype -> supertype == outer));
	}

	/**
	 * Whether a class directly in this lambda can't extend it or create an instance of it to initialize itself: javac 21
	 * crashes on that when it captures variables.
	 *
	 * @param lambda null for none
	 */
	private static boolean isLocalOutside(@Nullable Object lambda, NestedClass declaration) {
		return lambda != null && declaration.isLocal() && declaration.surroundings().lambda() != lambda;
	}

	/**
	 * Whether an anonymous class here can extend this one.
	 */
	boolean canExtendHere(NestedClass declaration) {
		return !this.inConstructorCall() && !this.extendsGenericAround(declaration) && !isLocalOutside(this.expressionCreator.lambda(), declaration);
	}

	private boolean isSelectable(Members.Method constructor, ClassType type) {
		return Overloads.isSelectable(this.members.declaration(type).constructors(), MethodInstance.of(constructor, type), type.typeArguments());
	}

	/**
	 * Whether a class without a constructor can extend this one.
	 */
	private static boolean hasImplicitCall(NestedClass declaration) {
		return declaration.constructors().stream().anyMatch(constructor -> constructor.parameters().isEmpty() && constructor.thrown().isEmpty());
	}

	private static boolean hasDefaultConstructor(NestedClass declaration) {
		return declaration.constructors().stream().anyMatch(constructor -> constructor.parameters().isEmpty());
	}

	/**
	 * With a narrower return type now and then, for which javac adds a bridge method.
	 *
	 * @param self what an instance has as its type
	 */
	Members.Method createOverride(Type owner, Members.Method inherited, Type self) {
		Type returnType = inherited.returnType();
		if (this.random.nextInt(3) == 0) {
			if (returnType == BasicType.OBJECT) {
				returnType = this.typeCreator.createValueTypeArgument();
			} else if (returnType == BasicType.NUMBER && this.selector.canChoose(Feature.BOXED)) {
				returnType = this.typeCreator.createNumericalPrimitiveType().box();
			} else if (returnType instanceof ClassType && Type.isSubtype(self, returnType)) {
				returnType = self;
			}
		}
		return this.createOverride(owner, inherited, returnType, this.chooseThrownByOverride(inherited.thrown()));
	}

	private Members.Method createOverride(Type owner, Members.Method inherited, @Nullable Type returnType, List<Type> thrown) {
		return new Members.Method(owner, inherited.name(), false, List.of(),
			this.createParameters(inherited.parameters().stream().map(Var::type).toList()), inherited.varargs(), returnType, thrown);
	}

	/**
	 * Makes some of its methods abstract too, which every subclass then overrides.
	 */
	private void maybeMakeAbstract(NestedClass declaration) {
		if (declaration.isInterface() || declaration.children().isEmpty() || !this.selector.maybe(Feature.CLASS_ABSTRACT)) {
			return;
		}
		declaration.setAbstract();
		for (Members.Method method : declaration.methods()) {
			if (declaration.isPrivate(method) || method.name().equals(NestedClass.HAS_NEXT) || NestedClass.OBJECT_METHODS.contains(method.name()) || this.random.nextBoolean()) {
				continue;
			}
			declaration.setAbstract(method);
			for (NestedClass child : declaration.children()) {
				if (!child.declaresMethod(method.name())) {
					Members.Method inherited = declaration.inheritableMethods(child.type().supertype()).stream().filter(other -> other.name().equals(method.name())).findFirst().orElseThrow();
					// an override further down returns and throws what the inherited method does
					child.addMethod(child.isOverriddenBelow(method.name()) ? this.createOverride(child.type(), inherited, inherited.returnType(), inherited.thrown())
						: this.createOverride(child.type(), inherited, child.type()), false);
				}
			}
		}
	}

	/**
	 * The checked exceptions that a method declares.
	 */
	List<Type> chooseThrown() {
		return this.chooseThrown(type -> true);
	}

	List<Type> chooseThrown(Predicate<Type> filter) {
		List<Type> out = new ArrayList<>();
		while (out.size() < MAX_THROWN && this.selector.maybe(Feature.METHOD_THROWS)) {
			Predicate<Type> usable = type -> CheckedExceptions.isChecked(type) && !out.contains(type) && filter.test(type);
			List<Type> own = this.members.classes().stream().<Type>map(NestedClass::type).filter(usable).toList();
			List<Type> library = Stream.concat(BasicType.CHECKED_EXCEPTIONS.stream(), Stream.of(BasicType.EXCEPTION)).<Type>map(type -> type).filter(usable).toList();
			List<Type> candidates = library.isEmpty() || !own.isEmpty() && this.selector.maybe(Feature.EXCEPTION_USED) ? own : library;
			if (candidates.isEmpty()) {
				break;
			}
			out.add(candidates.get(this.random.nextInt(candidates.size())));
		}
		return List.copyOf(out);
	}

	/**
	 * @param inherited what the overridden method declares
	 */
	List<Type> chooseThrownByOverride(List<Type> inherited) {
		return inherited.stream().filter(type -> this.random.nextInt(4) != 0).toList();
	}

	CheckedExceptions exceptions() {
		return this.exceptions;
	}

	private void declareClassField(NestedClass owner) {
		// a function in it could end up calling itself
		Type type = this.random.nextInt(8) == 0 ? owner.type()
			: Stream.generate(this.typeCreator::createType).filter(candidate -> !FunctionalType.isIn(candidate)).findFirst().orElseThrow();
		boolean isFinal = this.selector.maybe(Feature.FINAL);
		boolean constant = isFinal && this.random.nextInt(3) == 0 && ConstantExpressions.canBeConstant(type);
		Var field = new Var("field" + (owner.fields().size() + 1), type,
			constant ? FinalType.CONSTANT : isFinal ? FinalType.FINAL : FinalType.NOT_FINAL, Var.Kind.FIELD);
		owner.addField(field, this.selector.maybe(Feature.CLASS_PRIVATE));
		if (constant) {
			Expression value = this.selector.maybe(Feature.CONSTANT) ? this.expressionCreator.createConstant(type, VarsEntry.empty())
				: type instanceof PrimitiveTypes primitive ? this.expressionCreator.createPrimitiveConstantExpression(primitive) : this.expressionCreator.createRandomString(3);
			owner.initialize(field, value);
			field.withConstantValue(ConstantValue.of(type, value));
		}
	}

	/**
	 * The final fields that every constructor has to give a value.
	 */
	private static List<Var> blankFields(NestedClass owner) {
		return owner.fields().stream().filter(field -> field.finalType() == FinalType.FINAL).toList();
	}

	/**
	 * @param overloaded whether the class has several
	 */
	private void declareConstructor(NestedClass owner, boolean overloaded) {
		List<Type> types;
		if (!overloaded) {
			types = this.createParameterTypes(List.of());
		} else if (owner.constructors().get(0).parameters().isEmpty() || this.random.nextBoolean()) {
			types = new ArrayList<>(this.createParameterTypes(List.of()).stream().filter(Overloads::isSupported).toList());
		} else {
			types = this.createOverload(owner.constructors().get(0), List.of(), List.of());
		}
		ClassType supertype = owner.type().supertype();
		if (supertype != null && !types.contains(BasicType.RANDOM) && owner.parent().constructors().stream().filter(constructor -> this.isSelectable(constructor, supertype))
			.allMatch(constructor -> constructor.parameters().stream().anyMatch(parameter -> parameter.type() == BasicType.RANDOM))) {
			// to pass on to any of those
			types.add(0, BasicType.RANDOM);
		}
		if (overloaded && owner.hasConstructors()) {
			this.avoidClash(types, owner.constructors());
		}
		boolean varargs = overloaded
			? !types.isEmpty() && types.get(types.size() - 1) instanceof ArrayType && this.selector.maybe(Feature.METHOD_VARARGS)
			: this.maybeAddVarargs(types);
		// it can call any of the superclass; code without a constructor to call for a local class can't create it
		Set<Type> thrown = new LinkedHashSet<>(owner.isLocal() ? List.of() : this.chooseThrown());
		if (supertype != null) {
			owner.parent().constructors().forEach(constructor -> thrown.addAll(constructor.thrown()));
		}
		owner.addConstructor(new Members.Method(owner.type(), owner.type().simpleName(), false, owner.type().typeParameters(), this.createParameters(types), varargs, owner.type(), List.copyOf(thrown)),
			this.selector.maybe(Feature.CLASS_PRIVATE));
	}

	void inClass(NestedClass declaration, Runnable generation) {
		this.inPlace(declaration, declaration.around(), false, declaration.visibleTypeVariables(), generation);
	}

	/**
	 * Generates the code of a local record or enum, which has no instance of what's around it.
	 */
	void inStaticType(Runnable generation) {
		this.inEnum(null, List.of(), generation);
	}

	/**
	 * @param constantBodyOf  the enum when it's code in the body of one of its constants, otherwise null
	 * @param constantMethods the methods in that body
	 */
	void inEnum(@Nullable EnumMethods constantBodyOf, List<Members.Method> constantMethods, Runnable generation) {
		List<NestedClass> classes = this.members.removeLocalClasses();
		EnumMethods previous = this.constantBodyOf;
		List<Members.Method> previousMethods = this.constantMethods;
		this.constantBodyOf = constantBodyOf;
		this.constantMethods = constantMethods;
		int previousAnonymous = this.anonymousOutsideStatic;
		this.anonymousOutsideStatic = this.expressionCreator.anonymousSuperclasses().size();
		try {
			this.inPlace(null, this.innermostClass(), true, List.of(), generation);
		} finally {
			this.constantBodyOf = previous;
			this.constantMethods = previousMethods;
			this.anonymousOutsideStatic = previousAnonymous;
			this.members.restoreClasses(classes);
		}
	}

	private void inPlace(@Nullable NestedClass nested, @Nullable NestedClass around, boolean inStatic, List<TypeVariable> typeVariables, Runnable generation) {
		NestedClass previousNested = this.nested;
		NestedClass previousAround = this.around;
		boolean previousInStatic = this.inStatic;
		List<TypeVariable> previousTypeVariables = this.typeCreator.typeVariables();
		this.nested = nested;
		this.around = around;
		this.inStatic = inStatic;
		this.typeCreator.setTypeVariables(typeVariables);
		this.exceptions.enter(List.of());
		try (var ignored = this.selector.enter(Feature.METHOD)) {
			generation.run();
		} finally {
			this.exceptions.exit();
			this.nested = previousNested;
			this.around = previousAround;
			this.inStatic = previousInStatic;
			this.typeCreator.setTypeVariables(previousTypeVariables);
		}
	}

	/**
	 * Where a class declared among the code being generated is.
	 */
	NestedClass.Surroundings surroundings(VarsEntry vars) {
		boolean inGenericRecord = this.nested == null && !this.typeCreator.typeVariables().isEmpty();
		boolean inGenericClass = this.nestedInstances().stream().anyMatch(declaration -> !declaration.isReifiable());
		return new NestedClass.Surroundings(this.nested, this.innermostClass(), vars, this.typeCreator.typeVariables(), !inGenericRecord && !inGenericClass, this.expressionCreator.lambda(), this.isolation);
	}

	@Nullable NestedClass innermostClass() {
		return this.nested == null ? this.around : this.nested;
	}

	/**
	 * The nested and local classes that the code being generated has an instance of, innermost first.
	 */
	private List<NestedClass> nestedInstances() {
		NestedClass first = this.nested != null && this.inStatic ? this.nested.enclosingInstance() : this.nested;
		return Stream.iterate(first, Objects::nonNull, NestedClass::enclosingInstance).toList();
	}

	/**
	 * Whether code here can create an instance of this member class without saying in which instance of the class it's in.
	 */
	boolean hasInstanceFor(NestedClass declaration) {
		if (!declaration.isInner()) {
			return true;
		}
		NestedClass outer = declaration.outer();
		if (outer == null) {
			return this.hasOuterInstance();
		}
		Predicate<NestedClass> hasMember = around -> around.withSupertypes().anyMatch(supertype -> supertype == outer);
		// javac takes the innermost class that has it as a member, also when that one has no instance here
		return Stream.iterate(this.innermostClass(), Objects::nonNull, NestedClass::around).filter(hasMember).findFirst()
			.map(this.nestedInstances()::contains)
			.orElseGet(() -> this.expressionCreator.anonymousSuperclasses().stream().skip(this.anonymousOutsideStatic).anyMatch(hasMember));
	}

	/**
	 * Generates code that can't call any methods or constructors that have been generated.
	 */
	void isolate(Runnable generation) {
		Object previous = this.isolation;
		this.isolation = new Object();
		try {
			generation.run();
		} finally {
			this.isolation = previous;
		}
	}

	boolean isIsolated() {
		return this.isolation != null;
	}

	/**
	 * Whether the code being generated is isolated from this class.
	 */
	boolean isIsolatedFrom(NestedClass declaration) {
		return this.isIsolated() && !(declaration.isLocal() && declaration.surroundings().isolation() == this.isolation);
	}

	/**
	 * Remembers that the code being generated creates an instance of this class.
	 */
	void markCreated(NestedClass declaration) {
		if (Stream.iterate(this.innermostClass(), Objects::nonNull, NestedClass::around).noneMatch(around -> around == declaration)) {
			declaration.markCreated();
		}
	}

	boolean isUncreatable(NestedClass declaration) {
		return this.uncreatable.contains(declaration);
	}

	void createClassMethod(NestedClass declaration, Members.Method method) {
		if (method.name().equals(NestedClass.HAS_NEXT)) {
			declaration.define(method, this.createHasNext(declaration, method));
			return;
		}
		declaration.define(method, this.createClassMember(method.returnType() == null && this.random.nextBoolean(), method.returnType(), method.thrown(),
			this.classVars(declaration, Stream.concat(declaration.fields().stream(), declaration.implicitFields().stream()).toList(), method)));
	}

	/**
	 * It counts down to end the loops over it, whatever else it does.
	 */
	private Scope createHasNext(NestedClass declaration, Members.Method method) {
		VarsEntry vars = this.classVars(declaration, Stream.concat(declaration.fields().stream(), declaration.implicitFields().stream()).toList(), method);
		List<Statement> statements = new ArrayList<>();
		if (this.random.nextInt(4) == 0) {
			statements.addAll(this.createBody(true, false, null, this.config.size() * CLASS_MEMBER_SIZE, vars).statements());
		}
		Var left = declaration.fields().stream().filter(field -> field.name().equals(REMAINING_FIELD)).findFirst().orElseThrow();
		Expression result = new CompareBinaryOperatorExpression(new UnaryOperatorExpression(new VariableExpression(left), UnaryOperatorExpression.Operator.POST_DECREMENT),
			new LiteralExpression(PrimitiveTypes.INT, 0), CompareBinaryOperatorExpression.Operator.GT);
		if (this.random.nextInt(3) == 0) {
			result = new BooleanBinaryOperatorExpression(result, this.expressionCreator.createExpression(PrimitiveTypes.BOOLEAN, vars), BooleanBinaryOperatorExpression.Operator.ANDAND);
		}
		statements.add(new Return(vars, result));
		return new Scope(statements, null, List.of());
	}

	/**
	 * Whether code here can call all of these methods on an instance of this type.
	 */
	boolean canCallAll(ClassType type, List<String> names) {
		Set<String> callable = this.members.declaration(type).callableOn(type).stream().map(Members.Method::name).collect(Collectors.toSet());
		return callable.containsAll(names);
	}

	/**
	 * Everything that runs when an instance is created.
	 */
	void createInitialization(NestedClass declaration) {
		Set<NestedClass> previous = this.uncreatable;
		if (declaration.isLocal()) {
			this.uncreatable = new HashSet<>(previous);
			this.members.classes().stream().filter(other -> isLocalOutside(declaration.surroundings().lambda(), other)).forEach(this.uncreatable::add);
		}
		try {
			this.initialize(declaration);
		} finally {
			this.uncreatable = previous;
		}
	}

	/**
	 * Whether code here can implicitly call the methods of Object on a value of this type, {@code "" + x}. What those methods
	 * call comes before all code that does this, so they don't end up in themselves.
	 */
	boolean canCallObjectMethods(Type type) {
		return !canHaveObjectMethods(type) || !this.selector.canChoose(Feature.OBJECT_METHOD)
			|| this.bodiesStarted && !this.isIsolated() && Stream.concat(this.members.classes().stream(), this.members.implementations().stream()).allMatch(NestedClass::areObjectMethodsComplete);
	}

	/**
	 * Whether a value of this type can be or contain an instance of a generated type.
	 */
	private static boolean canHaveObjectMethods(Type type) {
		if (type instanceof ListType list) {
			return canHaveObjectMethods(list.readType());
		} else if (type instanceof MapType map) {
			return canHaveObjectMethods(map.value());
		} else if (type instanceof EntryType entry) {
			return canHaveObjectMethods(entry.value());
		} else if (type instanceof OptionalType optional) {
			return canHaveObjectMethods(optional.element());
		} else if (type instanceof ArrayType array) {
			return canHaveObjectMethods(array.base());
		} else if (type instanceof TypeVariable variable) {
			return !variable.bound().isNumber();
		}
		return !(type instanceof PrimitiveTypes || type instanceof PrimitiveTypes.Boxed || type == BasicType.STRING || type == BasicType.NUMBER || EnumType.isEnum(type) && !(type instanceof EnumType));
	}

	/**
	 * Whether the text of every value of this type is the same each time the code runs.
	 */
	boolean isPrintable(Type type) {
		return Type.isPrintable(type) || this.hasOwnText(type) || type instanceof ListType list && this.hasOwnText(list.readType())
			|| type instanceof MapType map && this.hasOwnText(map.value())
			|| type instanceof EntryType entry && this.hasOwnText(entry.value())
			|| type instanceof OptionalType optional && this.hasOwnText(optional.element());
	}

	private boolean hasOwnText(Type type) {
		return ClassType.of(type) instanceof ClassType declared && !declared.isInterface() && this.members.declaration(declared).hidesMethod(NestedClass.TO_STRING);
	}

	private void initialize(NestedClass declaration) {
		List<Var> blank = blankFields(declaration);
		List<Var> assigned = new ArrayList<>();
		for (Var field : declaration.fields()) {
			if (blank.contains(field)) {
				continue;
			}
			if (!declaration.isInitialized(field) && this.random.nextInt(3) != 0) {
				declaration.initialize(field, this.expressionCreator.createFieldInitializer(field.type(), this.classVars(declaration, assigned, null)));
			}
			assigned.add(field);
		}
		if (this.random.nextInt(5) == 0) {
			declaration.setInitializerBlock(this.createBody(true, false, null, this.config.size() * CLASS_MEMBER_SIZE, this.classVars(declaration, assigned, null)));
		}

		List<Members.Method> constructors = declaration.hasConstructors() ? declaration.constructors() : List.of();
		for (int i = 0; i < constructors.size(); i++) {
			Members.Method constructor = constructors.get(i);
			this.exceptions.enter(constructor.thrown());
			Scope prologue = this.selector.maybe(Feature.CLASS_CONSTRUCTOR_PROLOGUE) ? this.createPrologue(declaration, constructor) : null;
			VarsEntry locals = prologue == null ? VarsEntry.empty() : prologue.varsEntry();
			NestedClass.ConstructorCall call = i > 0 && this.random.nextInt(3) == 0
				? this.createConstructorCall("this", declaration.type(), constructors.subList(0, i), constructor, locals) : null;
			boolean delegates = call != null;
			ClassType supertype = declaration.type().supertype();
			if (!delegates && supertype != null && (!hasDefaultConstructor(declaration.parent()) || this.random.nextBoolean())) {
				call = this.createConstructorCall("super", supertype, declaration.parent().constructors(), constructor, locals);
				if (call == null) {
					throw new GenerationRejected("No superclass constructor to call");
				}
			}
			if (!delegates && supertype == null && declaration.type().isException() && this.random.nextInt(3) != 0) {
				call = new NestedClass.ConstructorCall("super", List.of(this.createMessage(constructor, locals)));
			}
			List<Statement> before = prologue == null ? List.of() : new ArrayList<>(prologue.statements());
			List<Var> unassigned = new ArrayList<>(blank);
			if (prologue != null) {
				if (call == null) {
					call = new NestedClass.ConstructorCall("super", List.of());
				}
				// javac 25 doesn't allow it in a lambda
				if (!delegates && !this.expressionCreator.isInAnyLambda()) {
					before.addAll(this.assignEarly(declaration, unassigned, constructor, locals));
				}
			}
			List<Statement> body = new ArrayList<>();
			if (!delegates) {
				VarsEntry vars = withLocals(this.classVars(declaration, assigned, constructor), locals);
				for (Var field : unassigned) {
					body.add(new ExpressionStatement(vars, new AssignExpression(new VariableExpression(field), null, this.expressionCreator.createAssigned(field.type(), vars))));
				}
			}
			body.addAll(this.createClassMember(this.random.nextInt(4) != 0, null, constructor.thrown(), withLocals(this.classVars(declaration, declaration.fields(), constructor), locals)).statements());
			this.exceptions.exit();
			declaration.define(constructor, new NestedClass.Constructor(before, call, body));
		}
		declaration.setInitializable();
	}

	/**
	 * Statements before the call of another constructor, which can't use the instance.
	 */
	private Scope createPrologue(NestedClass declaration, Members.Method constructor) {
		this.inStatic = true;
		try {
			return this.createBody(true, false, null, this.config.size() * CLASS_MEMBER_SIZE, this.classVars(declaration, List.of(), constructor));
		} finally {
			this.inStatic = false;
		}
	}

	/**
	 * Gives some fields without an initializer their value before the call of the constructor of the superclass.
	 *
	 * @param blank the final fields without a value, of which it removes those that get one
	 */
	private List<Statement> assignEarly(NestedClass declaration, List<Var> blank, Members.Method constructor, VarsEntry locals) {
		List<Statement> out = new ArrayList<>();
		this.inStatic = true;
		try {
			VarsEntry vars = withLocals(this.classVars(declaration, List.of(), constructor), locals);
			for (Var field : declaration.fields()) {
				if (!declaration.isInitialized(field) && this.random.nextBoolean()) {
					out.add(new ExpressionStatement(vars, new AssignExpression(new VariableExpression(field), null, this.expressionCreator.createAssigned(field.type(), vars))));
					blank.remove(field);
				}
			}
			return out;
		} finally {
			this.inStatic = false;
		}
	}

	/**
	 * @param prologue what exists after the statements before the call of another constructor
	 */
	private static VarsEntry withLocals(VarsEntry vars, VarsEntry prologue) {
		VarsEntry out = vars.copy();
		prologue.vars.forEach((var, state) -> {
			if (!var.isField()) {
				out.vars.put(var, state);
			}
		});
		return out.freeze();
	}

	/**
	 * A call of one of these constructors, null when there are none that it can select.
	 *
	 * @param type   the class they're in, with type arguments
	 * @param caller the constructor it's in
	 * @param locals those of the statements before it
	 */
	private @Nullable NestedClass.ConstructorCall createConstructorCall(String keyword, ClassType type, List<Members.Method> targets, Members.Method caller, VarsEntry locals) {
		this.inStatic = true;
		try {
			VarsEntry vars = withLocals(this.classVars(this.nested, List.of(), caller), locals);
			List<Members.Method> constructors = this.members.declaration(type).constructors();
			List<MethodInstance> selectable = this.expressionCreator.selectableConstructors(constructors, type, vars).stream()
				.filter(instance -> targets.contains(instance.method())).toList();
			return selectable.isEmpty() ? null : new NestedClass.ConstructorCall(keyword,
				this.expressionCreator.createArguments(constructors, selectable.get(this.random.nextInt(selectable.size())), vars, 2));
		} finally {
			this.inStatic = false;
		}
	}

	/**
	 * For the constructor of an exception of the library.
	 */
	private Expression createMessage(Members.Method caller, VarsEntry locals) {
		this.inStatic = true;
		try {
			return this.expressionCreator.createExpression(BasicType.STRING, withLocals(this.classVars(this.nested, List.of(), caller), locals), 2);
		} finally {
			this.inStatic = false;
		}
	}

	Scope createClassMember(boolean completesNormally, @Nullable Type returnType, List<Type> thrown, VarsEntry vars) {
		this.exceptions.enter(thrown);
		try {
			return this.createBody(completesNormally, true, returnType, this.config.size() * CLASS_MEMBER_SIZE, vars);
		} finally {
			this.exceptions.exit();
		}
	}

	/**
	 * What code in a nested class can use.
	 *
	 * @param fields its own fields that have a value; the inherited ones always do, but not before the constructor of the superclass
	 * @param method for its parameters, or null
	 */
	private VarsEntry classVars(NestedClass declaration, List<Var> fields, @Nullable Members.Method method) {
		VarsEntry out = new VarsEntry();
		this.outerVars(declaration).vars.forEach((var, state) -> {
			if (method == null || method.parameters().stream().noneMatch(parameter -> parameter.name().equals(var.name()))) {
				Var accessible = var.isField() && declaration.hidesField(var.name()) ? this.qualified(var, declaration.around()) : var;
				if (accessible != null) {
					out.create(accessible, true);
				}
			}
		});
		fields.forEach(field -> out.create(field, true));
		if (!this.inStatic) {
			declaration.inheritedFields(declaration.type()).forEach(field -> out.create(field, true));
		}
		if (method != null) {
			method.parameters().forEach(parameter -> out.create(parameter, true));
		}
		return out.freeze();
	}

	/**
	 * What code in a nested class can use of what's around that class.
	 */
	private VarsEntry outerVars(NestedClass declaration) {
		if (declaration.isLocal()) {
			return declaration.surroundings().vars();
		}
		NestedClass outer = declaration.outer();
		if (outer == null) {
			return this.members.visibleFields(!this.hasOuterInstance());
		}
		VarsEntry out = new VarsEntry();
		this.outerVars(outer).vars.keySet().stream().filter(var -> declaration.isInner() || var.kind() != Var.Kind.FIELD).forEach(var -> {
			Var accessible = outer.hidesField(var.name()) ? this.qualified(var, outer.around()) : var;
			if (accessible != null) {
				out.create(accessible, true);
			}
		});
		if (declaration.isInner()) {
			outer.fieldsOf(outer.type()).forEach(field -> out.create(field, true));
		}
		return out;
	}

	/**
	 * A field as code in a class that hides it refers to it.
	 *
	 * @param around the innermost class around that one, or null
	 * @return null when an anonymous class inherits it, which has no name to refer to
	 */
	@Nullable Var qualified(Var field, @Nullable NestedClass around) {
		if (this.expressionCreator.isInheritedByAnonymousClass(field)) {
			return null;
		}
		NestedClass owner = around;
		while (owner != null && !owner.hidesField(field.name())) {
			owner = owner.around();
		}
		String instance = owner != null ? owner.type().name() + ".this" : field.kind() == Var.Kind.STATIC_FIELD ? this.className : this.className + ".this";
		// only the name of a static field can be a constant expression
		return field.withName(instance + "." + field.name(), field.finalType() == FinalType.CONSTANT && field.kind() == Var.Kind.FIELD ? FinalType.FINAL : field.finalType());
	}

	/**
	 * What the code being generated can put in front of the name of this field, null for nothing.
	 */
	@Nullable String fieldOwner(Var field) {
		if (this.members.isField(field)) {
			return field.name().contains(".") ? null : field.kind() == Var.Kind.STATIC_FIELD ? this.className : this.outerInstance();
		}
		if (field.name().contains(".") || field.kind() == Var.Kind.STATIC_FIELD || this.expressionCreator.isInheritedByAnonymousClass(field)) {
			return null;
		}
		List<NestedClass> instances = this.nestedInstances();
		for (int i = 0; i < instances.size(); i++) {
			if (instances.get(i).hidesField(field.name())) {
				StringBuilder out = new StringBuilder();
				this.enclosingInstances().get(i).javaLike(out);
				return out.toString();
			}
		}
		return null;
	}

	/**
	 * Gives some variables in the source of this class the name of another one.
	 */
	String reuseNames(String source) {
		return NameReuse.apply(source, new Random(this.random.nextLong()), () -> this.selector.maybe(Feature.NAME_REUSED));
	}

	List<NestedClass> classes() {
		return this.members.classes();
	}

	List<NestedClass> implementations() {
		return this.members.implementations();
	}

	NestedClass declaration(ClassType type) {
		return this.members.declaration(type);
	}

	/**
	 * Whether the code being generated has an instance of the generated class itself.
	 */
	boolean hasOuterInstance() {
		return this.nested == null ? !this.inStatic : !this.nested.isStatic();
	}

	/**
	 * How the code being generated refers to that instance.
	 */
	String outerInstance() {
		return this.nested == null && !this.expressionCreator.isInAnonymousClass() ? "this" : this.className + ".this";
	}

	/**
	 * The instance of the nested class that the code being generated is in, null without one.
	 */
	@Nullable ThisExpression self() {
		return this.nested == null || this.inStatic ? null : new ThisExpression(this.nested.type(), this.expressionCreator.isInAnonymousClass());
	}

	/**
	 * That one and those of the classes around it.
	 */
	List<ThisExpression> enclosingInstances() {
		return this.nestedInstances().stream()
			.map(declaration -> declaration == this.nested ? this.self() : new ThisExpression(declaration.type(), true)).toList();
	}

	/**
	 * The instance that an unqualified call of this method of a nested class is of.
	 */
	ThisExpression receiver(Members.Method method) {
		return this.enclosingInstances().get(this.nestedInstances().stream().map(declaration -> declaration.hidesMethod(method.name())).toList().indexOf(true));
	}

	/**
	 * To use the members of its superclass and the interfaces it implements.
	 */
	List<SuperExpression> supertypes() {
		List<SuperExpression> out = new ArrayList<>();
		if (this.self() != null) {
			boolean anonymous = this.expressionCreator.isInAnonymousClass();
			for (ClassType type : this.nested.type().supertypes()) {
				if (!type.isInterface()) {
					out.add(new SuperExpression(type, anonymous ? this.nested.type().name() : null));
				} else if (!anonymous) {
					out.add(new SuperExpression(type, type.name()));
				}
			}
		}
		return out;
	}

	/**
	 * Whether a nested class around the code being generated has a method with the same name as one of the generated class.
	 */
	boolean isMethodHidden(String name) {
		return Stream.iterate(this.innermostClass(), Objects::nonNull, NestedClass::around).anyMatch(declaration -> declaration.hidesMethod(name));
	}

	private Members.Field createField() {
		NestedClass owner = this.chooseClassForStatic();
		boolean constant = this.selector.maybe(Feature.CONSTANT);
		boolean isStatic = owner != null || (constant ? this.random.nextInt(4) != 0 : this.random.nextInt(3) == 0);
		this.inStatic = isStatic;
		Type type = !constant ? this.typeCreator.createType() : this.random.nextInt(3) == 0 ? BasicType.STRING : this.typeCreator.createPrimitiveType();
		// a function that can be replaced could end up calling itself
		boolean fixed = FunctionalType.isIn(type);
		boolean isFinal = constant || !fixed && this.selector.maybe(Feature.FINAL);
		Expression initializer = !fixed && !isFinal && this.random.nextInt(4) == 0 ? null
			: this.createFieldInitializer(type, constant, isStatic, owner);
		FinalType finalType = fixed ? FinalType.IMPLICIT_FINAL : !isFinal ? FinalType.NOT_FINAL : isConstant(type, initializer) ? FinalType.CONSTANT : FinalType.FINAL;
		String name = (owner == null ? "field" : STATIC_MEMBER) + (this.members.fieldCount() + 1);
		Var var = new Var(owner == null ? name : owner.type().name() + "." + name, type, finalType, isStatic ? Var.Kind.STATIC_FIELD : Var.Kind.FIELD)
			.withConstantValue(finalType == FinalType.CONSTANT ? ConstantValue.of(type, initializer) : null);
		return new Members.Field(owner == null ? null : owner.type(), name, var, initializer);
	}

	/**
	 * @param constant whether it has to be a constant expression
	 * @param owner    the nested class the static field is in, or null
	 */
	private Expression createFieldInitializer(Type type, boolean constant, boolean isStatic, @Nullable NestedClass owner) {
		this.around = owner;
		try {
			VarsEntry vars = (isStatic ? this.visibleStaticFields() : this.members.visibleFields(false)).freeze();
			return constant ? this.expressionCreator.createConstant(type, vars) : this.expressionCreator.createFieldInitializer(type, vars);
		} finally {
			this.around = null;
		}
	}

	/**
	 * A method without its body.
	 */
	private Members.Method declareMethod() {
		try (var ignored = this.selector.enter(Feature.METHOD)) {
			Type owner = this.chooseOwner();
			boolean isStatic = owner != null || this.random.nextInt(3) == 0;
			List<TypeVariable> typeParameters = this.createTypeParameters(Feature.METHOD_GENERIC);
			this.typeCreator.setTypeVariables(typeParameters);
			List<Members.Method> similar = this.members.methods().stream()
				.filter(method -> Objects.equals(method.owner(), owner) && this.members.overloads(method.name()).stream().allMatch(Overloads::isSupported)).toList();
			Members.Method overloaded = !similar.isEmpty() && this.selector.maybe(Feature.METHOD_OVERLOAD) ? similar.get(this.random.nextInt(similar.size())) : null;
			List<Type> types = overloaded == null ? this.createParameterTypes(typeParameters) : this.createOverload(overloaded, this.members.overloads(overloaded.name()), typeParameters);
			boolean varargs;
			if (overloaded == null) {
				varargs = this.maybeAddVarargs(types);
			} else {
				varargs = !types.isEmpty() && types.get(types.size() - 1) instanceof ArrayType && this.selector.maybe(Feature.METHOD_VARARGS);
			}
			Type returnType = this.random.nextInt(4) == 0 ? null
				: !typeParameters.isEmpty() && this.random.nextInt(3) == 0 ? typeParameters.get(this.random.nextInt(typeParameters.size()))
				: this.typeCreator.createType();
			int depthIndex = overloaded == null && this.selector.maybe(Feature.RECURSION) ? types.indexOf(BasicType.RANDOM) + 1 : -1;
			if (depthIndex >= 0) {
				types.add(depthIndex, PrimitiveTypes.INT);
			}
			List<Var> parameters = new ArrayList<>(this.createParameters(types));
			if (depthIndex >= 0) {
				parameters.set(depthIndex, new Var(Recursion.DEPTH_PARAMETER, PrimitiveTypes.INT, FinalType.IMPLICIT_FINAL));
			}
			String name = overloaded == null ? (owner instanceof ClassType declared && !declared.isInterface() ? STATIC_MEMBER : "method") + (this.members.methodCount() + 1) : overloaded.name();
			return new Members.Method(owner, name, isStatic, typeParameters, parameters, varargs, returnType, this.chooseThrown());
		} finally {
			this.typeCreator.setTypeVariables(List.of());
		}
	}

	/**
	 * A record, class or interface for a static method, null for the generated class itself.
	 */
	private @Nullable Type chooseOwner() {
		List<RecordType> records = this.members.records();
		if (!records.isEmpty() && this.selector.maybe(Feature.RECORD_METHOD)) {
			return records.get(this.random.nextInt(records.size()));
		}
		if (this.chooseClassForStatic() instanceof NestedClass declaration) {
			return declaration.type();
		}
		List<ClassType> interfaces = this.members.classes().stream().filter(NestedClass::isInterface).map(NestedClass::type).toList();
		return !interfaces.isEmpty() && this.selector.maybe(Feature.INTERFACE_STATIC) ? interfaces.get(this.random.nextInt(interfaces.size())) : null;
	}

	/**
	 * The class for a static field or method, null for none.
	 */
	private @Nullable NestedClass chooseClassForStatic() {
		List<NestedClass> classes = this.members.classes().stream().filter(this::canHaveStatic).toList();
		return !classes.isEmpty() && this.selector.maybe(Feature.CLASS_STATIC) ? classes.get(this.random.nextInt(classes.size())) : null;
	}

	/**
	 * An inner class only can from Java 16.
	 */
	private boolean canHaveStatic(NestedClass declaration) {
		return !declaration.isInterface() && (!declaration.isInner() || this.config.javaVersion() >= 16);
	}

	/**
	 * @return whether it added a last parameter for them
	 */
	boolean maybeAddVarargs(List<Type> types) {
		boolean varargs = this.selector.maybe(Feature.METHOD_VARARGS);
		if (varargs) {
			types.add(ArrayType.ofDepth(this.typeCreator.createElementType(), 1));
		}
		return varargs;
	}

	List<Var> createParameters(List<Type> types) {
		VarsEntry names = new VarsEntry();
		return types.stream().map(type -> type == BasicType.RANDOM
			? new Var(RANDOM_PARAMETER, type, FinalType.IMPLICIT_FINAL)
			: new Var(names.nextName(), type, this.chooseFinal())).toList();
	}

	List<Type> createParameterTypes(List<TypeVariable> typeParameters) {
		List<Type> out = new ArrayList<>();
		if (this.random.nextInt(4) != 0) {
			out.add(BasicType.RANDOM);
		}
		out.addAll(typeParameters);
		for (int i = this.random.nextInt(4); i > 0; i--) {
			out.add(this.typeCreator.createType());
		}
		return out;
	}

	/**
	 * The parameters of a method with some of them changed, so that calls of either can be close to selecting the other.
	 *
	 * @param others the methods it can't clash with
	 */
	private List<Type> createOverload(Members.Method overloaded, List<Members.Method> others, List<TypeVariable> typeParameters) {
		List<Type> out = new ArrayList<>();
		for (Var parameter : overloaded.parameters()) {
			// a type variable of the other method doesn't exist here
			boolean change = parameter.type() instanceof TypeVariable || parameter.type() != BasicType.RANDOM && this.random.nextBoolean();
			out.add(change ? this.typeCreator.createOverloadedType() : parameter.type());
		}
		int first = out.indexOf(BasicType.RANDOM) + 1;
		for (int i = 0; i < typeParameters.size(); i++) {
			if (first + i < out.size()) {
				out.set(first + i, typeParameters.get(i));
			} else {
				out.add(typeParameters.get(i));
			}
		}
		this.avoidClash(out, others);
		return out;
	}

	private void avoidClash(List<Type> types, List<Members.Method> others) {
		while (others.stream().anyMatch(other -> Overloads.clash(types, other.parameters().stream().map(Var::type).toList()))) {
			types.add(this.typeCreator.createOverloadedType());
		}
	}

	private Scope createBody(Members.Method method) {
		this.exceptions.enter(method.thrown());
		try (var ignored = this.selector.enter(Feature.METHOD)) {
			this.inStatic = method.isStatic();
			this.around = method.owner() instanceof ClassType owner ? this.members.declaration(owner) : null;
			this.typeCreator.setTypeVariables(method.typeParameters());
			VarsEntry root = this.inStatic ? this.visibleStaticFields() : this.members.visibleFields(false);
			method.parameters().forEach(parameter -> root.create(parameter, true));
			root.freeze();
			Params params = this.params(this.config.size() * METHOD_SIZE);
			Context context = new Context(this.typeCreator, this.expressionCreator, this.selector, params, true, method.returnType());
			Var depth = Recursion.depthOf(method);
			IfStatement guard = depth != null && this.random.nextInt(4) != 0 ? this.createDepthGuard(depth, method.returnType(), root) : null;
			this.recursion = depth == null ? null : new Recursion(depth, guard != null);
			Scope body = this.createScope(method.returnType() == null && this.random.nextBoolean(), false, context, params, root);
			return guard == null ? body : new Scope(Stream.concat(Stream.of(guard), body.statements().stream()).toList(), body.varsEntry(), body.breakOuts());
		} finally {
			this.recursion = null;
			this.exceptions.exit();
			this.around = null;
			this.typeCreator.setTypeVariables(List.of());
		}
	}

	/**
	 * Whether the code being generated is before or in {@code this(...)} or {@code super(...)}.
	 */
	boolean inConstructorCall() {
		return this.nested != null && this.inStatic;
	}

	boolean inCompactConstructor() {
		return this.inCompactConstructor;
	}

	String className() {
		return this.className;
	}

	/**
	 * The methods that the code being generated can call.
	 */
	/**
	 * {@code if (depth <= 0) return 3;}
	 */
	private IfStatement createDepthGuard(Var depth, @Nullable Type returnType, VarsEntry vars) {
		SimpleSingleNoFallThroughStatement end = this.random.nextInt(6) == 0 && this.selector.canChoose(Feature.THROW)
			? new Throw(new NewExpression(new BasicType("IllegalStateException"), List.of()), vars)
			: new Return(vars, returnType == null ? null : this.expressionCreator.createExpression(returnType, vars, 1));
		return new IfStatement(this.expressionCreator.createDepthCondition(depth, false), end, null, vars, List.of());
	}

	/**
	 * For a call in the body of a recursive method, null where there can't be one.
	 */
	@Nullable Recursion recursion(VarsEntry vars) {
		if (this.recursion == null) {
			return null;
		}
		// a local record doesn't have the depth
		boolean direct = vars.vars.containsKey(this.recursion.depth()) && this.nested == null && !this.isIsolated() && !this.expressionCreator.isInAnyLambda() && !this.expressionCreator.isInAnonymousClass();
		return direct && this.recursion.canCall() ? this.recursion : null;
	}

	/**
	 * The smaller depth of a call in a recursive method is based on this one. Null for a call from other code, which decides it.
	 */
	@Nullable Var depthAround(Members.Method method) {
		return this.members.callable(false).contains(method) ? null : this.recursion.depth();
	}

	List<Members.Method> recursiveMethods(VarsEntry vars) {
		return this.recursion(vars) == null ? List.of() : this.members.recursive(!this.hasOuterInstance());
	}

	List<Members.Method> callableMethods() {
		if (this.isIsolated()) {
			return List.of();
		}
		List<Members.Method> out = new ArrayList<>(this.members.callable(!this.hasOuterInstance()));
		for (NestedClass declaration : this.nestedInstances()) {
			for (Members.Method method : declaration.callableOn(declaration.type())) {
				boolean hidden = NestedClass.OBJECT_METHODS.contains(method.name()) || Stream.iterate(this.nested, inner -> inner != declaration, NestedClass::around).anyMatch(inner -> inner.hidesMethod(method.name()));
				if (!hidden) {
					out.add(method);
				}
			}
		}
		return out;
	}

	List<Members.Method> overloads(Members.Method method) {
		return this.members.overloads(method.name());
	}

	// an instance method in the same class can't have the name of a static one
	private static final String STATIC_MEMBER = "static";
	public static final String RANDOM_PARAMETER = "rnd";
	private static final String REMAINING_FIELD = "remaining";

	private int poisson(double size) {
		return poisson(size, this.random);
	}

	public static int poisson(double size, RandomGenerator randomGenerator) {
		int res = 0;
		double p = 1;
		double l = Math.exp(-size);
		while ((p *= randomGenerator.nextDouble()) >= l) {
			res++;
		}
		return res;
	}
}
