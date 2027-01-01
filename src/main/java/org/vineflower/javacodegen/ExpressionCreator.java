package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.creating.SealedCases;
import org.vineflower.javacodegen.expression.*;
import org.vineflower.javacodegen.statement.Scope;
import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.statement.VarDefStatement;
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
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;
import org.vineflower.javacodegen.types.WildcardType;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarState;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;

public class ExpressionCreator {
	// a component of a sealed interface can be a record with such a component again
	private static final int MAX_NESTED_BINDINGS = 6;
	private static final int MAX_ANONYMOUS_MEMBERS = 2;
	private static final int DEFAULT_DEPTH = 3;
	// Bodies of lambdas and switch expressions inside each other; deeper ones aren't generated.
	private static final int MAX_BODY_NESTING = 2;
	private static final double BODY_SIZE = 1.5;
	private static final List<PrimitiveTypes> NUMERIC_TYPES = List.of(
		PrimitiveTypes.BYTE, PrimitiveTypes.CHAR, PrimitiveTypes.SHORT, PrimitiveTypes.INT,
		PrimitiveTypes.LONG, PrimitiveTypes.FLOAT, PrimitiveTypes.DOUBLE);
	private static final List<PrimitiveTypes> INTEGRAL_TYPES = List.of(
		PrimitiveTypes.BYTE, PrimitiveTypes.CHAR, PrimitiveTypes.SHORT, PrimitiveTypes.INT, PrimitiveTypes.LONG);
	private static final List<String> ELEMENT_TYPES_8 = List.of(
		"TYPE", "FIELD", "METHOD", "PARAMETER", "CONSTRUCTOR", "LOCAL_VARIABLE", "ANNOTATION_TYPE", "PACKAGE",
		"TYPE_PARAMETER", "TYPE_USE");

	private final Random random;
	private final FeatureSelector selector;
	private final TypeCreator typeCreator;
	private final ListExpressions lists;
	private final Literals literals;
	private final ConstantExpressions constants;
	private final StringExpressions strings;
	private final StreamExpressions streams;
	private final MapExpressions maps;
	private final OptionalExpressions optionals;
	private final LibraryCalls library;
	private Creator creator;
	private ClassExpressions classes;
	private EnumExpressions enums;
	private InterfaceExpressions interfaces;
	private IteratorExpressions iterators;
	private int bodyNesting = 0;
	private int assignedLocals = 0;
	// how many calls of generated methods and constructors the code being generated is an argument of
	private int callNesting = 0;
	// For every lambda and anonymous class being generated, the variables it can see from outside.
	private final List<Set<Var>> lambdaOuterVars = new ArrayList<>();
	// identifies the lambda directly around the code being generated, null when that is a method
	private @Nullable Object lambda;
	private int lambdaNesting = 0;
	// the anonymous classes around the code being generated, innermost last
	private final List<AnonymousClass> anonymousClasses = new ArrayList<>();
	// of the anonymous classes around the code, also when it's in a local class in one
	private final List<NestedClass> anonymousSuperclasses = new ArrayList<>();
	private final Set<Var> inheritedByAnonymousClasses = new HashSet<>();

	public ExpressionCreator(Random random, FeatureSelector selector, TypeCreator typeCreator) {
		this.random = random;
		this.selector = selector;
		this.typeCreator = typeCreator;
		this.lists = new ListExpressions(random, selector, typeCreator, this);
		this.literals = new Literals(random, selector);
		this.constants = new ConstantExpressions(random, selector, this.literals);
		this.strings = new StringExpressions(random, typeCreator, this);
		this.library = new LibraryCalls(random, typeCreator, this);
		this.streams = new StreamExpressions(random, selector, typeCreator, this);
		this.maps = new MapExpressions(random, this);
		this.optionals = new OptionalExpressions(random, this);
	}

	void setCreator(Creator creator) {
		this.creator = creator;
		this.classes = new ClassExpressions(this.random, this.selector, this.typeCreator, this, creator);
		this.enums = new EnumExpressions(this, creator);
		this.interfaces = new InterfaceExpressions(this.random, creator);
		this.iterators = new IteratorExpressions(this, this.classes, this.typeCreator, creator);
	}

	public Random getRandom() {
		return this.random;
	}

	public int javaVersion() {
		return this.selector.config().javaVersion();
	}

	// ---- variables

	/**
	 * For a concatenation. An element of a {@code List<? extends String>} isn't exactly a String, so javac only
	 * concatenates it to a String.
	 */
	static Expression leftOperand(Expression string) {
		return hasCapturedType(string) ? new CastExpression(BasicType.STRING, string) : string;
	}

	/**
	 * Whether it can be an element of a list like {@code List<? extends String>}.
	 */
	static boolean hasCapturedType(Expression value) {
		return Boxing.anyResult(value, result -> result instanceof InstanceMethodInvocationExpression call && WildcardType.isIn(call.instance().type()));
	}

	/**
	 * Every read of a variable goes through here, so captures by lambdas are tracked.
	 */
	public Expression read(Var var) {
		for (Set<Var> outer : this.lambdaOuterVars) {
			if (outer.contains(var)) {
				var.markCaptured();
			}
		}
		return new VariableExpression(this.maybeQualified(var));
	}

	public boolean canModify(Var var) {
		if (var.isField() && this.selector.isInside(Frame.GUARD)) {
			// a guard can only assign variables it declares itself
			return false;
		}
		return var.canModify() && (var.isField() || this.lambdaOuterVars.stream().noneMatch(outer -> outer.contains(var)));
	}

	/**
	 * @param otherwise when it isn't declared final
	 */
	public FinalType chooseFinal(FinalType otherwise) {
		return this.selector.maybe(Feature.FINAL) ? FinalType.FINAL : otherwise;
	}

	/**
	 * How many times the code generated so far assigns a local.
	 */
	public int assignedLocals() {
		return this.assignedLocals;
	}

	/**
	 * Adds the pattern variables that are in scope where the condition is known to have this result.
	 */
	public VarsEntry withBindings(VarsEntry vars, boolean result, Expression condition) {
		return this.selector.canChoose(Feature.INSTANCEOF_SCOPE) ? vars.with(Bindings.when(result, condition)) : vars;
	}

	private Expression modify(Var var) {
		if (!var.isField()) {
			this.assignedLocals++;
		}
		var.markModified();
		return new VariableExpression(this.maybeQualified(var));
	}

	private Var maybeQualified(Var var) {
		if (!var.isField()) {
			return var;
		}
		String owner = this.creator.fieldOwner(var);
		if (owner == null || !this.selector.maybe(Feature.FIELD_QUALIFIED)) {
			return var;
		}
		// only a simple name or one of a static field can be a constant expression (JLS 15.29)
		FinalType finalType = var.finalType() == FinalType.CONSTANT && var.kind() == Var.Kind.FIELD ? FinalType.FINAL : var.finalType();
		return var.withName(owner + "." + var.name(), finalType);
	}

	public static List<Var> readable(VarsEntry vars, Predicate<Type> type) {
		List<Var> out = new ArrayList<>();
		if (vars != null) {
			for (Map.Entry<Var, VarState> entry : vars.vars.entrySet()) {
				if (entry.getValue().isDefiniteAssigned() && type.test(entry.getKey().type())) {
					out.add(entry.getKey());
				}
			}
		}
		return out;
	}

	/**
	 * The primitive type a variable of this type can be used as. Boxed types only count when they can be
	 * generated, so pattern bindings aren't unboxed otherwise.
	 */
	private @Nullable PrimitiveTypes usableAs(Type type) {
		return this.selector.canChoose(Feature.BOXED) ? PrimitiveTypes.unboxed(type) : type instanceof PrimitiveTypes p ? p : null;
	}

	/**
	 * @param from null for void
	 */
	private boolean isUsableAs(@Nullable Type from, Type to) {
		return to.equals(from) || to instanceof PrimitiveTypes && from != null && this.usableAs(from) == to;
	}

	<T> T pick(List<T> list) {
		return list.get(this.random.nextInt(list.size()));
	}

	// ---- value expressions

	/**
	 * A small value: an exception in an initializer ends the whole run.
	 */
	Expression createFieldInitializer(Type type, VarsEntry vars) {
		return this.createExpression(type, vars, this.random.nextInt(2), true);
	}

	public Expression createExpression(Type type, VarsEntry vars) {
		return this.createExpression(type, vars, DEFAULT_DEPTH);
	}

	/**
	 * What a throw statement throws.
	 */
	Expression createThrown(VarsEntry vars) {
		Expression out = this.createException(vars);
		this.creator.exceptions().record(List.of(out.type()));
		return out;
	}

	private Expression createException(VarsEntry vars) {
		CheckedExceptions exceptions = this.creator.exceptions();
		// javac knows that a parameter of type Exception or Throwable has an unchecked exception here, but only in the catch clause itself
		List<Var> variables = readable(vars, t -> CheckedExceptions.isException(t) && exceptions.allows(t));
		if (!variables.isEmpty() && this.selector.maybe(Feature.THROW_VARIABLE)) {
			return this.read(this.pick(variables));
		}
		List<Supplier<Expression>> own = this.classes.exceptions(BasicType.THROWABLE, exceptions::allows, vars, DEFAULT_DEPTH - 1);
		if (!own.isEmpty() && this.selector.maybe(Feature.EXCEPTION_USED)) {
			return this.pick(own).get();
		}
		List<BasicType> checked = BasicType.CHECKED_EXCEPTIONS.stream().filter(exceptions::allows).toList();
		if (!checked.isEmpty() && this.selector.maybe(Feature.EXCEPTION_CHECKED)) {
			return new NewExpression(this.pick(checked), List.of());
		}
		int i = this.random.nextInt(BasicType.UNRELATED_EXCEPTIONS.size() + 1);
		return new NewExpression(i == 0 ? BasicType.RUNTIME_EXCEPTION : BasicType.UNRELATED_EXCEPTIONS.get(i - 1), List.of());
	}

	/**
	 * The value of a declaration, assignment or return, where javac infers type arguments from the type it goes to.
	 */
	public Expression createAssigned(Type type, VarsEntry vars) {
		return this.createExpression(type, vars, DEFAULT_DEPTH, true);
	}

	/**
	 * An object that a synchronized statement locks, null when that has to be another one.
	 */
	@Nullable Expression createLock(VarsEntry vars) {
		List<Var> references = readable(vars, t -> !(t instanceof PrimitiveTypes));
		if (!references.isEmpty() && this.random.nextBoolean()) {
			return this.read(this.pick(references));
		}
		Set<Type> thrown = this.creator.exceptions().mark();
		Expression value = this.createExpression(BasicType.OBJECT, vars, DEFAULT_DEPTH - 1);
		Expression uncast = value;
		while (uncast instanceof CastExpression cast) {
			uncast = cast.expression();
		}
		if (!Boxing.anyResult(uncast, result -> result.type() != PrimitiveTypes.BOOLEAN)) {
			// javac crashes on a condition like a && b as the lock when there's a try in the body
			this.creator.exceptions().reset(thrown);
			return null;
		}
		return new CastExpression(BasicType.OBJECT, value);
	}

	/**
	 * Whether a list of these can be sorted without a Comparator.
	 */
	boolean isSortable(Type type) {
		return type instanceof PrimitiveTypes.Boxed || type == BasicType.STRING || EnumType.isEnum(type)
			|| type instanceof TypeVariable variable && variable.bound().isComparable()
			|| ClassType.of(type) instanceof ClassType declared && declared.isComparable() && !this.creator.isIsolated() && this.creator.canCallAll(declared, List.of(NestedClass.COMPARE_TO));
	}

	/**
	 * The functions in a stream need room for their bodies. With streams in those too the size would grow exponentially.
	 */
	private boolean canStream() {
		return !this.selector.isInside(Feature.STREAM) && this.canPassFunctions();
	}

	/**
	 * Likewise for the functions passed to maps and Optionals.
	 */
	private boolean canPassFunctions() {
		long calls = this.selector.frames().stream().filter(keys -> keys.contains(Feature.MAP_CALL.key()) || keys.contains(Feature.OPTIONAL_CALL.key())).count();
		// one of them can be the call that the function is for
		return calls <= 1 && this.bodyNesting < MAX_BODY_NESTING
			&& this.selector.canChoose(Feature.LAMBDA_VALUE, Feature.METHOD_REFERENCE);
	}

	/**
	 * A list that something is called on, which doesn't tell javac the type.
	 */
	Expression createUntyped(ListType type, VarsEntry vars, int depth) {
		return this.lists.create(type, vars, depth, false);
	}

	/**
	 * The entries, keys or values of a map.
	 *
	 * @param elementTypes receives the type of the elements
	 */
	public Expression createMapView(VarsEntry vars, List<Type> elementTypes) {
		List<Var> maps = readable(vars, MapType.class::isInstance);
		return this.maps.view(maps.isEmpty() || this.random.nextInt(6) == 0
			? this.maps.create(this.typeCreator.createMapType(), vars, DEFAULT_DEPTH - 1, false) : this.read(this.pick(maps)), elementTypes);
	}

	/**
	 * A list for a for-each, which doesn't tell javac the type.
	 */
	public Expression createListToIterate(ListType type, VarsEntry vars) {
		return this.lists.create(type, vars, DEFAULT_DEPTH - 1, false);
	}

	public Expression buildCondition(VarsEntry vars) {
		return this.createExpression(PrimitiveTypes.BOOLEAN, vars);
	}

	/**
	 * A condition that isn't a constant expression, as a constant would make the loop body or
	 * the code after it unreachable.
	 */
	public Expression buildLoopCondition(VarsEntry vars) {
		return this.nonConstantCondition(vars, DEFAULT_DEPTH)
			.orElseThrow(() -> new GenerationRejected("Only constant loop conditions"));
	}

	private Optional<Expression> nonConstantCondition(VarsEntry vars, int depth) {
		Set<Type> thrown = this.creator.exceptions().mark();
		for (int attempt = 0; attempt < 5; attempt++) {
			Expression condition = this.createExpression(PrimitiveTypes.BOOLEAN, vars, depth);
			if (!mayBeDecidedByJavac(condition)) {
				return Optional.of(condition);
			}
			this.creator.exceptions().reset(thrown);
		}
		return readable(vars, BasicType.RANDOM::equals).stream().findFirst()
			.map(random -> this.randomInput(PrimitiveTypes.BOOLEAN, random));
	}

	/**
	 * Whether javac may compile this condition without a branch: a constant expression, or one where a
	 * constant operand of || or && can decide it, e.g. {@code 1 < 2 || rnd.nextBoolean()}. That isn't a
	 * constant expression for reachability, but the bytecode has no trace of the branch not taken.
	 */
	static boolean mayBeDecidedByJavac(Expression condition) {
		if (condition.isConstant()) {
			return true;
		}
		if (condition instanceof UnaryOperatorExpression unary && unary.operator() == UnaryOperatorExpression.Operator.NOT) {
			return mayBeDecidedByJavac(unary.inner());
		}
		if (condition instanceof BooleanBinaryOperatorExpression binary
			&& (binary.op() == BooleanBinaryOperatorExpression.Operator.ANDAND || binary.op() == BooleanBinaryOperatorExpression.Operator.OROR)) {
			return mayBeDecidedByJavac(binary.left()) || mayBeDecidedByJavac(binary.right());
		}
		return false;
	}

	Expression createExpression(Type type, VarsEntry vars, int depth) {
		return this.createExpression(type, vars, depth, false);
	}

	private Expression createExpression(Type type, VarsEntry vars, int depth, boolean assigned) {
		Options options = new Options();
		List<Var> sameType = readable(vars, type::equals);
		if (!sameType.isEmpty()) {
			options.add(2, () -> this.readMaybeIncrementing(this.pick(sameType)));
		}
		List<Var> contained = readable(vars, t -> Type.isContainedIn(t, type));
		if (!contained.isEmpty()) {
			options.add(1, () -> this.read(this.pick(contained)));
		}

		if (type instanceof PrimitiveTypes primitive) {
			this.primitiveOptions(primitive, vars, depth, options);
		} else if (type instanceof PrimitiveTypes.Boxed boxed) {
			options.add(1, () -> new StaticMethodInvocationExpression(
				boxed, "valueOf", List.of(this.createExpression(boxed.type(), vars, depth - 1)), boxed));
			if (this.selector.canChoose(Feature.BOXED)) {
				options.add(2, () -> this.createExpression(boxed.type(), vars, depth - 1));
				options.add(0.1, () -> new LiteralExpression(boxed, null));
			}
		} else if (type instanceof ArrayType array) {
			options.add(2, () -> this.createEmptyArray(array, vars, depth));
			if (!sameType.isEmpty()) {
				options.add(Feature.ARRAY_CLONE, () -> new InstanceMethodInvocationExpression(this.read(this.pick(sameType)), "clone", List.of(), array));
			}
			options.add(0.1, () -> new LiteralExpression(array, null));
			if (array.componentType() instanceof EnumType constants) {
				options.add(1, () -> enumValues(constants));
			}
			if (depth > 0) {
				options.add(Feature.ARRAY_INITIALIZER, () -> {
					List<Expression> elements = new ArrayList<>();
					for (int i = this.random.nextInt(5); i > 0; i--) {
						elements.add(this.createExpression(array.componentType(), vars, depth - 1));
					}
					return new ArrayInitializerExpression(array, elements);
				});
			}
		} else if (type == BasicType.STRING) {
			options.add(1, () -> this.literals.createStringExpression(3));
			if (depth > 0) {
				options.add(Feature.CONCAT, () -> new BinaryOperatorExpression(
					leftOperand(this.createExpression(type, vars, depth - 1)),
					this.createExpression(this.randomPrintablePrimitiveOrString(), vars, depth - 1),
					BinaryOperatorExpression.Operator.ADD, type));
				options.add(Feature.CLASS_LITERAL, () -> new InstanceMethodInvocationExpression(
					this.createClassLiteral(), this.random.nextBoolean() ? "getName" : "getSimpleName", List.of(), type));
				options.add(Feature.STRING_BUILDER, () -> this.strings.build(vars, depth));
				List<Var> described = readable(vars, t -> isDescribed(t) && this.creator.isPrintable(t) && this.canCallObjectMethods(t));
				if (!described.isEmpty()) {
					options.add(Feature.OBJECT_TEXT, () -> this.strings.describe(this.read(this.pick(described)), vars, depth));
				}
				options.add(0.3, () -> {
					PrimitiveTypes from = this.typeCreator.createPrimitiveType();
					Expression argument = Boxing.overloadedArgument(from, this.createExpression(from, vars, depth - 1));
					return new StaticMethodInvocationExpression(BasicType.STRING, "valueOf", List.of(argument), type);
				});
			}
		} else if (type instanceof IterableType iterator) {
			options.add(2, () -> this.pick(this.iterators.iterators(iterator, vars, depth)).get());
		} else if (EnumType.isEnum(type)) {
			options.add(1, () -> this.createEnumConstant(type));
			options.add(0.05, () -> new LiteralExpression(type, null));
			if (type instanceof EnumType) {
				options.add(0.2, () -> new ArrayAccessExpression(enumValues(type), this.createIndex(vars)));
			}
		} else if (type == BasicType.OBJECT) {
			options.add(0.5, () -> new LiteralExpression(type, null));
			options.add(0.3, () -> new NewExpression(type, List.of()));
			options.add(Feature.CLASS_LITERAL, this::createClassLiteral);
			if (depth > 0 && !this.creator.records().isEmpty()) {
				options.add(1, () -> {
					RecordType record = this.typeCreator.withTypeArguments(this.pick(this.creator.records()));
					// an Object doesn't tell javac the type arguments
					return record.isGeneric() ? this.createRecord(record, vars, depth - 1, false) : this.createExpression(record, vars, depth - 1);
				});
			}
			List<ClassType> creatable = this.classes.creatable();
			if (depth > 0 && !creatable.isEmpty()) {
				options.add(1, () -> {
					ClassType created = this.typeCreator.withTypeArguments(this.pick(creatable));
					List<MethodInstance> constructors = this.classes.constructors(created, vars);
					return constructors.isEmpty() ? new LiteralExpression(type, null) : this.classes.create(created, constructors, vars, depth - 1, false);
				});
			}
			if (!this.creator.enums().isEmpty()) {
				options.add(0.5, () -> this.createEnumConstant(this.pick(this.creator.enums())));
			}
			List<Var> generic = readable(vars, TypeVariable.class::isInstance);
			if (!generic.isEmpty()) {
				options.add(0.5, () -> this.read(this.pick(generic)));
			}
			if (depth > 0 && this.selector.canChoose(Feature.CAST_OBJECT)) {
				options.add(Feature.CAST, () -> {
					this.selector.force(Feature.CAST_OBJECT);
					return new CastExpression(type, this.createExpression(this.randomPrintablePrimitiveOrString(), vars, depth - 1));
				});
			}
			options.add(Feature.NUMBER, () -> this.random.nextInt(3) == 0
				? this.createExpression(PrimitiveTypes.CHAR, vars, depth - 1)
				: this.createExpression(BasicType.NUMBER, vars, depth));
		} else if (type == BasicType.NUMBER) {
			// without a cast, so the types of all results of a ternary or switch decide what gets boxed
			options.add(Feature.NUMBER, () -> this.createExpression(
				this.pick(NUMERIC_TYPES.stream().filter(numeric -> numeric != PrimitiveTypes.CHAR).toList()), vars, depth - 1));
			options.add(0.1, () -> new LiteralExpression(type, null));
			List<Var> generic = readable(vars, t -> t instanceof TypeVariable && Type.isNumber(t));
			if (!generic.isEmpty()) {
				options.add(1, () -> this.read(this.pick(generic)));
			}
		} else if (type instanceof SealedType sealed) {
			// without room for more values in it, only those that don't need another one of the interface
			List<Type> members = sealed.implementations().stream()
				.filter(member -> depth > 0 || !SealedType.isNeededFor(member))
				// not in the members of records
				.filter(member -> this.creator.isSealedUsable() || !(member instanceof RecordType)).toList();
			if (!members.isEmpty()) {
				options.add(2, () -> this.createExpression(this.pick(members), vars, depth - 1));
			}
			options.add(0.1, () -> new LiteralExpression(type, null));
			List<Var> implementing = readable(vars, t -> type.equals(SealedType.parentOf(t)));
			if (!implementing.isEmpty()) {
				options.add(1, () -> this.read(this.pick(implementing)));
			}
		} else if (type instanceof RecordType record) {
			options.add(2, () -> this.createRecord(record, vars, depth, true));
			options.add(0.1, () -> new LiteralExpression(record, null));
		} else if (type instanceof ClassType declared) {
			List<MethodInstance> constructors = this.classes.constructors(declared, vars);
			if (!constructors.isEmpty()) {
				options.add(depth > 0 ? 2 : 0.5, () -> this.classes.create(declared, constructors, vars, depth, true));
			}
			List<ThisExpression> instances = this.creator.enclosingInstances().stream().filter(self -> Type.isSubtype(self.type(), type)).toList();
			if (!instances.isEmpty()) {
				options.add(0.5, () -> this.pick(instances));
			}
			this.anonymousSubclassOption(declared, vars, depth, options, assigned);
			// a constructor of a subclass can take an instance of the superclass
			List<Supplier<Expression>> subclasses = depth > 0 ? this.classes.subclasses(declared, vars, depth) : List.of();
			if (!subclasses.isEmpty()) {
				options.add(1, () -> this.pick(subclasses).get());
			}
			List<Supplier<Expression>> implementing = this.implementing(declared, vars, depth);
			if (!implementing.isEmpty()) {
				options.add(1, () -> this.pick(implementing).get());
			}
			List<Var> narrower = readable(vars, t -> ClassType.of(t) instanceof ClassType other && other.isSubclassOf(type));
			if (!narrower.isEmpty()) {
				options.add(1, () -> this.read(this.pick(narrower)));
			}
			options.add(0.1, () -> new LiteralExpression(type, null));
			if (declared.isInterface()) {
				this.interfaceOptions(declared, vars, depth, options, assigned);
			}
		} else if (type instanceof FunctionalType functional) {
			this.functionOptions(functional, vars, depth, options, assigned);
		} else if (type instanceof ListType list) {
			options.add(2, () -> this.lists.create(list, vars, depth, true));
			options.add(0.1, () -> new LiteralExpression(list, null));
		} else if (type instanceof MapType map) {
			options.add(2, () -> this.maps.create(map, vars, depth, true));
			options.add(0.1, () -> new LiteralExpression(map, null));
		} else if (type instanceof OptionalType optional) {
			options.add(2, () -> this.optionals.create(optional, vars, depth));
			options.add(0.05, () -> new LiteralExpression(optional, null));
			List<Var> others = depth > 0 && this.canPassFunctions() ? readable(vars, OptionalType.class::isInstance) : List.of();
			if (!others.isEmpty()) {
				options.add(Feature.OPTIONAL_CALL, () -> this.optionals.derive(optional, this.pick(others), vars, depth));
			}
		} else if (type instanceof BasicType basic && basic.isException()) {
			options.add(1, () -> new NewExpression(
				basic == BasicType.THROWABLE || basic == BasicType.EXCEPTION || basic == BasicType.RUNTIME_EXCEPTION ? this.pick(BasicType.UNRELATED_EXCEPTIONS) : basic,
				List.of()));
			List<Supplier<Expression>> own = depth > 0 ? this.classes.exceptions(basic, vars, depth) : List.of();
			if (!own.isEmpty()) {
				options.add(1, () -> this.pick(own).get());
			}
		} else {
			options.add(1, () -> new LiteralExpression(type, null));
		}

		if (ClassType.of(type) instanceof ClassType declared) {
			List<Var> wider = readable(vars, declared::isSubclassOf);
			if (!wider.isEmpty()) {
				options.add(Feature.CAST, () -> new CastExpression(type, this.read(this.pick(wider))));
			}
		}

		List<Expression> components = this.componentsOf(readable(vars, RecordType.class::isInstance), type);
		if (!components.isEmpty()) {
			options.add(1, () -> this.pick(components));
		}
		List<Supplier<Expression>> enumProperties = this.enumPropertiesOf(readable(vars, EnumType::isEnum), type);
		this.creator.enums().forEach(declared -> declared.fields().stream().filter(field -> field.type().equals(type))
			.forEach(field -> enumProperties.add(() -> new FieldAccessExpression(this.createEnumConstant(declared), field.name(), type))));
		if (!enumProperties.isEmpty()) {
			options.add(0.5, () -> this.pick(enumProperties).get());
		}
		List<Var> constants = this.interfaces.constants(type);
		if (!constants.isEmpty()) {
			options.add(0.5, () -> new VariableExpression(this.pick(constants)));
		}
		if (this.creator.isSealedUsable()) {
			List<Var> receivers = readable(vars, t -> sealedMethod(t) instanceof SealedType.Method method && method.returnType().equals(type));
			if (!receivers.isEmpty()) {
				Var receiver = this.pick(receivers);
				options.add(1, () -> new InstanceMethodInvocationExpression(this.read(receiver), sealedMethod(receiver.type()).name(), List.of(), type));
			}
		}

		if (type == BasicType.STRING) {
			// not of an exception of the library: the JVM describes the code in the message of a NullPointerException
			List<Var> exceptions = readable(vars, t -> t instanceof ClassType declared && declared.isException());
			if (!exceptions.isEmpty()) {
				options.add(1, () -> new InstanceMethodInvocationExpression(this.read(this.pick(exceptions)), "getMessage", List.of(), type));
			}
		}

		List<Supplier<Expression>> memberFields = this.classes.fields(vars, t -> this.isUsableAs(t, type), false);
		if (!memberFields.isEmpty()) {
			options.add(1, () -> this.pick(memberFields).get());
		}

		List<Var> lists = readable(vars, t -> t instanceof ListType list && this.isUsableAs(list.readType(), type));
		if (!lists.isEmpty()) {
			options.add(0.5, () -> this.lists.get(this.pick(lists), vars));
		}

		List<Var> maps = readable(vars, t -> t instanceof MapType map && this.isUsableAs(map.value(), type));
		if (depth > 0 && !maps.isEmpty()) {
			options.add(Feature.MAP_CALL, () -> this.maps.value(this.pick(maps), vars, depth, this.canPassFunctions()));
		}
		List<Var> entries = readable(vars, t -> t instanceof EntryType entry && (this.isUsableAs(entry.key(), type) || this.isUsableAs(entry.value(), type)));
		if (!entries.isEmpty()) {
			options.add(1, () -> {
				Var entry = this.pick(entries);
				boolean key = this.isUsableAs(((EntryType) entry.type()).key(), type);
				boolean value = this.isUsableAs(((EntryType) entry.type()).value(), type);
				return this.maps.part(entry, key && (!value || this.random.nextBoolean()));
			});
		}
		List<Var> optionals = readable(vars, t -> t instanceof OptionalType optional && this.isUsableAs(optional.element(), type));
		if (!optionals.isEmpty()) {
			options.add(Feature.OPTIONAL_CALL, () -> this.optionals.value(this.read(this.pick(optionals)), vars, depth, this.canPassFunctions()));
		}
		List<Var> mapped = depth > 0 && TypeCreator.isValueTypeArgument(type) ? readable(vars, OptionalType.class::isInstance) : List.of();
		if (!mapped.isEmpty() && this.canPassFunctions()) {
			options.add(Feature.OPTIONAL_CALL, () -> this.optionals.value(this.optionals.derive(new OptionalType(type), this.pick(mapped), vars, depth), vars, depth, this.canPassFunctions()));
		}

		List<Var> iterators = readable(vars, t -> t instanceof IterableType iterator && this.isUsableAs(iterator.element(), type));
		if (!iterators.isEmpty()) {
			options.add(0.5, () -> IteratorExpressions.next(this.read(this.pick(iterators))));
		}

		if (depth > 0) {
			List<Var> functions = readable(vars, t -> t instanceof FunctionalType f && this.isUsableAs(f.returnType(), type));
			if (!functions.isEmpty()) {
				options.add(Feature.FUNCTIONAL_CALL, () -> this.callFunction(this.pick(functions), vars, depth));
			}
			List<MethodInstance> recursive = this.callableFor(type, this.creator.recursiveMethods(vars), vars);
			if (!recursive.isEmpty() && (this.creator.recursion(vars).isGuarded() || this.canCheckDepth(type))) {
				options.add(Feature.RECURSION_CALL, () -> this.createRecursiveCall(type, this.pick(recursive), vars, depth - 1));
			}
			List<MethodInstance> methods = this.callableFor(type, this.callableMethods(), vars);
			if (!methods.isEmpty()) {
				options.add(Feature.CALL, () -> {
					MethodInstance method = this.pick(methods);
					return this.createCall(method, vars, depth - 1, assigned && method.isInferredFrom(type) && this.selector.maybe(Feature.CALL_INFERRED));
				});
			}
			List<Supplier<Expression>> memberCalls = this.memberCalls(vars, returned -> this.isUsableAs(returned, type), depth - 1);
			if (!memberCalls.isEmpty()) {
				options.add(Feature.CALL, () -> this.pick(memberCalls).get());
			}
			if (StringExpressions.returns(type)) {
				options.add(Feature.STRING_CALL, () -> this.strings.call(type, vars, depth));
			}
			if (LibraryCalls.returns(type)) {
				options.add(Feature.LIBRARY_CALL, () -> this.library.create(type, vars, depth));
			}
			if (this.isSortable(type)) {
				options.add(Feature.LIBRARY_CALL, () -> this.lists.extreme(type, vars, depth));
			}
			if (this.canStream() && StreamExpressions.returns(type)) {
				options.add(Feature.STREAM, () -> this.streams.create(type, vars, depth));
			}
			options.add(Feature.TERNARY, () -> {
				Set<Type> thrown = this.creator.exceptions().mark();
				Expression condition = this.createExpression(PrimitiveTypes.BOOLEAN, vars, depth - 1);
				if (mayBeDecidedByJavac(condition) && !this.selector.maybe(Feature.TERNARY_CONSTANT)) {
					this.creator.exceptions().reset(thrown);
					Optional<Expression> other = this.nonConstantCondition(vars, depth - 1);
					if (other.isEmpty()) {
						return this.createExpression(type, vars, depth - 1);
					}
					condition = other.get();
				}
				// javac doesn't know the binding yet when it looks up the receiver of a method reference: "class vvv1"
				boolean function = type instanceof FunctionalType;
				VarsEntry trueVars = function ? vars : this.withBindings(vars, true, condition);
				VarsEntry falseVars = function ? vars : this.withBindings(vars, false, condition);
				return new TernaryExpression(condition,
					this.createExpression(type, trueVars, depth - 1), this.createExpression(type, falseVars, depth - 1), type);
			});
			this.inlineAssignOption(type, vars, depth, options);
			if (this.canSwitchOn(type)) {
				options.addBody(Feature.SWITCH_EXPRESSION, () -> this.createSwitchExpression(type, vars, depth));
			}
		}
		return options.pick();
	}

	/**
	 * @param typed whether the function goes somewhere that has this type, so javac can infer the type arguments of a class
	 */
	private void functionOptions(FunctionalType type, VarsEntry vars, int depth, Options options, boolean typed) {
		if (this.canNestAnonymousClass()) {
			options.addBody(Feature.ANONYMOUS, () -> this.createAnonymousClass(type, null, List.of(type), vars, depth, typed));
		}
		options.addBody(Feature.LAMBDA_VALUE, () -> this.maybeIntersection(type, this.createLambda(type, vars, depth)));
		List<Supplier<Expression>> references = this.methodReferences(type, vars, depth);
		if (!references.isEmpty()) {
			options.add(Feature.METHOD_REFERENCE, () -> {
				Expression reference = this.pick(references).get();
				return this.isFunctionInCall(type) ? reference : this.maybeIntersection(type, reference);
			});
		}
		options.add(0.1, () -> new LiteralExpression(type, null));
	}

	/**
	 * Values of a generated interface that are created on the spot. Existing code can call them, so they can't call that.
	 */
	private void interfaceOptions(ClassType type, VarsEntry vars, int depth, Options options, boolean typed) {
		FunctionalType function = this.interfaces.function(type);
		// in nested bodies the size would grow exponentially
		boolean several = this.bodyNesting == 0;
		if (this.canNestAnonymousClass() && (several || function != null) && !this.creator.extendsGenericAround(this.creator.declaration(type))) {
			options.addBody(Feature.ANONYMOUS, () -> this.isolated(() -> this.createAnonymousClass(type, null,
				several ? this.interfaces.implemented(type) : List.of(function), vars, depth, typed)));
		}
		if (function == null) {
			return;
		}
		options.addBody(Feature.LAMBDA_VALUE, () -> this.maybeCastFunction(type, this.isolated(() -> this.createLambda(function, vars, depth)), typed));
		List<Supplier<Expression>> references = this.isolated(() -> this.methodReferences(function, vars, depth));
		if (!references.isEmpty()) {
			options.add(Feature.METHOD_REFERENCE, () -> this.maybeCastFunction(type, this.pick(references).get(), typed));
		}
	}

	/**
	 * Existing code can call the methods it overrides, like for an interface.
	 */
	private void anonymousSubclassOption(ClassType type, VarsEntry vars, int depth, Options options, boolean typed) {
		List<MethodInstance> constructors = depth > 0 && this.canNestAnonymousClass() ? this.classes.superConstructors(type, vars) : List.of();
		if (constructors.isEmpty()) {
			return;
		}
		boolean several = this.bodyNesting == 0;
		List<FunctionalType> needed = this.interfaces.abstractMethods(type);
		if (several || needed.size() <= 1) {
			options.addBody(Feature.ANONYMOUS_SUBCLASS, () -> {
				NestedClass declaration = this.creator.declaration(type);
				MethodInstance constructor = this.pick(constructors);
				int localRecords = this.creator.localRecords();
				List<Expression> arguments = this.createArguments(declaration.constructors(), constructor, vars, depth - 1);
				// with new Class1<>(...) { }, javac rejects a compact constructor in the arguments
				boolean hasRecord = this.creator.localRecords() > localRecords;
				this.creator.markCreated(declaration);
				Superclass superclass = new Superclass(declaration, this.classes.maybeOuterInstance(declaration, vars), arguments);
				boolean inferable = typed && !hasRecord && this.classes.isInferable(type, constructor, arguments);
				return this.isolated(() -> this.createAnonymousClass(type, superclass, several ? this.interfaces.implemented(type) : needed, vars, depth, inferable));
			});
		}
	}

	private <T> T isolated(Supplier<T> generation) {
		List<T> out = new ArrayList<>();
		this.creator.isolate(() -> out.add(generation.get()));
		return out.get(0);
	}

	/**
	 * @param typed whether it goes somewhere that has this type, so it doesn't need the cast
	 */
	private Expression maybeCastFunction(ClassType type, Expression function, boolean typed) {
		return typed && this.random.nextInt(3) != 0 ? this.maybeIntersection(type, function) : this.castFunction(type, function);
	}

	private Expression castFunction(Type type, Expression function) {
		Expression intersection = this.maybeIntersection(type, function);
		return intersection == function ? new CastExpression(type, function) : intersection;
	}

	/**
	 * @param function a lambda or method reference
	 */
	private Expression maybeIntersection(Type type, Expression function) {
		if (!this.selector.maybe(Feature.CAST_INTERSECTION)) {
			return function;
		}
		List<Type> types = new ArrayList<>(List.of(type));
		int markers = this.random.nextInt(4);
		if (markers != 0) {
			types.add(this.random.nextInt(types.size() + 1), BasicType.SERIALIZABLE);
		}
		if (markers <= 1) {
			types.add(this.random.nextInt(types.size() + 1), BasicType.CLONEABLE);
		}
		return new IntersectionCastExpression(type, types, function);
	}

	/**
	 * A lambda or method reference to cast. A ternary or switch can't have those as results inside a cast.
	 */
	Expression createFunction(FunctionalType type, VarsEntry vars, int depth) {
		Options options = new Options();
		this.functionOptions(type, vars, depth, options, false);
		return options.pick();
	}

	/**
	 * @param typed whether the record goes somewhere that has this type, so javac can infer the type arguments
	 */
	private Expression createRecord(RecordType record, VarsEntry vars, int depth, boolean typed) {
		boolean diamond = record.isGeneric() && typed && this.random.nextInt(3) != 0;
		List<Expression> arguments = record.components().stream()
			.map(component -> this.createExpression(component.type(), vars, depth - 1)).toList();
		if (diamond && this.hasComparableParameter(record)) {
			diamond = !hasNull(arguments);
		}
		return new NewRecordExpression(record, diamond, arguments);
	}

	/**
	 * Records and enum constants that implement this interface.
	 */
	private List<Supplier<Expression>> implementing(ClassType type, VarsEntry vars, int depth) {
		List<Supplier<Expression>> out = new ArrayList<>();
		for (RecordType record : depth > 0 ? this.creator.records() : List.<RecordType>of()) {
			ClassType declared = ClassType.of(record);
			Map<TypeVariable, Type> values = declared == null ? null : this.classes.typeArgumentsAs(declared, type);
			if (values != null) {
				out.add(() -> this.createRecord((RecordType) TypeVariable.substitute(record, values), vars, depth, false));
			}
		}
		for (EnumType declared : this.creator.enums()) {
			if (Type.isSubtype(declared, type)) {
				out.add(() -> this.createEnumConstant(declared));
			}
		}
		return out;
	}

	/**
	 * javac can fail to infer a T extends Comparable<T> that no argument has a type for.
	 */
	private static boolean hasNull(List<Expression> arguments) {
		return arguments.stream().anyMatch(argument -> Boxing.anyResult(argument,
			result -> result instanceof LiteralExpression literal && literal.value() == null));
	}

	private boolean hasComparableParameter(RecordType record) {
		return this.creator.records().stream()
			.filter(declaration -> declaration.name().equals(record.name()))
			.flatMap(declaration -> declaration.typeArguments().stream())
			.anyMatch(parameter -> ((TypeVariable) parameter).bound().isComparable());
	}

	/**
	 * Doesn't mark the variable as assigned: whether it is depends on the operators around the assignment.
	 */
	private void inlineAssignOption(Type type, VarsEntry vars, int depth, Options options) {
		List<Var> targets = new ArrayList<>();
		if (vars != null) {
			for (Var var : vars.vars.keySet()) {
				if (var.type().equals(type) && this.canModify(var)) {
					targets.add(var);
				}
			}
		}
		List<Var> arrays = readable(vars, t -> t instanceof ArrayType a && a.componentType().equals(type) && !FunctionalType.isIn(t));
		List<Supplier<Expression>> parts = this.classes.fields(vars, type::equals, true);
		arrays.forEach(array -> parts.add(() -> new ArrayAccessExpression(this.read(array), this.createIndex(vars))));
		if (!this.typeCreator.isCreatable(type) || this.isFunctionInCall(type) || targets.isEmpty() && parts.isEmpty()) {
			return;
		}
		options.add(Feature.INLINE_ASSIGN, () -> {
			if (targets.isEmpty() || !parts.isEmpty() && this.random.nextInt(4) == 0) {
				Expression element = this.pick(parts).get();
				return new AssignExpression(element, null, this.createExpression(type, vars, depth - 1));
			}
			Var target = this.pick(targets);
			boolean compoundable = type == BasicType.STRING || PrimitiveTypes.unboxed(type) != null && isCompoundable(type);
			if (compoundable && vars.vars.get(target).isDefiniteAssigned() && this.random.nextInt(3) == 0) {
				return this.createCompoundAssign(target, vars, depth - 1);
			}
			// modify first, so a lambda in the value can't capture the target
			Expression targetExpression = this.modify(target);
			return new AssignExpression(targetExpression, null, this.createExpression(type, vars, depth - 1));
		});
	}

	private void primitiveOptions(PrimitiveTypes type, VarsEntry vars, int depth, Options options) {
		options.add(type == PrimitiveTypes.BOOLEAN ? 0.3 : 1, () -> this.createPrimitiveConstantExpression(type));

		List<Var> random = readable(vars, BasicType.RANDOM::equals);
		if (!random.isEmpty()) {
			options.add(type == PrimitiveTypes.BOOLEAN ? 1 : 0.5, () -> this.randomInput(type, this.pick(random)));
		}

		List<Var> numbers = readable(vars, t -> t == BasicType.NUMBER || t instanceof TypeVariable && Type.isNumber(t));
		if (!numbers.isEmpty() && type.isNumeric() && type != PrimitiveTypes.CHAR) {
			options.add(0.5, () -> new InstanceMethodInvocationExpression(this.read(this.pick(numbers)), type.toJava() + "Value", List.of(), type));
		}

		List<Var> lists = readable(vars, ListType.class::isInstance);
		if (!lists.isEmpty() && type == PrimitiveTypes.INT) {
			options.add(0.3, () -> this.lists.size(this.pick(lists)));
		} else if (!lists.isEmpty() && type == PrimitiveTypes.BOOLEAN) {
			options.add(0.3, () -> this.lists.test(this.pick(lists), vars, depth));
		}

		List<Var> maps = type == PrimitiveTypes.INT || type == PrimitiveTypes.BOOLEAN ? readable(vars, MapType.class::isInstance) : List.of();
		if (!maps.isEmpty()) {
			options.add(0.3, () -> type == PrimitiveTypes.INT ? this.maps.size(this.pick(maps)) : this.maps.test(this.pick(maps), vars, depth));
		}
		List<Var> optionals = type == PrimitiveTypes.BOOLEAN ? readable(vars, OptionalType.class::isInstance) : List.of();
		if (!optionals.isEmpty()) {
			options.add(0.5, () -> this.optionals.test(this.pick(optionals)));
		}

		List<Var> iterators = type == PrimitiveTypes.BOOLEAN ? readable(vars, IterableType.class::isInstance) : List.of();
		if (!iterators.isEmpty()) {
			options.add(0.5, () -> IteratorExpressions.hasNext(this.read(this.pick(iterators))));
		}

		List<Var> measurable = type == PrimitiveTypes.INT ? readable(vars, ArrayType.class::isInstance) : List.of();
		if (!measurable.isEmpty()) {
			options.add(Feature.ARRAY_LENGTH, () -> this.lengthOf(this.pick(measurable), vars));
		}

		List<Var> arrays = readable(vars, t -> t instanceof ArrayType a && a.base() == type);
		if (!arrays.isEmpty()) {
			options.add(0.3, () -> this.elementOf(this.pick(arrays), vars));
		}

		if (this.selector.canChoose(Feature.BOXED)) {
			List<Var> boxed = readable(vars, type.box()::equals);
			if (!boxed.isEmpty()) {
				options.add(1, () -> this.readMaybeIncrementing(this.pick(boxed)));
			}
			// rare, as elements that were never assigned are null
			List<Var> boxedArrays = readable(vars, t -> t instanceof ArrayType a && a.base() == type.box());
			if (!boxedArrays.isEmpty()) {
				options.add(0.1, () -> this.elementOf(this.pick(boxedArrays), vars));
			}
			if (depth > 0) {
				options.add(Feature.BOXED_CAST, () -> new CastExpression(type.box(), this.createExpression(type, vars, depth - 1)));
			}
		}

		if (depth <= 0) {
			return;
		}

		List<Var> comparable = readable(vars, t -> t instanceof TypeVariable variable && variable.bound().isComparable());
		if (!comparable.isEmpty() && type == PrimitiveTypes.INT) {
			options.add(1, () -> {
				Var var = this.pick(comparable);
				return new InstanceMethodInvocationExpression(this.read(var), "compareTo", List.of(this.createExpression(var.type(), vars, depth - 1)), type);
			});
		}

		if (type == PrimitiveTypes.BOOLEAN) {
			options.add(2, () -> this.createComparison(vars, depth));
			options.add(Feature.BINARY, () -> {
				if (this.random.nextInt(5) == 0) {
					return new UnaryOperatorExpression(this.createExpression(type, vars, depth - 1), UnaryOperatorExpression.Operator.NOT);
				}
				Expression left = this.createExpression(type, vars, depth - 1);
				var op = this.pick(List.of(BooleanBinaryOperatorExpression.Operator.values()));
				VarsEntry rightVars = switch (op) {
					case ANDAND -> this.withBindings(vars, true, left);
					case OROR -> this.withBindings(vars, false, left);
					default -> vars;
				};
				return new BooleanBinaryOperatorExpression(left, this.createExpression(type, rightVars, depth - 1), op);
			});
			// without an Object variable the operand has to be a cast
			if (!readable(vars, ExpressionCreator::canBeAnything).isEmpty() || this.selector.canChoose(Feature.INSTANCEOF_CAST)) {
				options.add(Feature.INSTANCEOF, () -> this.createInstanceof(vars, depth));
			}
		} else {
			options.add(Feature.BINARY, () -> this.createArithmetic(type, vars, depth));
			options.add(Feature.CAST, () -> {
				boolean widening = this.selector.maybe(Feature.CAST_WIDENING);
				List<PrimitiveTypes> from = NUMERIC_TYPES.stream().filter(f -> isWidening(f, type) == widening).toList();
				if (from.isEmpty()) {
					// nothing widens to byte, and everything widens to double
					from = NUMERIC_TYPES;
				}
				PrimitiveTypes operandType = this.pick(from);
				Expression operand = this.createExpression(operandType, vars, depth - 1);
				if (Boxing.isBoxed(operand) && operandType != type && !isWidening(operandType, type)) {
					// a cast can unbox and widen, but not unbox and narrow
					operand = new CastExpression(operandType, operand);
				}
				return new CastExpression(type, operand);
			});
		}

		List<FunctionalType> lambdaTypes = FunctionalType.VALUE_TYPES.stream().filter(f -> f.returnType() == type).toList();
		if (!lambdaTypes.isEmpty()) {
			options.addBody(Feature.LAMBDA, () -> this.createLambdaCall(this.pick(lambdaTypes), vars, depth));
		}
		if (this.canNestAnonymousClass()) {
			options.addBody(Feature.ANONYMOUS_CALL, () -> this.createAnonymousCall(!lambdaTypes.isEmpty() && this.random.nextBoolean()
				? this.pick(lambdaTypes) : this.createObjectType(type, this.chooseThrownHere()), vars, depth));
		}
	}

	/**
	 * An accessor call for each component of this type.
	 */
	private List<Expression> componentsOf(List<Var> records, Type type) {
		List<Expression> out = new ArrayList<>();
		for (Var var : records) {
			for (RecordType.Component component : ((RecordType) var.type()).components()) {
				if (component.type().equals(type)) {
					out.add(new InstanceMethodInvocationExpression(this.read(var), component.name(), List.of(), type));
				}
			}
		}
		return out;
	}

	public Expression createEnumConstant(Type type) {
		return new StaticFieldAccessExpression(type, this.pick(this.enumConstants(type)), type);
	}

	private static Expression enumValues(Type type) {
		return new StaticMethodInvocationExpression(type, "values", List.of(), ArrayType.ofDepth(type, 1));
	}

	/**
	 * What values of these enums have of this type: their fields, name and ordinal.
	 */
	private List<Supplier<Expression>> enumPropertiesOf(List<Var> enums, Type type) {
		List<Supplier<Expression>> out = new ArrayList<>();
		for (Var var : enums) {
			if (type == PrimitiveTypes.INT || type == BasicType.STRING) {
				out.add(() -> new InstanceMethodInvocationExpression(this.read(var), type == BasicType.STRING ? "name" : "ordinal", List.of(), type));
			}
			if (var.type() instanceof EnumType declared) {
				declared.fields().stream().filter(field -> field.type().equals(type))
					.forEach(field -> out.add(() -> new FieldAccessExpression(this.read(var), field.name(), type)));
			}
		}
		return out;
	}

	private Expression readMaybeIncrementing(Var var) {
		boolean allowed = !(var.type() instanceof PrimitiveTypes.Boxed) || this.selector.canChoose(Feature.BOXED_INCREMENT);
		if (allowed && this.usableAs(var.type()) instanceof PrimitiveTypes p && p.isNumeric() && this.canModify(var) && this.selector.maybe(Feature.INLINE_INCREMENT)) {
			return new UnaryOperatorExpression(this.modify(var), this.pick(List.of(
				UnaryOperatorExpression.Operator.PRE_INCREMENT, UnaryOperatorExpression.Operator.PRE_DECREMENT,
				UnaryOperatorExpression.Operator.POST_INCREMENT, UnaryOperatorExpression.Operator.POST_DECREMENT)));
		}
		return this.read(var);
	}

	private Expression randomInput(PrimitiveTypes type, Var random) {
		Expression rnd = this.read(random);
		return switch (type) {
			case BOOLEAN -> new InstanceMethodInvocationExpression(rnd, "nextBoolean", List.of(), type);
			case INT -> this.random.nextInt(4) == 0
				? new InstanceMethodInvocationExpression(rnd, "nextInt", List.of(), type)
				: new InstanceMethodInvocationExpression(rnd, "nextInt", List.of(new LiteralExpression(PrimitiveTypes.INT, 1 + this.random.nextInt(100))), type);
			case LONG -> new InstanceMethodInvocationExpression(rnd, "nextLong", List.of(), type);
			case FLOAT -> new InstanceMethodInvocationExpression(rnd, "nextFloat", List.of(), type);
			case DOUBLE -> new InstanceMethodInvocationExpression(rnd, "nextDouble", List.of(), type);
			case BYTE, SHORT, CHAR -> new CastExpression(type, this.randomInput(PrimitiveTypes.INT, random));
		};
	}

	/**
	 * Indexes an array variable down to its base type.
	 */
	private Expression elementOf(Var array, VarsEntry vars) {
		Expression out = this.read(array);
		for (int i = ((ArrayType) array.type()).depth(); i > 0; i--) {
			out = new ArrayAccessExpression(out, this.createIndex(vars));
		}
		return out;
	}

	/**
	 * The length of the array, or of one in it.
	 */
	private Expression lengthOf(Var array, VarsEntry vars) {
		Expression out = this.read(array);
		for (int i = this.random.nextInt(((ArrayType) array.type()).depth()); i > 0; i--) {
			out = new ArrayAccessExpression(out, this.createIndex(vars));
		}
		return new FieldAccessExpression(out, "length", PrimitiveTypes.INT);
	}

	/**
	 * With small lengths, as the memory for the array has to be there.
	 */
	private Expression createEmptyArray(ArrayType type, VarsEntry vars, int depth) {
		List<Expression> lengths = new ArrayList<>();
		do {
			lengths.add(depth > 0 && this.random.nextInt(4) == 0
				? new BinaryOperatorExpression(this.createExpression(PrimitiveTypes.INT, vars, depth - 1), new LiteralExpression(PrimitiveTypes.INT, 3),
					BinaryOperatorExpression.Operator.AND, PrimitiveTypes.INT)
				: new LiteralExpression(PrimitiveTypes.INT, this.random.nextInt(4)));
		} while (lengths.size() < type.depth() && this.selector.maybe(Feature.ARRAY_DIMENSIONS));
		return new ArrayCreationExpression(type, lengths);
	}

	/**
	 * Not of a type of the class: the name of a local one depends on the numbers of the anonymous classes around it.
	 */
	private Expression createClassLiteral() {
		Type type = this.random.nextInt(3) == 0 ? this.pick(List.of(BasicType.STRING, BasicType.OBJECT, BasicType.NUMBER, BasicType.ELEMENT_TYPE))
			: this.random.nextInt(3) == 0 ? this.typeCreator.createPrimitiveType().box() : this.typeCreator.createPrimitiveType();
		return new ClassLiteralExpression(this.random.nextInt(3) == 0 ? ArrayType.ofDepth(type, 1 + this.random.nextInt(2)) : type);
	}

	Expression createIndex(VarsEntry vars) {
		if (this.random.nextInt(3) == 0) {
			return this.createExpression(PrimitiveTypes.INT, vars, 1);
		}
		return new LiteralExpression(PrimitiveTypes.INT, this.random.nextInt(3));
	}

	private Expression createComparison(VarsEntry vars, int depth) {
		List<Var> references = readable(vars, t -> !(t instanceof PrimitiveTypes));
		if (!references.isEmpty() && this.random.nextInt(4) == 0) {
			Var reference = this.pick(references);
			Expression other = EnumType.isEnum(reference.type()) && this.random.nextBoolean()
				? this.createEnumConstant(reference.type()) : new LiteralExpression(BasicType.OBJECT, null);
			return new CompareBinaryOperatorExpression(
				this.read(reference), other,
				this.random.nextBoolean() ? CompareBinaryOperatorExpression.Operator.EQ : CompareBinaryOperatorExpression.Operator.NE);
		}

		PrimitiveTypes type = this.pick(NUMERIC_TYPES);
		List<Var> numeric = readable(vars, t -> this.usableAs(t) instanceof PrimitiveTypes p && p.isNumeric());
		Expression left;
		if (!numeric.isEmpty() && this.random.nextBoolean()) {
			Var var = this.pick(numeric);
			type = PrimitiveTypes.unboxed(var.type());
			left = this.readMaybeIncrementing(var);
		} else {
			left = this.createExpression(type, vars, depth - 1);
		}
		Expression right = this.random.nextBoolean()
			? this.createPrimitiveConstantExpression(type)
			: this.createExpression(type, vars, depth - 1);
		if (Boxing.isBoxed(left) && Boxing.isBoxed(right)) {
			// otherwise == compares identity
			left = new CastExpression(type, left);
		}
		return new CompareBinaryOperatorExpression(left, right, this.pick(List.of(CompareBinaryOperatorExpression.Operator.values())));
	}

	private Expression createArithmetic(PrimitiveTypes type, VarsEntry vars, int depth) {
		if (this.random.nextInt(6) == 0) {
			var op = type.isIntegral() && this.random.nextBoolean()
				? UnaryOperatorExpression.Operator.BITWISE_NOT
				: UnaryOperatorExpression.Operator.NEGATE;
			return this.castIfPromoted(type, new UnaryOperatorExpression(this.createExpression(type, vars, depth - 1), op));
		}
		List<BinaryOperatorExpression.Operator> ops = List.of(BinaryOperatorExpression.Operator.values());
		if (!type.isIntegral()) {
			ops = ops.stream().filter(BinaryOperatorExpression.Operator::isArithmetic).toList();
		}
		BinaryOperatorExpression.Operator op = this.pick(ops);
		Expression left = this.createExpression(type, vars, depth - 1);
		Expression right = this.createExpression(op.isShift() ? this.pick(INTEGRAL_TYPES) : type, vars, depth - 1);
		return this.castIfPromoted(type, new BinaryOperatorExpression(left, right, op, type.promoted()));
	}

	/**
	 * JLS 5.1.2, without the identity conversion.
	 */
	static boolean isWidening(PrimitiveTypes from, PrimitiveTypes to) {
		return switch (from) {
			case BYTE -> to == PrimitiveTypes.SHORT || to == PrimitiveTypes.INT || to == PrimitiveTypes.LONG || to == PrimitiveTypes.FLOAT || to == PrimitiveTypes.DOUBLE;
			case SHORT, CHAR -> to == PrimitiveTypes.INT || to == PrimitiveTypes.LONG || to == PrimitiveTypes.FLOAT || to == PrimitiveTypes.DOUBLE;
			case INT -> to == PrimitiveTypes.LONG || to == PrimitiveTypes.FLOAT || to == PrimitiveTypes.DOUBLE;
			case LONG -> to == PrimitiveTypes.FLOAT || to == PrimitiveTypes.DOUBLE;
			case FLOAT -> to == PrimitiveTypes.DOUBLE;
			default -> false;
		};
	}

	private Expression castIfPromoted(PrimitiveTypes type, Expression expression) {
		return expression.type() == type ? expression : new CastExpression(type, expression);
	}

	/**
	 * The method that a value of this type has from the sealed interface, or null.
	 */
	private static SealedType.@Nullable Method sealedMethod(Type type) {
		SealedType sealed = type instanceof SealedType itself ? itself : SealedType.parentOf(type);
		return sealed == null ? null : sealed.method();
	}

	private Expression createInstanceof(VarsEntry vars, int depth) {
		List<Var> genericRecords = readable(vars, t -> t instanceof RecordType record && record.isGeneric());
		if (!genericRecords.isEmpty() && this.javaVersion() >= 21 && this.random.nextInt(3) == 0
			&& this.selector.maybe(Feature.INSTANCEOF_PATTERN) && this.selector.maybe(Feature.RECORD_PATTERN)) {
			Var var = this.pick(genericRecords);
			return this.createDeconstruction(this.read(var), (RecordType) var.type(), vars, depth);
		}

		List<Var> sealed = readable(vars, SealedType.class::isInstance);
		if (!sealed.isEmpty() && this.creator.isSealedUsable() && this.random.nextInt(3) == 0) {
			Var var = this.pick(sealed);
			return this.createInstanceof(this.read(var), this.pick(((SealedType) var.type()).testable()), vars, depth);
		}

		List<Var> instances = readable(vars, t -> t instanceof ClassType declared && !this.typeCreator.plainSubclasses(declared).isEmpty());
		if (!instances.isEmpty() && this.random.nextInt(3) == 0) {
			Var var = this.pick(instances);
			return this.createInstanceof(this.read(var), this.pick(this.typeCreator.plainSubclasses((ClassType) var.type())), vars, depth);
		}

		List<Var> objects = readable(vars, ExpressionCreator::canBeAnything);
		boolean cast = objects.isEmpty() ? this.selector.canChoose(Feature.INSTANCEOF_CAST) : this.selector.maybe(Feature.INSTANCEOF_CAST);
		if (cast && objects.isEmpty()) {
			this.selector.force(Feature.INSTANCEOF_CAST);
		}
		List<Type> types = this.typeCreator.testableTypes();
		Type declared = !types.isEmpty() && this.random.nextBoolean() ? this.pick(types) : null;
		Expression operand = cast
			? new CastExpression(BasicType.OBJECT, this.createExpression(
				declared != null && this.random.nextInt(4) != 0 ? declared : this.randomPrintablePrimitiveOrString(), vars, depth - 1))
			: this.read(this.pick(objects));
		Type checked = declared != null ? declared
			: this.random.nextInt(4) == 0 ? BasicType.STRING : this.typeCreator.createPrimitiveType().box();
		return this.createInstanceof(operand, checked, vars, depth);
	}

	private Expression createInstanceof(Expression operand, Type checked, VarsEntry vars, int depth) {
		if (this.selector.maybe(Feature.INSTANCEOF_PATTERN)) {
			if (checked instanceof RecordType record && this.selector.maybe(Feature.RECORD_PATTERN)) {
				return this.createDeconstruction(operand, record, vars, depth);
			}
			VarsEntry inner = new VarsEntry(vars);
			boolean unnamed = this.selector.maybe(Feature.UNNAMED);
			Var binding = new Var(unnamed ? Var.UNNAMED : inner.nextName(), checked, unnamed ? FinalType.NOT_FINAL : this.chooseFinal(FinalType.NOT_FINAL));
			if (!unnamed) {
				inner.create(binding, true);
			}
			return this.createPatternTest(operand, checked, new Pattern.Binding(binding, false), inner, depth);
		}
		return new InstanceofExpression(operand, checked, null);
	}

	/**
	 * Whether a value of this type can be tested for being any other reference type.
	 */
	public static boolean canBeAnything(Type type) {
		return type == BasicType.OBJECT || type instanceof TypeVariable variable && variable.bound() == TypeVariable.Bound.NONE;
	}

	private Expression createDeconstruction(Expression operand, RecordType record, VarsEntry vars, int depth) {
		VarsEntry inner = new VarsEntry(vars);
		List<Var> bindings = new ArrayList<>();
		Pattern pattern = this.createRecordPattern(record, inner, FinalType.NOT_FINAL, bindings);
		bindings.forEach(binding -> inner.create(binding, true));
		return this.createPatternTest(operand, record, pattern, inner, depth);
	}

	private Expression createPatternTest(Expression operand, Type checked, Pattern pattern, VarsEntry inner, int depth) {
		inner.freeze();
		Expression test = new InstanceofExpression(operand, checked, pattern);
		boolean negated = false;
		if (this.selector.canChoose(Feature.INSTANCEOF_SCOPE)) {
			negated = this.random.nextInt(3) == 0;
			if (negated) {
				test = new UnaryOperatorExpression(test, UnaryOperatorExpression.Operator.NOT);
			}
			if (this.random.nextBoolean()) {
				return test;
			}
		}
		return new BooleanBinaryOperatorExpression(test, this.createExpression(PrimitiveTypes.BOOLEAN, inner, depth - 1),
			BooleanBinaryOperatorExpression.Operator.deciding(negated));
	}

	/**
	 * Calls that give a value usable as this type, with type arguments for which a generic method returns it.
	 */
	private List<MethodInstance> callableFor(Type type, List<Members.Method> methods, VarsEntry vars) {
		List<MethodInstance> out = new ArrayList<>();
		for (Members.Method method : this.callable(methods, vars)) {
			Map<TypeVariable, Type> values = new HashMap<>();
			// the type variables of the method being generated can have the same names, so those can't be compared directly
			if (method.returnType() == null || method.typeParameters().stream().noneMatch(variable -> TypeVariable.isIn(method.returnType(), variable))) {
				if (this.isUsableAs(method.returnType(), type)) {
					out.add(MethodInstance.of(method, values, this.typeCreator::createTypeArgumentFor));
				}
			} else {
				Type returned = type instanceof PrimitiveTypes primitive && this.usableAs(primitive.box()) != null ? primitive.box() : type;
				if (TypeVariable.match(method.returnType(), returned, TypeCreator::isValueTypeArgument, values)) {
					out.add(MethodInstance.of(method, values, this.typeCreator::createTypeArgumentFor));
				}
			}
		}
		return out.stream().filter(this::isSelectable).toList();
	}

	private List<MethodInstance> selectable(List<Members.Method> methods, VarsEntry vars) {
		return this.callable(methods, vars).stream()
			.map(method -> MethodInstance.of(method, Map.of(), this.typeCreator::createTypeArgumentFor))
			.filter(this::isSelectable)
			.toList();
	}

	/**
	 * Whether a call can select it: with these type arguments, an overload can always be the better match.
	 */
	private boolean isSelectable(MethodInstance instance) {
		return Overloads.isSelectable(this.overloads(instance.method()), instance, instance.typeArguments());
	}

	private List<Members.Method> callable(List<Members.Method> methods, VarsEntry vars) {
		return methods.stream().filter(method -> this.canCall(method, vars)).toList();
	}

	/**
	 * Whether there's a Random to pass on if the method takes one, and its exceptions can be thrown here.
	 */
	boolean canCall(Members.Method method, VarsEntry vars) {
		return this.creator.exceptions().allows(method.thrown())
			&& (method.parameters().stream().noneMatch(parameter -> parameter.type() == BasicType.RANDOM) || !readable(vars, BasicType.RANDOM::equals).isEmpty());
	}

	private Expression createRecursiveCall(Type type, MethodInstance method, VarsEntry vars, int depth) {
		Recursion recursion = this.creator.recursion(vars);
		recursion.addCall();
		Expression call = this.createCall(method, vars, depth, false);
		if (recursion.isGuarded() && (!this.canCheckDepth(type) || this.random.nextInt(4) != 0)) {
			return call;
		}
		this.selector.record(Feature.TERNARY);
		try (var ignored = this.selector.enter(Feature.TERNARY)) {
			return new TernaryExpression(this.createDepthCondition(recursion.depth(), true), call, this.createExpression(type, vars, depth), type);
		}
	}

	private boolean canCheckDepth(Type type) {
		return !(type instanceof FunctionalType) && this.selector.canChoose(Feature.TERNARY);
	}

	/**
	 * Whether the depth is positive, or whether it isn't.
	 */
	Expression createDepthCondition(Var depth, boolean positive) {
		boolean one = this.random.nextInt(4) == 0;
		CompareBinaryOperatorExpression.Operator operator = positive
			? one ? CompareBinaryOperatorExpression.Operator.GE : CompareBinaryOperatorExpression.Operator.GT
			: one ? CompareBinaryOperatorExpression.Operator.LT : CompareBinaryOperatorExpression.Operator.LE;
		return new CompareBinaryOperatorExpression(new VariableExpression(depth), new LiteralExpression(PrimitiveTypes.INT, one ? 1 : 0), operator);
	}

	/**
	 * Smaller than the depth of the method around it in a recursive call, which is the only kind there is while the recursive
	 * methods aren't complete.
	 */
	private Expression createDepthArgument(Members.Method method, VarsEntry vars) {
		Var around = this.creator.depthAround(method);
		if (around != null) {
			boolean half = this.random.nextInt(5) == 0;
			return new BinaryOperatorExpression(new VariableExpression(around), new LiteralExpression(PrimitiveTypes.INT, half || this.random.nextInt(5) == 0 ? 2 : 1),
				half ? BinaryOperatorExpression.Operator.DIV : BinaryOperatorExpression.Operator.SUB, PrimitiveTypes.INT);
		}
		List<Var> random = readable(vars, BasicType.RANDOM::equals);
		return random.isEmpty() || this.random.nextBoolean() ? new LiteralExpression(PrimitiveTypes.INT, this.random.nextInt(Recursion.MAX_DEPTH + 1))
			: new InstanceMethodInvocationExpression(this.read(this.pick(random)), "nextInt", List.of(new LiteralExpression(PrimitiveTypes.INT, Recursion.MAX_DEPTH + 1)), PrimitiveTypes.INT);
	}

	/**
	 * @param inferred whether to leave the type arguments of a generic method for javac to infer
	 */
	private Expression createCall(MethodInstance instance, VarsEntry vars, int depth, boolean inferred) {
		Members.Method method = instance.method();
		List<Expression> arguments = new ArrayList<>();
		boolean separate = this.createArguments(instance, arguments, vars, depth);
		List<Members.Method> overloads = this.overloads(method);
		inferred &= areInferable(method, arguments) && Overloads.isSelectable(overloads, instance, List.of());
		if (overloads.size() > 1) {
			this.selectOverload(overloads, instance, inferred ? List.of() : instance.typeArguments(), arguments, separate);
		} else if (method.typeParameters().isEmpty()) {
			this.interfaces.dropCasts(method, arguments);
		}
		return new MethodCallExpression(this.owner(method), this.isQualified(method), inferred ? List.of() : instance.typeArguments(), method.name(), arguments,
			instance.returnType(), method.returnType() instanceof TypeVariable);
	}

	List<MethodInstance> selectableConstructors(List<Members.Method> constructors, ClassType type, VarsEntry vars) {
		return this.classes.selectable(constructors, type, vars);
	}

	/**
	 * Arguments for which a call with the type arguments of the instance selects it.
	 */
	List<Expression> createArguments(List<Members.Method> overloads, MethodInstance instance, VarsEntry vars, int depth) {
		List<Expression> arguments = new ArrayList<>();
		boolean separate = this.createArguments(instance, arguments, vars, depth);
		if (overloads.size() > 1) {
			this.selectOverload(overloads, instance, instance.typeArguments(), arguments, separate);
		} else if (instance.method().typeParameters().isEmpty()) {
			this.interfaces.dropCasts(instance.method(), arguments);
		}
		return arguments;
	}

	/**
	 * @param arguments receives them
	 * @return whether the varargs parameter gets separate arguments rather than an array
	 */
	private boolean createArguments(MethodInstance instance, List<Expression> arguments, VarsEntry vars, int depth) {
		this.creator.exceptions().record(instance.method().thrown());
		this.callNesting++;
		try {
			return this.createNestedArguments(instance, arguments, vars, depth);
		} finally {
			this.callNesting--;
		}
	}

	private boolean createNestedArguments(MethodInstance instance, List<Expression> arguments, VarsEntry vars, int depth) {
		boolean separate = false;
		for (int parameter = 0; parameter < instance.parameters().size(); parameter++) {
			Type type = instance.parameters().get(parameter);
			boolean variable = instance.method().varargs() && parameter == instance.parameters().size() - 1;
			if (type == BasicType.RANDOM) {
				arguments.add(this.read(this.pick(readable(vars, BasicType.RANDOM::equals))));
			} else if (instance.method().parameters().get(parameter) == Recursion.depthOf(instance.method())) {
				arguments.add(this.createDepthArgument(instance.method(), vars));
			} else if (variable && !this.selector.maybe(Feature.METHOD_VARARGS_ARRAY)) {
				separate = true;
				for (int i = this.random.nextInt(4); i > 0; i--) {
					arguments.add(this.createExpression(((ArrayType) type).componentType(), vars, depth));
				}
			} else {
				arguments.add(this.createExpression(type, vars, depth));
			}
		}
		return separate;
	}

	/**
	 * Whether javac can infer the type arguments of the call from these, or from where its result goes.
	 */
	static boolean areInferable(Members.Method method, List<Expression> arguments) {
		for (int i = 0; i < arguments.size() && i < method.parameters().size(); i++) {
			// javac infers from the parameters of the method referred to, which can be wider: Integer for list::get with a Character
			boolean reference = method.parameters().get(i).type() instanceof FunctionalType
				&& Boxing.anyResult(arguments.get(i), MethodReferenceExpression.class::isInstance);
			if (reference) {
				return false;
			}
		}
		return !hasNull(arguments) || method.typeParameters().stream().noneMatch(parameter -> parameter.bound().isComparable());
	}

	/**
	 * @param separate whether the varargs parameter gets separate arguments rather than an array
	 */
	private void selectOverload(List<Members.Method> overloads, MethodInstance instance, List<Type> typeArguments, List<Expression> arguments, boolean separate) {
		List<Type> parameters = new ArrayList<>(instance.parameters());
		int last = parameters.size() - 1;
		if (separate) {
			ArrayType array = (ArrayType) parameters.remove(last);
			while (parameters.size() < arguments.size()) {
				parameters.add(array.componentType());
			}
		}
		List<Integer> order = new ArrayList<>(IntStream.range(0, arguments.size()).boxed().toList());
		Collections.shuffle(order, this.random);
		Overloads.castArguments(overloads, instance.method(), typeArguments, parameters, arguments, order);
		if (separate && !Overloads.selects(overloads, instance.method(), typeArguments, arguments.stream().map(Expression::type).toList())) {
			// an array of the parameter's type always works
			List<Expression> elements = arguments.subList(last, arguments.size());
			Expression array = new ArrayInitializerExpression((ArrayType) instance.parameters().get(last), List.copyOf(elements));
			elements.clear();
			arguments.add(array);
		}
	}

	private String owner(Members.Method method) {
		if (method.owner() instanceof RecordType record) {
			return record.name();
		} else if (isStaticInNested(method)) {
			return ((ClassType) method.owner()).name();
		} else if (method.isStatic()) {
			return this.creator.className();
		} else if (this.ownMethods().contains(method)) {
			return "this";
		} else if (method.owner() instanceof ClassType) {
			return this.creator.receiver(method).toJava();
		}
		return this.creator.outerInstance();
	}

	/**
	 * Whether a call needs the owner, or gets it anyway.
	 */
	private boolean isQualified(Members.Method method) {
		return method.owner() instanceof RecordType || isStaticInNested(method) || !this.ownMethods().contains(method)
			&& (method.owner() == null && this.creator.isMethodHidden(method.name()) || this.random.nextInt(6) == 0);
	}

	private static boolean isStaticInNested(Members.Method method) {
		return method.isStatic() && method.owner() instanceof ClassType;
	}

	/**
	 * In the arguments of this(...) and super(...), javac 21 doesn't find the outer instance from an anonymous class in another one.
	 */
	private boolean canNestAnonymousClass() {
		return !this.isInAnonymousClass() || !this.creator.inConstructorCall();
	}

	boolean isInAnonymousClass() {
		return !this.anonymousClasses.isEmpty();
	}

	/**
	 * The classes that those around the code being generated extend.
	 */
	List<NestedClass> anonymousSuperclasses() {
		return Collections.unmodifiableList(this.anonymousSuperclasses);
	}

	boolean isInheritedByAnonymousClass(Var field) {
		return this.inheritedByAnonymousClasses.contains(field);
	}

	/**
	 * The methods that code in the innermost anonymous class can call on it.
	 */
	private List<Members.Method> ownMethods() {
		return this.isInAnonymousClass() ? this.anonymousClasses.get(this.anonymousClasses.size() - 1).ownMethods : List.of();
	}

	private List<Members.Method> callableMethods() {
		return Stream.concat(this.creator.callableMethods().stream(), this.ownMethods().stream()).toList();
	}

	private List<Members.Method> overloads(Members.Method method) {
		return this.ownMethods().contains(method) || method.owner() instanceof ClassType && !method.isStatic() ? List.of(method) : this.creator.overloads(method);
	}

	/**
	 * Whether a pattern of this record leaves out its type arguments. In the record itself, javac doesn't infer those that
	 * are its own type parameters, and one of a method or class can have the same name.
	 */
	public boolean chooseInferred(RecordType record) {
		return record.isGeneric() && this.typeCreator.typeVariables().stream().noneMatch(variable -> TypeVariable.isIn(record, variable))
			&& this.selector.maybe(Feature.CALL_INFERRED);
	}

	/**
	 * @param names    gives the bindings their names
	 * @param bindings receives the variables the pattern declares
	 */
	public Pattern createRecordPattern(RecordType record, VarsEntry names, FinalType bindingsFinal, List<Var> bindings) {
		List<Pattern> components = new ArrayList<>();
		for (RecordType.Component component : record.components()) {
			// a narrower type doesn't match every value
			Type type = component.type() instanceof SealedType sealed && this.creator.isSealedUsable() && this.random.nextBoolean() ? this.pick(sealed.testable()) : component.type();
			if (type instanceof RecordType nested && bindings.size() < MAX_NESTED_BINDINGS && this.selector.maybe(Feature.RECORD_PATTERN)) {
				components.add(this.createRecordPattern(nested, names, bindingsFinal, bindings));
			} else if (this.selector.maybe(Feature.UNNAMED)) {
				components.add(new Pattern.Unnamed());
			} else {
				if (type == BasicType.OBJECT && this.random.nextBoolean()) {
					type = this.random.nextInt(4) == 0 ? BasicType.STRING : this.typeCreator.createPrimitiveType().box();
				}
				Var var = new Var(names.nextName(), type, this.chooseFinal(bindingsFinal));
				bindings.add(var);
				components.add(new Pattern.Binding(var, type == component.type() && this.random.nextInt(3) == 0));
			}
		}
		return new Pattern.Deconstruction(record, this.chooseInferred(record), components);
	}

	// after a record pattern, javac 21 takes the > in `when (a > b)`, `when super.a > b` and `when super.a ->` for the end of type arguments; 25 doesn't
	private static final java.util.regex.Pattern UNPARSABLE_GUARD = java.util.regex.Pattern.compile("^(\\(.*>(?!=)|super\\.)");

	/**
	 * @param vars               what the case can read; whether its locals will stay effectively final isn't known yet, so
	 *                           the guard only reads its fields and the bindings
	 * @param afterRecordPattern whether the pattern is one
	 * @return null when javac can't parse the guard
	 */
	public @Nullable Expression createGuard(VarsEntry vars, List<Var> bindings, boolean afterRecordPattern) {
		VarsEntry guardVars = new VarsEntry();
		vars.vars.keySet().stream().filter(Var::isField).forEach(field -> guardVars.create(field, true));
		bindings.forEach(var -> guardVars.create(var, true));
		guardVars.freeze();
		// a guard that is the constant false doesn't compile
		try (var ignored = this.selector.enter(Frame.GUARD)) {
			// javac doesn't check the exceptions of a guard, and doesn't know that a catch clause can catch them
			this.creator.exceptions().enter(List.of());
			Expression guard = this.buildLoopCondition(guardVars);
			this.creator.exceptions().exit();
			String text = new CaseLabels.Guard(guard).toJava();
			return afterRecordPattern && UNPARSABLE_GUARD.matcher(text).find() ? null : guard;
		}
	}

	// ---- expressions with statement bodies

	/**
	 * Whether a switch statement can have record patterns here. javac 21 can crash on those in the body of an expression,
	 * in Flow.makePatternDescription: it checks whether they match everything before it knows their types. For a switch
	 * expression it does so inside any other switch.
	 */
	public boolean canSwitchOnRecordPatterns() {
		return !this.selector.isInside(Frame.SWITCH_EXPRESSION) && !this.selector.isInside(Frame.LAMBDA) && !this.selector.isInside(Frame.ANONYMOUS);
	}

	/**
	 * A value to switch on, with exactly this type.
	 */
	public Expression createSelector(Type type, VarsEntry vars, int depth) {
		if (type instanceof SealedType sealed && sealed.isGeneric()) {
			List<Var> values = readable(vars, type::equals);
			if (!values.isEmpty() && this.random.nextInt(3) != 0) {
				return this.read(this.pick(values));
			}
			// a cast doesn't decide the type arguments that javac infers for a diamond
			List<RecordType> records = sealed.implementations().stream().filter(RecordType.class::isInstance).map(RecordType.class::cast).toList();
			return new CastExpression(type, this.createRecord(this.pick(records), vars, depth, false));
		}
		Expression value = this.createExpression(type, vars, depth);
		return type.equals(StaticTypes.ofInitializer(value)) && !hasCapturedType(value) ? value : new CastExpression(type, value);
	}

	boolean canCallObjectMethods(Type type) {
		return this.creator.canCallObjectMethods(type);
	}

	/**
	 * Whether an expression can turn an object of this type into text.
	 */
	private static boolean isDescribed(Type type) {
		return !(type instanceof PrimitiveTypes || type instanceof PrimitiveTypes.Boxed || type instanceof ArrayType || type == BasicType.STRING);
	}

	private boolean canSwitchOn(Type type) {
		return this.typeCreator.isCreatable(type);
	}

	private Expression createSwitchExpression(Type type, VarsEntry vars, int depth) {
		// selector
		Type selectorType;
		Expression selector;
		boolean sealed = this.selector.canChoose(Feature.SWITCH_PATTERN) && this.creator.isSealedUsable();
		List<Var> candidates = readable(vars, t -> t == BasicType.STRING || EnumType.isEnum(t) || sealed && t instanceof SealedType
			|| this.usableAs(t) instanceof PrimitiveTypes p && p.promotesToInt());
		if (!candidates.isEmpty() && this.random.nextInt(4) != 0) {
			Var var = this.pick(candidates);
			selectorType = var.type();
			selector = this.read(var);
		} else {
			List<Type> types = new ArrayList<>(List.of(PrimitiveTypes.INT, PrimitiveTypes.CHAR, BasicType.STRING, this.typeCreator.createEnumType()));
			if (sealed) {
				types.addAll(this.typeCreator.createSealedTypes());
			}
			selectorType = this.pick(types);
			if (EnumType.isEnum(selectorType) || selectorType instanceof SealedType) {
				selector = this.createSelector(selectorType, vars, depth - 1);
			} else {
				selector = this.createExpression(selectorType, vars, depth - 1);
				if (hasCapturedType(selector)) {
					// the labels wouldn't have its type
					selector = new CastExpression(selectorType, selector);
				}
			}
		}

		Type labelType = selectorType instanceof PrimitiveTypes primitive && Boxing.isBoxed(selector) ? primitive.box() : selectorType;
		boolean recordPatterns = this.canSwitchOnRecordPatterns() && !this.selector.isInside(Frame.SWITCH);
		VarsEntry frozen = vars.copy().freeze();
		List<SwitchExpression.Case> cases = new ArrayList<>();
		Set<Object> used = new HashSet<>();
		int caseCount = 1 + this.random.nextInt(4);
		try (var ignored = this.selector.enter(Frame.SWITCH_EXPRESSION)) {
			if (selectorType instanceof EnumType && this.selector.maybe(Feature.SWITCH_EXPRESSION_EXHAUSTIVE)) {
				return new SwitchExpression(selector, this.createExhaustiveCases(selectorType, type, frozen, depth), type);
			}
			if (selectorType instanceof SealedType switched) {
				return new SwitchExpression(selector, this.createSealedCases(switched, type, frozen, depth, recordPatterns), type);
			}
			for (int i = 0; i < caseCount; i++) {
				List<Expression> labels = new ArrayList<>();
				int labelCount = this.random.nextInt(4) == 0 ? 2 : 1;
				for (int j = 0; j < labelCount; j++) {
					Expression label = this.maybeConstantLabel(this.createCaseLabel(selectorType), labelType, vars);
					if (used.add(ConstantExpressions.labelKey(label))) {
						labels.add(label);
					}
				}
				if (!labels.isEmpty()) {
					cases.add(this.createSwitchExpressionCase(labels, type, frozen, depth, true));
				}
			}
			// the default arm always yields, since a switch expression needs at least one result
			cases.add(this.createSwitchExpressionCase(List.of(), type, frozen, depth, false));
		}
		return new SwitchExpression(selector, cases, type);
	}

	/**
	 * A case for every constant, some of them sharing one.
	 */
	private List<SwitchExpression.Case> createExhaustiveCases(Type selectorType, Type type, VarsEntry vars, int depth) {
		List<Expression> constants = new ArrayList<>();
		this.enumConstants(selectorType).forEach(constant -> constants.add(new CaseLabels.EnumConstant(selectorType, constant)));
		Collections.shuffle(constants, this.random);
		List<SwitchExpression.Case> cases = new ArrayList<>();
		while (!constants.isEmpty()) {
			List<Expression> labels = constants.subList(0, Math.min(constants.size(), this.random.nextInt(4) == 0 ? 2 : 1));
			// a switch expression needs at least one result
			cases.add(this.createSwitchExpressionCase(List.copyOf(labels), type, vars, depth, !cases.isEmpty()));
			labels.clear();
		}
		return cases;
	}

	/**
	 * @param recordPatterns whether the patterns can be record patterns
	 */
	private List<SwitchExpression.Case> createSealedCases(SealedType sealed, Type type, VarsEntry vars, int depth, boolean recordPatterns) {
		SealedCases labels = new SealedCases(sealed, !this.selector.maybe(Feature.SWITCH_EXPRESSION_EXHAUSTIVE), recordPatterns, !this.isFunctionInCall(type), this.selector, this);
		List<SwitchExpression.Case> cases = new ArrayList<>();
		for (int i = 0; i < labels.size(); i++) {
			VarsEntry caseVars = new VarsEntry(vars);
			Expression label = labels.next(caseVars);
			// a switch expression needs at least one result
			// javac doesn't know the bindings yet when it looks up the receiver of a method reference, like in a ternary
			VarsEntry valueVars = type instanceof FunctionalType ? vars : caseVars.freeze();
			cases.add(this.createSwitchExpressionCase(List.of(label), type, valueVars, depth, i > 0));
		}
		if (labels.hasDefault()) {
			cases.add(this.createSwitchExpressionCase(List.of(), type, vars, depth, true));
		}
		return cases;
	}

	private Expression createCaseLabel(Type selectorType) {
		if (selectorType == BasicType.STRING) {
			return this.createRandomString(4);
		} else if (EnumType.isEnum(selectorType)) {
			return new CaseLabels.EnumConstant(selectorType, this.pick(this.enumConstants(selectorType)));
		} else {
			return this.createPrimitiveConstantExpression(PrimitiveTypes.unboxed(selectorType));
		}
	}

	private SwitchExpression.Case createSwitchExpressionCase(List<Expression> labels, Type type, VarsEntry vars, int depth, boolean mayThrow) {
		if (this.isFunctionInCall(type) || !this.selector.maybe(Feature.SWITCH_EXPRESSION_BLOCK)) {
			return new SwitchExpression.Case(labels, null, this.createExpression(type, vars, depth - 1));
		}
		boolean completes = !mayThrow || this.random.nextInt(4) != 0 || !this.selector.canChoose(Feature.THROW);
		Scope block = this.creator.createBody(completes, false, null, BODY_SIZE, vars);
		List<Statement> statements = new ArrayList<>(block.statements());
		Expression value = null;
		if (completes) {
			value = this.createExpression(type, block.varsEntry(), depth - 1);
			if (value.toJava().startsWith("(")) {
				// javac can mistake `yield (...` for a call of a method named yield
				VarsEntry withTemporary = new VarsEntry(block.varsEntry());
				Var temporary = new Var(withTemporary.nextName(), type, FinalType.NOT_FINAL);
				withTemporary.create(temporary, true);
				statements.add(new VarDefStatement(type, List.of(new VarDefStatement.VarDeclaration(temporary, 0, value, false)), withTemporary));
				value = new VariableExpression(temporary);
			}
		}
		return new SwitchExpression.Case(labels, statements, value);
	}

	/**
	 * {@code ((IntUnaryOperator) (vvv1) -> ...).applyAsInt(...)}
	 */
	private Expression createLambdaCall(FunctionalType type, VarsEntry vars, int depth) {
		List<Expression> arguments = type.parameters().stream()
			.map(p -> this.createExpression(p, vars, depth - 1))
			.toList();
		LambdaExpression lambda = this.createLambda(type, vars, depth);
		return new InstanceMethodInvocationExpression(this.castFunction(type, lambda), type.method(), arguments, type.returnType());
	}

	/**
	 * When an argument is a ternary or switch with a lambda as one of its results, javac crashes on a method
	 * reference elsewhere in it: in an assignment, in a cast, in the block of a switch case, or in a guard.
	 */
	private boolean isFunctionInCall(Type type) {
		return type instanceof FunctionalType && (this.callNesting > 0 || Stream.of(Feature.LIST_CALL, Feature.STREAM, Feature.MAP_CALL, Feature.OPTIONAL_CALL).anyMatch(this.selector::isInside));
	}

	private List<Supplier<Expression>> memberCalls(VarsEntry vars, Predicate<@Nullable Type> filter, int depth) {
		List<Supplier<Expression>> out = this.classes.calls(vars, filter, depth);
		out.addAll(this.enums.calls(vars, filter, depth));
		AnonymousClass current = this.isInAnonymousClass() ? this.anonymousClasses.get(this.anonymousClasses.size() - 1) : null;
		// also in isolated code: it doesn't end up in an override
		if (current != null && current.overridden != null && filter.test(current.overridden.returnType()) && this.canCall(current.overridden, vars)) {
			Members.Method overridden = current.overridden;
			out.add(() -> this.classes.call(current.parent, overridden, vars, depth));
		}
		return out;
	}

	private Expression callFunction(Var function, VarsEntry vars, int depth) {
		FunctionalType type = (FunctionalType) function.type();
		return new InstanceMethodInvocationExpression(this.read(function), type.method(), type.parameters().stream()
			.map(p -> this.createExpression(p, vars, depth - 1)).toList(), type.returnType());
	}

	private List<Supplier<Expression>> methodReferences(FunctionalType type, VarsEntry vars, int depth) {
		List<Supplier<Expression>> out = new ArrayList<>();
		for (Members.Method method : this.callableMethods()) {
			// a function can get any number as its argument, also a large one as the depth
			if (Recursion.depthOf(method) == null && method.typeParameters().isEmpty() && MethodReferences.fits(type, method)
				&& Overloads.selects(this.overloads(method), method, List.of(), type.parameters())) {
				out.add(() -> new MethodReferenceExpression(type, null, this.owner(method), method.name()));
			}
		}
		out.addAll(this.classes.references(type, vars));
		out.addAll(this.enums.references(type, vars));
		for (MethodReferences.Target target : MethodReferences.LIBRARY_METHODS) {
			if (MethodReferences.fitsExactly(type, target)) {
				out.add(() -> new MethodReferenceExpression(type, null, target.owner(), target.name()));
			}
		}
		Set<Type> owners = new LinkedHashSet<>(type.parameters());
		if (type.returnType() != null) {
			owners.add(type.returnType());
		}
		for (Type owner : owners) {
			for (MethodReferences.Target target : MethodReferences.classMethods(owner)) {
				if (MethodReferences.fits(type, target) && (!target.parameters().contains(BasicType.OBJECT) || this.canCallObjectMethods(BasicType.OBJECT))) {
					out.add(() -> new MethodReferenceExpression(type, null, target.owner(), target.name()));
				}
			}
		}
		Set<Type> receivers = new LinkedHashSet<>(List.of(BasicType.STRING));
		readable(vars, t -> true).forEach(var -> {
			receivers.add(var.type());
			if (var.type() instanceof ArrayType array) {
				receivers.add(array.componentType());
			}
		});
		for (Type receiver : receivers) {
			List<MethodReferences.Target> targets = new ArrayList<>(MethodReferences.instanceMethods(receiver));
			targets.addAll(MethodReferences.varargsMethods(receiver, this.javaVersion()));
			for (MethodReferences.Target target : targets) {
				if (MethodReferences.fits(type, target) && (!target.parameters().contains(BasicType.OBJECT) || this.canCallObjectMethods(BasicType.OBJECT))) {
					out.add(() -> new MethodReferenceExpression(type, this.createReceiver(receiver, vars, depth - 1), null, target.name()));
				}
			}
		}
		return out;
	}

	/**
	 * Has exactly this static type, where an expression for a boxed type can be a primitive one.
	 */
	private Expression createReceiver(Type type, VarsEntry vars, int depth) {
		if (this.random.nextInt(40) == 0) {
			// the reference throws, rather than the call
			return new CastExpression(type, new LiteralExpression(type, null));
		}
		List<Var> variables = readable(vars, type::equals);
		List<Var> arrays = readable(vars, t -> t instanceof ArrayType array && array.componentType().equals(type));
		boolean needsArray = variables.isEmpty() && type != BasicType.STRING;
		if (!arrays.isEmpty() && (needsArray || this.random.nextInt(4) == 0)) {
			return new ArrayAccessExpression(this.read(this.pick(arrays)), this.createIndex(vars));
		}
		if (type == BasicType.STRING) {
			return this.createExpression(type, vars, depth);
		}
		// the result of a ternary with two captured types can lose the bound
		if (variables.size() > 1 && !WildcardType.isIn(type) && this.selector.canChoose(Feature.TERNARY) && this.random.nextInt(3) == 0) {
			try (var ignored = this.selector.enter(Feature.TERNARY)) {
				Optional<Expression> condition = this.nonConstantCondition(vars, depth);
				if (condition.isPresent()) {
					this.selector.record(Feature.TERNARY);
					return new TernaryExpression(condition.get(), this.read(this.pick(variables)), this.read(this.pick(variables)), type);
				}
			}
		}
		return this.read(this.pick(variables));
	}

	/**
	 * The variables that a lambda or anonymous class can read.
	 */
	static VarsEntry capturable(VarsEntry vars) {
		VarsEntry out = new VarsEntry();
		vars.vars.forEach((var, state) -> {
			// captured variables have to be effectively final, so only definitely assigned ones that are never modified
			if (state.isDefiniteAssigned() && var.canCapture()) {
				out.vars.put(var, state);
			}
		});
		return out;
	}

	/**
	 * Generates the code of a local class or record.
	 *
	 * @param outer what it can use from outside, to track which of the variables it captures
	 */
	void inLocalType(VarsEntry outer, Runnable generation) {
		List<AnonymousClass> surrounding = List.copyOf(this.anonymousClasses);
		this.anonymousClasses.clear();
		this.lambdaOuterVars.add(new HashSet<>(outer.vars.keySet()));
		Object surroundingLambda = this.lambda;
		this.lambda = null;
		this.bodyNesting++;
		this.creator.exceptions().enter(List.of());
		try {
			generation.run();
		} finally {
			this.creator.exceptions().exit();
			this.bodyNesting--;
			this.lambda = surroundingLambda;
			this.lambdaOuterVars.remove(this.lambdaOuterVars.size() - 1);
			this.anonymousClasses.addAll(surrounding);
		}
	}

	/**
	 * @return null when no constructor can be called here
	 */
	@Nullable Expression createInstance(ClassType type, VarsEntry vars) {
		List<MethodInstance> constructors = this.classes.constructors(type, vars);
		return constructors.isEmpty() ? null : this.classes.create(type, constructors, vars, DEFAULT_DEPTH, false);
	}

	public Expression createNext(Var iterator) {
		return IteratorExpressions.next(this.read(iterator));
	}

	public Expression createHasNext(Var iterator) {
		return IteratorExpressions.hasNext(this.read(iterator));
	}

	Expression createRecordInstance(RecordType type, VarsEntry vars) {
		return this.createRecord(type, vars, DEFAULT_DEPTH, false);
	}

	/**
	 * Also in a class in one.
	 */
	boolean isInAnyLambda() {
		return this.lambdaNesting > 0;
	}

	/**
	 * What a for-each over an instance of a generated type iterates over, null without one.
	 *
	 * @param element receives the type of its elements
	 */
	public @Nullable Expression createIterable(VarsEntry vars, List<Type> element) {
		List<IteratorExpressions.Iterated> iterables = this.iterators.iterables(vars);
		if (iterables.isEmpty()) {
			return null;
		}
		IteratorExpressions.Iterated out = this.pick(iterables);
		element.add(out.element());
		return out.value().get();
	}

	@Nullable Object lambda() {
		return this.lambda;
	}

	/**
	 * @param thrown what its method throws
	 */
	private FunctionalType createObjectType(@Nullable Type returnType, List<Type> thrown) {
		List<Type> parameters = Stream.generate(this.typeCreator::createType).filter(type -> !FunctionalType.isIn(type)).limit(this.random.nextInt(3)).toList();
		return FunctionalType.object("call", parameters, returnType, thrown);
	}

	private Expression createAnonymousCall(FunctionalType type, VarsEntry vars, int depth) {
		// like a lambda: a variable assigned in an argument can't be captured
		Expression instance = this.createAnonymousClass(type, null, List.of(type), vars, depth, false);
		List<Expression> arguments = type.parameters().stream().map(parameter -> this.createExpression(parameter, vars, depth - 1)).toList();
		this.creator.exceptions().record(type.thrown());
		return new InstanceMethodInvocationExpression(instance, type.method(), arguments, type.returnType());
	}

	/**
	 * What such a method throws when it's called right here.
	 */
	private List<Type> chooseThrownHere() {
		return this.creator.chooseThrown(this.creator.exceptions()::allows);
	}

	/**
	 * One whose code is being generated.
	 */
	private static final class AnonymousClass {
		// its methods so far besides those it implements
		private final List<Members.Method> ownMethods = new ArrayList<>();
		// the call of the overridden method that the current one can make, if any
		private @Nullable SuperExpression parent;
		private @Nullable Members.Method overridden;
	}

	/**
	 * @param outer the instance to create an inner class in, or null
	 */
	private record Superclass(NestedClass declaration, @Nullable String outer, List<Expression> arguments) {
	}

	/**
	 * @param superclass  null for an interface
	 * @param implemented the type with each of the methods to implement
	 */
	private Expression createAnonymousClass(Type type, @Nullable Superclass superclass, List<FunctionalType> implemented, VarsEntry vars, int depth, boolean typed) {
		VarsEntry members = capturable(vars);
		AnonymousClass current = new AnonymousClass();
		List<Members.Field> fields = new ArrayList<>();
		List<? extends Statement> initializer = null;
		List<AnonymousClassExpression.Method> methods = new ArrayList<>();

		this.lambdaOuterVars.add(new HashSet<>(members.vars.keySet()));
		if (superclass != null) {
			members = this.withInheritedFields(superclass.declaration(), (ClassType) type, members);
			this.anonymousSuperclasses.add(superclass.declaration());
		}
		this.anonymousClasses.add(current);
		Object surroundingLambda = this.lambda;
		this.lambda = null;
		this.creator.exceptions().enter(List.of());
		try (var ignored = this.selector.enter(Frame.ANONYMOUS)) {
			while (fields.size() < MAX_ANONYMOUS_MEMBERS && this.selector.maybe(Feature.ANONYMOUS_FIELD)) {
				Type fieldType = this.typeCreator.createType();
				// a function that can be replaced could end up calling itself
				boolean fixed = FunctionalType.isIn(fieldType);
				Expression value = !fixed && this.random.nextInt(4) == 0 ? null : this.createFieldInitializer(fieldType, members.copy().freeze());
				Var field = new Var(members.nextName(), fieldType, fixed ? FinalType.IMPLICIT_FINAL : FinalType.NOT_FINAL, Var.Kind.FIELD);
				fields.add(new Members.Field(field, value));
				members.create(field, true);
			}
			members.freeze();
			if (!fields.isEmpty() && this.random.nextInt(4) == 0) {
				initializer = this.creator.createBody(true, false, null, BODY_SIZE, members).statements();
			}
			// in nested bodies the size would grow exponentially
			while (this.bodyNesting <= 1 && methods.size() < MAX_ANONYMOUS_MEMBERS && this.selector.maybe(Feature.ANONYMOUS_METHOD)) {
				Type returnType = this.random.nextInt(4) == 0 ? null : this.typeCreator.createType();
				String name = "own" + members.nextName().substring("vvv".length());
				AnonymousClassExpression.Method method = this.createAnonymousMethod(this.createObjectType(returnType, this.creator.chooseThrown()), name, false, members, depth);
				methods.add(method);
				// only now, so it doesn't call itself
				current.ownMethods.add(method.declaration());
			}
			for (FunctionalType method : implemented) {
				if (type instanceof ClassType declared) {
					current.parent = new SuperExpression(declared, declared.isInterface() ? declared.name() : null);
					current.overridden = this.creator.declaration(declared).callableBySuper(declared).stream()
						.filter(candidate -> candidate.name().equals(method.method())).findFirst().orElse(null);
				}
				methods.add(this.createAnonymousMethod(method, method.method(), true, members, depth));
			}
		} finally {
			this.creator.exceptions().exit();
			this.lambda = surroundingLambda;
			this.lambdaOuterVars.remove(this.lambdaOuterVars.size() - 1);
			this.anonymousClasses.remove(this.anonymousClasses.size() - 1);
			if (superclass != null) {
				this.anonymousSuperclasses.remove(this.anonymousSuperclasses.size() - 1);
			}
		}
		List<Type> typeArguments = type instanceof ClassType declared ? declared.typeArguments() : ((FunctionalType) type).typeArguments();
		boolean diamond = typed && this.javaVersion() >= 9 && typeArguments.stream().noneMatch(WildcardType.class::isInstance) && this.random.nextBoolean();
		return new AnonymousClassExpression(type, superclass == null ? null : superclass.outer(), superclass == null ? List.of() : superclass.arguments(), diamond, fields, initializer, methods);
	}

	/**
	 * What an anonymous subclass can use: those it inherits can hide the ones around it.
	 */
	private VarsEntry withInheritedFields(NestedClass superclass, ClassType type, VarsEntry vars) {
		VarsEntry out = new VarsEntry();
		vars.vars.forEach((var, state) -> {
			Var accessible = var.isField() && superclass.hidesField(var.name()) ? this.creator.qualified(var, this.creator.innermostClass()) : var;
			if (accessible != null) {
				out.vars.put(accessible, state);
			}
		});
		superclass.inheritableFields(type).forEach(field -> {
			// one of its own, as the field of another instance is a different one
			Var inherited = field.withName(field.name(), field.finalType());
			this.inheritedByAnonymousClasses.add(inherited);
			out.create(inherited, true);
		});
		return out;
	}

	private AnonymousClassExpression.Method createAnonymousMethod(FunctionalType type, String name, boolean implementing, VarsEntry members, int depth) {
		VarsEntry body = members.copy();
		List<Var> parameters = new ArrayList<>();
		for (Type parameterType : type.parameters()) {
			Var parameter = new Var(body.nextName(), parameterType, this.chooseFinal(FinalType.NOT_FINAL));
			body.create(parameter, true);
			parameters.add(parameter);
		}
		boolean completes = this.random.nextInt(4) != 0 || !this.selector.canChoose(Feature.THROW);
		this.creator.exceptions().enter(type.thrown());
		Scope block = this.creator.createBody(completes, true, type.returnType(), BODY_SIZE, body.freeze());
		Expression result = completes && type.returnType() != null ? this.createExpression(type.returnType(), block.varsEntry(), depth - 1) : null;
		this.creator.exceptions().exit();
		return new AnonymousClassExpression.Method(
			new Members.Method(null, name, false, List.of(), parameters, false, type.returnType(), type.thrown()), implementing, block.statements(), result);
	}

	private LambdaExpression createLambda(FunctionalType type, VarsEntry vars, int depth) {
		VarsEntry body = capturable(vars);
		Set<Var> outer = new HashSet<>(body.vars.keySet());
		List<Var> parameters = new ArrayList<>();
		for (Type parameterType : type.parameters()) {
			boolean unnamed = this.selector.maybe(Feature.UNNAMED);
			Var parameter = new Var(unnamed ? Var.UNNAMED : body.nextName(), parameterType, FinalType.NOT_FINAL);
			if (!unnamed) {
				body.create(parameter, true);
			}
			parameters.add(parameter);
		}
		body.freeze();
		boolean varParameters = !parameters.isEmpty() && this.javaVersion() >= 11 && this.selector.maybe(Feature.VAR);

		this.lambdaOuterVars.add(outer);
		Object surroundingLambda = this.lambda;
		this.lambda = new Object();
		this.lambdaNesting++;
		this.creator.exceptions().enter(type.thrown());
		try (var ignored = this.selector.enter(Frame.LAMBDA)) {
			if (type.returnType() == null) {
				Scope block = this.creator.createBody(this.random.nextInt(4) != 0, true, null, BODY_SIZE, body);
				return new LambdaExpression(type, parameters, varParameters, null, block.statements(), null);
			} else if (this.random.nextBoolean()) {
				return new LambdaExpression(type, parameters, varParameters, this.createExpression(type.returnType(), body, depth - 1), null, null);
			} else {
				boolean completes = this.random.nextInt(4) != 0 || !this.selector.canChoose(Feature.THROW);
				Scope block = this.creator.createBody(completes, true, type.returnType(), BODY_SIZE, body);
				Expression result = completes ? this.createExpression(type.returnType(), block.varsEntry(), depth - 1) : null;
				return new LambdaExpression(type, parameters, varParameters, null, block.statements(), result);
			}
		} finally {
			this.creator.exceptions().exit();
			this.lambdaNesting--;
			this.lambda = surroundingLambda;
			this.lambdaOuterVars.remove(this.lambdaOuterVars.size() - 1);
		}
	}

	// ---- statement expressions

	/**
	 * An expression that is useful as a statement on its own. May assign variables in {@code vars}.
	 */
	Expression createStandaloneExpression(VarsEntry vars) {
		assert !vars.isFrozen();
		List<Var> modifiable = new ArrayList<>();
		List<Var> numeric = new ArrayList<>();
		List<Var> compoundable = new ArrayList<>();
		for (Map.Entry<Var, VarState> entry : vars.vars.entrySet()) {
			Var var = entry.getKey();
			boolean assigned = entry.getValue().isDefiniteAssigned();
			if (assigned && var.type() instanceof ArrayType a && this.usableAs(a.base()) instanceof PrimitiveTypes p && p.isNumeric()) {
				// element assignments don't modify the variable itself
				numeric.add(var);
				if (isCompoundable(a.base())) {
					compoundable.add(var);
				}
			}
			// javac takes any blank final in a compact constructor for a field of the record
			if (!this.creator.inCompactConstructor() && var.canInitialize(entry.getValue()) && this.typeCreator.isCreatable(var.type())) {
				modifiable.add(var);
				continue;
			}
			if (!this.canModify(var) || !this.typeCreator.isCreatable(var.type())) {
				continue;
			}
			modifiable.add(var);
			if (assigned && this.usableAs(var.type()) instanceof PrimitiveTypes p) {
				if (isCompoundable(var.type())) {
					compoundable.add(var);
				}
				if (p.isNumeric()) {
					numeric.add(var);
				}
			} else if (assigned && var.type() == BasicType.STRING) {
				compoundable.add(var);
			}
		}

		Options options = new Options();
		options.add(Feature.PRINT, () -> this.createPrint(vars));
		List<Supplier<Expression>> memberFields = this.classes.fields(vars, this.typeCreator::isCreatable, true);
		if (!modifiable.isEmpty() || !memberFields.isEmpty()) {
			options.add(Feature.ASSIGN, () -> {
				if (modifiable.isEmpty() || !memberFields.isEmpty() && this.random.nextInt(3) == 0) {
					Expression field = this.pick(memberFields).get();
					return new AssignExpression(field, null, this.createAssigned(field.type(), vars));
				}
				Var target = this.pick(modifiable);
				// modify first, so a lambda in the value can't capture the target
				Expression targetExpression = target.finalType().isFinal() ? new VariableExpression(target) : this.modify(target);
				Expression value = this.createAssigned(target.type(), vars);
				vars.assign(target);
				return new AssignExpression(targetExpression, null, value);
			});
		}
		List<Supplier<Expression>> compoundableFields = this.classes.fields(vars, t -> t == BasicType.STRING || this.usableAs(t) != null && isCompoundable(t), true);
		if (!compoundable.isEmpty() || !compoundableFields.isEmpty()) {
			options.add(Feature.COMPOUND_ASSIGN, () -> compoundable.isEmpty() || !compoundableFields.isEmpty() && this.random.nextInt(3) == 0
				? this.createCompoundAssign(this.pick(compoundableFields).get(), vars, DEFAULT_DEPTH)
				: this.createCompoundAssign(this.pick(compoundable), vars, DEFAULT_DEPTH));
		}
		List<Supplier<Expression>> numericFields = this.classes.fields(vars, t -> this.usableAs(t) instanceof PrimitiveTypes p && p.isNumeric(), true);
		if (!numeric.isEmpty() || !numericFields.isEmpty()) {
			options.add(Feature.INCREMENT, () -> {
				Expression target;
				if (numeric.isEmpty() || !numericFields.isEmpty() && this.random.nextInt(3) == 0) {
					target = this.pick(numericFields).get();
				} else {
					Var var = this.pick(numeric);
					target = var.type() instanceof ArrayType ? this.elementOf(var, vars) : this.modify(var);
				}
				return new UnaryOperatorExpression(target, this.pick(List.of(
					UnaryOperatorExpression.Operator.PRE_INCREMENT, UnaryOperatorExpression.Operator.PRE_DECREMENT,
					UnaryOperatorExpression.Operator.POST_INCREMENT, UnaryOperatorExpression.Operator.POST_DECREMENT)));
			});
		}
		if (this.creator.recursion(vars) != null && this.creator.recursion(vars).isGuarded()) {
			List<MethodInstance> recursive = this.selectable(this.creator.recursiveMethods(vars), vars);
			if (!recursive.isEmpty()) {
				options.add(Feature.RECURSION_CALL, () -> {
					this.creator.recursion(vars).addCall();
					return this.createCall(this.pick(recursive), vars, DEFAULT_DEPTH - 1, false);
				});
			}
		}
		List<MethodInstance> methods = this.selectable(this.callableMethods(), vars);
		if (!methods.isEmpty()) {
			options.add(Feature.CALL, () -> this.createCall(this.pick(methods), vars, DEFAULT_DEPTH - 1, false));
		}
		List<Supplier<Expression>> memberCalls = this.memberCalls(vars, returned -> true, DEFAULT_DEPTH - 1);
		if (!memberCalls.isEmpty()) {
			options.add(Feature.CALL, () -> this.pick(memberCalls).get());
		}
		List<Var> lists = readable(vars, ListType.class::isInstance);
		if (!lists.isEmpty()) {
			options.add(Feature.LIST_CALL, () -> this.lists.createStatement(this.pick(lists), vars, DEFAULT_DEPTH - 1));
		}
		List<Var> maps = readable(vars, t -> t instanceof MapType || t instanceof EntryType);
		if (!maps.isEmpty()) {
			options.add(Feature.MAP_CALL, () -> this.maps.createStatement(this.pick(maps), vars, DEFAULT_DEPTH - 1, this.canPassFunctions()));
		}
		List<Var> optionals = readable(vars, OptionalType.class::isInstance);
		if (!optionals.isEmpty() && this.canPassFunctions()) {
			options.add(Feature.OPTIONAL_CALL, () -> this.optionals.createStatement(this.pick(optionals), vars, DEFAULT_DEPTH - 1));
		}
		if (this.canStream()) {
			options.add(Feature.STREAM, () -> this.streams.createStatement(vars, DEFAULT_DEPTH - 1));
		}
		List<Var> functions = readable(vars, FunctionalType.class::isInstance);
		if (!functions.isEmpty()) {
			options.add(Feature.FUNCTIONAL_CALL, () -> this.callFunction(this.pick(functions), vars, DEFAULT_DEPTH));
		}
		options.addBody(Feature.RUN_LAMBDA, () -> new InstanceMethodInvocationExpression(
			this.castFunction(FunctionalType.RUNNABLE, this.createLambda(FunctionalType.RUNNABLE, vars, DEFAULT_DEPTH)),
			FunctionalType.RUNNABLE.method(), List.of(), null));
		if (this.canNestAnonymousClass()) {
			options.addBody(Feature.ANONYMOUS_CALL, () -> this.createAnonymousCall(this.random.nextBoolean()
				? FunctionalType.RUNNABLE : this.createObjectType(null, this.chooseThrownHere()), vars, DEFAULT_DEPTH));
		}
		return options.pick();
	}

	/**
	 * The implicit cast of a compound assignment can't narrow and box, so {@code b += 1} isn't allowed for a Byte.
	 */
	private static boolean isCompoundable(Type type) {
		return !(type instanceof PrimitiveTypes.Boxed boxed) || boxed.type().promoted() == boxed.type();
	}

	private Expression createCompoundAssign(Var var, VarsEntry vars, int depth) {
		// modify first, so a lambda in the value can't capture the target
		return this.createCompoundAssign(var.type() instanceof ArrayType ? this.elementOf(var, vars) : this.modify(var), vars, depth);
	}

	private Expression createCompoundAssign(Expression target, VarsEntry vars, int depth) {
		if (target.type() == BasicType.STRING) {
			return new AssignExpression(target, BinaryOperatorExpression.Operator.ADD,
				this.createExpression(this.randomPrintablePrimitiveOrString(), vars, depth));
		}
		PrimitiveTypes type = PrimitiveTypes.unboxed(target.type());
		boolean boxed = target.type() instanceof PrimitiveTypes.Boxed;
		BinaryOperatorExpression.Operator op;
		PrimitiveTypes valueType;
		if (type == PrimitiveTypes.BOOLEAN) {
			op = this.pick(List.of(BinaryOperatorExpression.Operator.AND, BinaryOperatorExpression.Operator.OR, BinaryOperatorExpression.Operator.XOR));
			valueType = PrimitiveTypes.BOOLEAN;
		} else if (type.isIntegral() && this.random.nextInt(3) == 0) {
			op = this.pick(List.of(
				BinaryOperatorExpression.Operator.AND, BinaryOperatorExpression.Operator.OR, BinaryOperatorExpression.Operator.XOR,
				BinaryOperatorExpression.Operator.SHL, BinaryOperatorExpression.Operator.SHR, BinaryOperatorExpression.Operator.USHR));
			// a shift has the type of its left operand
			valueType = this.pick(boxed && !op.isShift() ? withoutNarrowing(INTEGRAL_TYPES, type) : INTEGRAL_TYPES);
		} else {
			op = this.pick(List.of(
				BinaryOperatorExpression.Operator.ADD, BinaryOperatorExpression.Operator.SUB, BinaryOperatorExpression.Operator.MUL,
				BinaryOperatorExpression.Operator.DIV, BinaryOperatorExpression.Operator.MOD));
			// compound assignment casts implicitly, so any numeric value works, except to a boxed type
			valueType = this.random.nextInt(3) == 0 ? this.pick(boxed ? withoutNarrowing(NUMERIC_TYPES, type) : NUMERIC_TYPES) : type;
		}
		Expression value = this.random.nextBoolean()
			? this.createPrimitiveConstantExpression(valueType)
			: this.createExpression(valueType, vars, depth);
		return new AssignExpression(target, op, value);
	}

	private static List<PrimitiveTypes> withoutNarrowing(List<PrimitiveTypes> types, PrimitiveTypes to) {
		return types.stream().filter(from -> from == to || isWidening(from, to)).toList();
	}

	private Expression createPrint(VarsEntry vars) {
		boolean numbers = this.selector.canChoose(Feature.NUMBER) && this.selector.canChoose(Feature.TERNARY);
		List<Var> printable = readable(vars, type -> this.creator.isPrintable(type) && this.canCallObjectMethods(type) || numbers && type == BasicType.OBJECT);
		Expression value;
		if (!printable.isEmpty() && this.random.nextInt(4) != 0) {
			Var var = this.pick(printable);
			value = this.read(var);
			if (var.type() instanceof ArrayType array) {
				value = new StaticMethodInvocationExpression(BasicType.ARRAYS, array.depth() > 1 ? "deepToString" : "toString", List.of(value), BasicType.STRING);
			} else if (var.type() == BasicType.OBJECT) {
				// the text of other objects can be an identity hash code
				this.selector.record(Feature.TERNARY);
				value = new TernaryExpression(new InstanceofExpression(value, BasicType.NUMBER, null), value, new LiteralExpression(BasicType.OBJECT, null), BasicType.OBJECT);
			}
		} else {
			value = this.createPrintable(vars);
		}
		return createPrintExpression(value);
	}

	/**
	 * An argument for {@code println}, or the detail of an assert: both are overloaded for primitives and Object.
	 */
	Expression createPrintable(VarsEntry vars) {
		Type type = this.randomPrintablePrimitiveOrString();
		Expression value = this.createExpression(type, vars);
		return type instanceof PrimitiveTypes primitive ? Boxing.overloadedArgument(primitive, value) : value;
	}

	static Expression createPrintExpression(Expression expression) {
		return new InstanceMethodInvocationExpression(
			new StaticFieldAccessExpression(BasicType.SYSTEM, "out", new BasicType("PrintStream")),
			"println",
			List.of(expression),
			null
		);
	}

	// ---- loops

	public Expression buildCondition(Var var) {
		PrimitiveTypes type = PrimitiveTypes.unboxed(var.type());
		return new CompareBinaryOperatorExpression(
			this.read(var), this.createPrimitiveConstantExpression(type),
			this.pick(List.of(CompareBinaryOperatorExpression.Operator.values())));
	}

	/**
	 * The update of a counting for loop. Generate it before the body, as it modifies the variable.
	 */
	public Expression buildLoopUpdate(Var var) {
		PrimitiveTypes type = PrimitiveTypes.unboxed(var.type());
		Expression target = this.modify(var);
		return switch (this.random.nextInt(isCompoundable(var.type()) ? 4 : 2)) {
			case 0 -> new UnaryOperatorExpression(target, UnaryOperatorExpression.Operator.POST_INCREMENT);
			case 1 -> new UnaryOperatorExpression(target, UnaryOperatorExpression.Operator.PRE_DECREMENT);
			default -> new AssignExpression(target, this.pick(List.of(
				BinaryOperatorExpression.Operator.ADD, BinaryOperatorExpression.Operator.SUB,
				BinaryOperatorExpression.Operator.MUL, BinaryOperatorExpression.Operator.DIV)),
				this.createPrimitiveConstantExpression(type));
		};
	}

	// ---- literals and constants

	/**
	 * A constant expression, which can use the constants among the variables and those of interfaces.
	 */
	Expression createConstant(Type type, VarsEntry vars) {
		return this.constants.create(type, this.readableConstants(vars));
	}

	/**
	 * Replaces a literal as a case label.
	 *
	 * @param selector the type of what the switch is on
	 */
	Expression maybeConstantLabel(Expression label, Type selector, VarsEntry vars) {
		return label.isConstant() && this.selector.maybe(Feature.SWITCH_CONSTANT)
			? this.constants.createLabel(selector, this.readableConstants(vars)) : label;
	}

	private List<Expression> readableConstants(VarsEntry vars) {
		List<Var> out = new ArrayList<>(readable(vars, ConstantExpressions::canBeConstant));
		List.of(PrimitiveTypes.values()).forEach(type -> out.addAll(this.interfaces.constants(type)));
		out.addAll(this.interfaces.constants(BasicType.STRING));
		return out.stream().filter(var -> var.constantValue() != null).<Expression>map(VariableExpression::new).toList();
	}

	public LiteralExpression createPrimitiveConstantExpression(PrimitiveTypes type) {
		return this.literals.create(type);
	}

	public LiteralExpression createRandomString(int size) {
		return this.literals.createString(size);
	}

	public List<String> enumConstants(Type type) {
		return type instanceof EnumType declared ? declared.constants() : this.elementTypeConstants();
	}

	/**
	 * The constants that exist in the targeted java version.
	 */
	private List<String> elementTypeConstants() {
		List<String> out = new ArrayList<>(ELEMENT_TYPES_8);
		if (this.javaVersion() >= 9) {
			out.add("MODULE");
		}
		if (this.javaVersion() >= 16) {
			out.add("RECORD_COMPONENT");
		}
		return out;
	}

	private Type randomPrintablePrimitiveOrString() {
		return this.random.nextInt(4) == 0 ? BasicType.STRING : this.typeCreator.createPrimitiveType();
	}

	/**
	 * Weighted alternatives, mixing fixed weights with configurable features.
	 */
	private final class Options {
		private final List<Double> weights = new ArrayList<>();
		private final List<Supplier<Expression>> makers = new ArrayList<>();
		private final List<Feature> features = new ArrayList<>();

		void add(double weight, Supplier<Expression> maker) {
			this.add(weight, maker, null);
		}

		void add(Feature feature, Supplier<Expression> maker) {
			this.add(ExpressionCreator.this.selector.weight(feature), maker, feature);
		}

		/**
		 * A feature with a statement body; not offered when bodies are already nested too deep.
		 */
		void addBody(Feature feature, Supplier<Expression> maker) {
			if (ExpressionCreator.this.bodyNesting < MAX_BODY_NESTING) {
				this.add(feature, () -> {
					ExpressionCreator.this.bodyNesting++;
					try {
						return maker.get();
					} finally {
						ExpressionCreator.this.bodyNesting--;
					}
				});
			}
		}

		private void add(double weight, Supplier<Expression> maker, Feature feature) {
			if (weight > 0) {
				this.weights.add(weight);
				this.makers.add(maker);
				this.features.add(feature);
			}
		}

		Expression pick() {
			double total = this.weights.stream().mapToDouble(Double::doubleValue).sum();
			if (total == 0) {
				throw new GenerationRejected("No allowed expression inside " + ExpressionCreator.this.selector.frames());
			}
			double pick = ExpressionCreator.this.random.nextDouble(total);
			int i = 0;
			while (i < this.weights.size() - 1 && (pick -= this.weights.get(i)) >= 0) {
				i++;
			}
			Feature feature = this.features.get(i);
			if (feature == null) {
				return this.makers.get(i).get();
			}
			ExpressionCreator.this.selector.record(feature);
			try (var ignored = ExpressionCreator.this.selector.enter(feature)) {
				return this.makers.get(i).get();
			}
		}
	}
}
