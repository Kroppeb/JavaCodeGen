package org.vineflower.javacodegen.config;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A choice the generator can make. The key is what config files, rules and limits refer to.
 * <p>
 * Features of the same {@link Group} compete with each other; a "maybe" feature
 * (group {@link Group#MAYBE}) competes against a fixed weight of 1 for "don't".
 */
public enum Feature {
	// statements
	LABEL("label", Group.STATEMENT, 2),
	IF("if", Group.STATEMENT, 3),
	WHILE("while", Group.STATEMENT, 2),
	DO_WHILE("doWhile", Group.STATEMENT, 1.5),
	FOR("for", Group.STATEMENT, 2),
	SCOPE("scope", Group.STATEMENT, 1),
	SYNC("sync", Group.STATEMENT, 2),
	TRY("try", Group.STATEMENT, 4),
	FOREACH("foreach", Group.STATEMENT, 2),
	SWITCH("switch", Group.STATEMENT, 2),

	// simple statements
	EMPTY("empty", Group.SIMPLE_STATEMENT, 0.05),
	VAR_DEF("varDef", Group.SIMPLE_STATEMENT, 0.33),
	EXPRESSION_STATEMENT("expressionStatement", Group.SIMPLE_STATEMENT, 0.62),
	// rare, as a failing one ends the run
	ASSERT("assert", Group.SIMPLE_STATEMENT, 0.01),

	// statements that don't complete normally
	RETURN("return", Group.JUMP, 1),
	THROW("throw", Group.JUMP, 1),
	BREAK("break", Group.JUMP, 1),
	CONTINUE("continue", Group.JUMP, 1),

	SWITCH_STRING("switch.string", Group.SWITCH_KIND, 1),
	SWITCH_INT("switch.int", Group.SWITCH_KIND, 1),
	SWITCH_ENUM("switch.enum", Group.SWITCH_KIND, 1),
	SWITCH_PATTERN("switch.pattern", Group.SWITCH_KIND, 1, 21),

	// another enum declaration, up to two
	ENUM("enum", Group.MAYBE, 0.6),
	// fields that the constants of an enum give a value, A(1)
	ENUM_FIELD("enum.field", Group.MAYBE, 0.7),
	// another method of an enum, up to two; it can be abstract when the constants can have a body
	ENUM_METHOD("enum.method", Group.MAYBE, 0.5),
	// a body of a constant, A { ... }, which overrides methods of the enum
	ENUM_BODY("enum.body", Group.MAYBE, 0.3),
	// another record declaration, up to two
	RECORD("record", Group.MAYBE, 0.7, 16),
	// Point(int x, var y) instead of Point p, also for a component that is a record
	RECORD_PATTERN("record.pattern", Group.MAYBE, 1.5, 21),
	// a sealed interface that some of the records and enums implement
	SEALED("sealed", Group.MAYBE, 0.5, 17),
	// a method in that interface
	SEALED_METHOD("sealed.method", Group.MAYBE, 1),
	// another sealed interface, with type parameters; only with generic
	SEALED_GENERIC("sealed.generic", Group.MAYBE, 0.3, 17),
	// another nested class, up to three
	CLASS("class", Group.MAYBE, 0.8),
	// an inner class, which has an instance of the outer one, against a static class
	CLASS_INNER("class.inner", Group.MAYBE, 1),
	// a nested class or interface that is a member of another one
	CLASS_NESTED("class.nested", Group.MAYBE, 0.4),
	// a superclass for a nested class, one of the earlier ones
	CLASS_EXTENDS("class.extends", Group.MAYBE, 1.5),
	// an override of an inherited method, for each of them
	CLASS_OVERRIDE("class.override", Group.MAYBE, 1.5),
	// abstract for a class that another one extends, and for some of its methods
	CLASS_ABSTRACT("class.abstract", Group.MAYBE, 0.5),
	// another field of a nested class, up to four
	CLASS_FIELD("class.field", Group.MAYBE, 2),
	// another constructor of a nested class, up to three
	CLASS_CONSTRUCTOR("class.constructor", Group.MAYBE, 1),
	// statements before this(...) or super(...) in a constructor
	CLASS_CONSTRUCTOR_PROLOGUE("class.constructor.prologue", Group.MAYBE, 0.3, 25),
	// another method of a nested class, up to three
	CLASS_METHOD("class.method", Group.MAYBE, 1),
	// private for a field, constructor or method of a nested class
	CLASS_PRIVATE("class.private", Group.MAYBE, 0.3),
	// a generated field or method that is a static one of a nested class
	CLASS_STATIC("class.static", Group.MAYBE, 0.25),
	// static { ... } in a nested class
	CLASS_STATIC_BLOCK("class.staticBlock", Group.MAYBE, 0.1),
	// type parameters for a nested class; only with generic
	CLASS_GENERIC("class.generic", Group.MAYBE, 0.3),
	// a nested class that is an exception; not a generic one or one that extends another class
	EXCEPTION("exception", Group.MAYBE, 0.2),
	// such an exception for a throw or catch, against one of the library
	EXCEPTION_USED("exception.used", Group.MAYBE, 1),
	// a checked exception for such a class or a throw, against an unchecked one
	EXCEPTION_CHECKED("exception.checked", Group.MAYBE, 0.5),
	// a nested type that is AutoCloseable
	CLOSEABLE("closeable", Group.MAYBE, 0.2),
	// a nested type that is Comparable to itself
	COMPARABLE("comparable", Group.MAYBE, 0.15),
	// an override of toString, equals or hashCode in a class, record or enum, for each of them
	OBJECT_METHOD("object.method", Group.MAYBE, 0.15),
	// a nested type that is Iterable; only with generic
	ITERABLE("iterable", Group.MAYBE, 0.2),
	// a nested class that is an Iterator; only with generic
	ITERATOR("iterator", Group.MAYBE, 0.1),
	// another interface with methods of its own, up to two
	INTERFACE("interface", Group.MAYBE, 0.4),
	// another method of such an interface, up to three
	INTERFACE_METHOD("interface.method", Group.MAYBE, 2),
	// a default method, against an abstract one
	INTERFACE_DEFAULT("interface.default", Group.MAYBE, 0.8),
	// another constant of such an interface, up to two
	INTERFACE_CONSTANT("interface.constant", Group.MAYBE, 0.3),
	// type parameters for such an interface; only with generic
	INTERFACE_GENERIC("interface.generic", Group.MAYBE, 0.3),
	// a generated method that is a static one of an interface
	INTERFACE_STATIC("interface.static", Group.MAYBE, 0.2),
	// an interface for a class, record or enum to implement or for another interface to extend, for each of them, up to two
	INTERFACE_IMPLEMENTED("interface.implemented", Group.MAYBE, 1),
	// a class declared in a block, before any of its statements
	LOCAL_CLASS("local.class", Group.MAYBE, 0.03),
	LOCAL_RECORD("local.record", Group.MAYBE, 0.01, 16),
	LOCAL_ENUM("local.enum", Group.MAYBE, 0.01, 16),
	LOCAL_INTERFACE("local.interface", Group.MAYBE, 0.01, 16),
	// another field, up to six; 1.5 against 1 gives 1.4 on average
	FIELD("field", Group.MAYBE, 1.5),
	// a field that is a constant with a constant expression as its value
	CONSTANT("constant", Group.MAYBE, 0.3),

	// another method, up to three, that later ones and the test method can call
	METHOD("method", Group.MAYBE, 1.5),
	// a parameter for the depth, and calls of itself and other such methods with a smaller one
	RECURSION("recursion", Group.MAYBE, 0.2),
	// a last parameter like int... values
	METHOD_VARARGS("method.varargs", Group.MAYBE, 0.3),
	// a method with the name of an earlier one, method1(int) and method1(Object)
	METHOD_OVERLOAD("method.overload", Group.MAYBE, 0.3),
	// another checked exception that a method or constructor declares, up to two
	METHOD_THROWS("method.throws", Group.MAYBE, 0.25),
	// one array for that parameter, against separate arguments
	METHOD_VARARGS_ARRAY("method.varargsArray", Group.MAYBE, 0.3),

	// a for-each over a List instead of an array
	FOREACH_LIST("foreach.list", Group.MAYBE, 1),
	// a for-each over the entries, keys or values of a Map
	FOREACH_MAP("foreach.map", Group.MAYBE, 0.5),
	// a for-each over an instance of a generated class or record
	FOREACH_ITERABLE("foreach.iterable", Group.MAYBE, 1),
	// a for with an iterator, for (Iterator<String> i = ...; i.hasNext(); )
	FOR_ITERATOR("for.iterator", Group.MAYBE, 0.15),

	TRY_RESOURCE("try.resource", Group.MAYBE, 0.5),
	// another resource of the same try, up to three
	TRY_RESOURCE_EXTRA("try.resource.extra", Group.MAYBE, 0.4),
	// an existing variable as the resource, try (vvv1)
	TRY_RESOURCE_VARIABLE("try.resource.variable", Group.MAYBE, 0.5, 9),
	// a finally block, with or without catch clauses; otherwise only catch clauses
	TRY_FINALLY("try.finally", Group.MAYBE, 2),
	CATCH_MULTI("catch.multi", Group.MAYBE, 0.3),
	CATCH_EXTRA("catch.extra", Group.MAYBE, 0.5),
	// a synchronized statement on the value of an expression, against this
	SYNC_VALUE("sync.value", Group.MAYBE, 0.5),
	// keep a switch statement without any case when one comes up, instead of giving it one
	SWITCH_EMPTY("switch.empty", Group.MAYBE, 1),
	// a constant expression as a label of a switch over ints or strings, against a literal
	SWITCH_CONSTANT("switch.constant", Group.MAYBE, 0.3),
	// in a pattern switch, case null after a type pattern case, instead of only before them
	SWITCH_NULL_AFTER_PATTERN("switch.nullAfterPattern", Group.MAYBE, 1),
	// a switch whose only label is default, instead of giving it a second branch; only decided for
	// kinds with one label per branch (pattern switches), the others get more labels by chance
	SWITCH_DEFAULT_ONLY("switch.defaultOnly", Group.MAYBE, 1),
	// creates an instance of a local class at the end of its block when nothing else has
	LOCAL_CLASS_CREATED("local.class.created", Group.MAYBE, 9),
	// reads a block's own locals at its end, so each gets a LocalVariableTable entry: javac drops the
	// entry of a local declared by the last code of its block, and Vineflower then guesses its type
	// and name; 1 against 1 reads them in every other block that completes normally
	READ_LOCALS("readLocals", Group.MAYBE, 0),

	// expression statements
	ASSIGN("assign", Group.STATEMENT_EXPRESSION, 3),
	COMPOUND_ASSIGN("compoundAssign", Group.STATEMENT_EXPRESSION, 3),
	INCREMENT("increment", Group.STATEMENT_EXPRESSION, 1.5),
	// ++ or -- on a variable read inside an expression; 0.2 against 1 is one in six reads
	INLINE_INCREMENT("inlineIncrement", Group.MAYBE, 0.2),
	// an assignment used as a value, a = b = 3 or while ((a = b + 1) > 0), also a compound one or of an array element
	INLINE_ASSIGN("inlineAssign", Group.EXPRESSION, 0.4),
	PRINT("print", Group.STATEMENT_EXPRESSION, 2),
	// list.add(x), list.remove(0), list.forEach(f), ...
	LIST_CALL("list.call", Group.STATEMENT_EXPRESSION, 1.5),
	// map.put(x, y), map.merge(x, y, f), map.forEach(f), entry.setValue(x), ..., also as an expression
	MAP_CALL("map.call", Group.EXPRESSION, 1),
	// optional.orElse(x), optional.map(f).orElse(x), ..., also as a statement
	OPTIONAL_CALL("optional.call", Group.EXPRESSION, 1),
	RUN_LAMBDA("lambda.run", Group.STATEMENT_EXPRESSION, 0.5),

	// expressions producing a value, on top of literals and variables
	BINARY("binary", Group.EXPRESSION, 1),
	CONCAT("concat", Group.EXPRESSION, 1),
	TERNARY("ternary", Group.EXPRESSION, 0.3),
	CAST("cast", Group.EXPRESSION, 0.3),
	// (Runnable & Serializable) () -> ..., of a lambda or method reference
	CAST_INTERSECTION("cast.intersection", Group.MAYBE, 0.02),
	// a number of any type as the value of an Object or Number, and variables of type Number; it shows which
	// type a ternary or switch with results of several numeric types gets
	NUMBER("number", Group.EXPRESSION, 1),
	// a call of a generated method, as an expression of its return type or as a statement
	CALL("call", Group.EXPRESSION, 1),
	// a call of a recursive method in one
	RECURSION_CALL("recursion.call", Group.EXPRESSION, 4),
	// a call of a variable of a functional interface, as an expression of its return type or as a statement
	FUNCTIONAL_CALL("functional.call", Group.EXPRESSION, 3),
	SWITCH_EXPRESSION("switchExpr", Group.EXPRESSION, 0.2, 14),
	// ((IntSupplier) () -> 3).getAsInt()
	LAMBDA("lambda", Group.EXPRESSION, 0.2),
	// a value of a functional interface, as a lambda or as a method reference
	LAMBDA_VALUE("lambda.value", Group.EXPRESSION, 1),
	METHOD_REFERENCE("methodReference", Group.EXPRESSION, 1),
	// such a value as an anonymous class, new IntSupplier() { ... }
	ANONYMOUS("anonymous", Group.EXPRESSION, 0.5),
	// a value of a nested class, as an anonymous subclass of it that overrides some of its methods
	ANONYMOUS_SUBCLASS("anonymous.subclass", Group.EXPRESSION, 0.5),
	// new IntSupplier() { ... }.getAsInt(), or of an Object with a method of its own
	ANONYMOUS_CALL("anonymous.call", Group.EXPRESSION, 0.1),
	// another field of an anonymous class, up to two
	ANONYMOUS_FIELD("anonymous.field", Group.MAYBE, 0.7),
	// another method of an anonymous class that its own code can call, up to two
	ANONYMOUS_METHOD("anonymous.method", Group.MAYBE, 0.4),
	// a limit of its type, NaN, or a character that needs an escape, in place of an ordinary literal
	LITERAL_SPECIAL("literal.special", Group.MAYBE, 0.1),
	// a string literal as a text block
	TEXT_BLOCK("textBlock", Group.MAYBE, 0.1, 15),
	// a call of a method of String: length, charAt, substring, equals, ...
	STRING_CALL("string.call", Group.EXPRESSION, 0.4),
	// new StringBuilder().append(1).reverse().toString()
	STRING_BUILDER("string.builder", Group.EXPRESSION, 0.2),
	// an object as text, "a" + object
	OBJECT_TEXT("object.text", Group.EXPRESSION, 0.3),
	// a chain of calls on a Stream or IntStream, also as a statement
	STREAM("stream", Group.EXPRESSION, 0.15),
	// new int[]{1, 2}, against new int[2]
	ARRAY_INITIALIZER("arrayInitializer", Group.EXPRESSION, 1.5),
	// new int[2][3], for each dimension against leaving out its length
	ARRAY_DIMENSIONS("array.dimensions", Group.MAYBE, 0.5),
	ARRAY_LENGTH("array.length", Group.EXPRESSION, 0.5),
	ARRAY_CLONE("array.clone", Group.EXPRESSION, 0.2),
	CLASS_LITERAL("classLiteral", Group.EXPRESSION, 0.05),
	// a call of a static method of the library, like Math.max
	LIBRARY_CALL("library.call", Group.EXPRESSION, 0.3),
	INSTANCEOF("instanceof", Group.EXPRESSION, 0.3),
	INSTANCEOF_PATTERN("instanceof.pattern", Group.MAYBE, 1, 16),
	// use a pattern's bindings wherever they're in scope, like after if (!(o instanceof Integer i)) return;
	// not a choice of its own: 0 only uses them in a condition right after the test, o instanceof Integer i && i > 3
	INSTANCEOF_SCOPE("instanceof.scope", Group.MAYBE, 1, 16),
	// a numeric cast to a wider type, e.g. (float) of a byte, against one that isn't
	CAST_WIDENING("cast.widening", Group.MAYBE, 1),
	// a cast that boxes a primitive or String into an Object value; not a choice of its own, so its weight
	// only turns it on or off, without changing what other seeds generate
	CAST_OBJECT("cast.object", Group.MAYBE, 1),
	// keep a ternary whose condition came out as a constant, instead of generating another condition
	TERNARY_CONSTANT("ternary.constant", Group.MAYBE, 1),
	// a value cast to Object as operand, rather than an Object variable
	INSTANCEOF_CAST("instanceof.cast", Group.MAYBE, 1),
	SWITCH_EXPRESSION_BLOCK("switchExpr.block", Group.MAYBE, 0.7, 14),
	// no default in a switch expression over an enum or sealed interface of the class, but cases for every value
	SWITCH_EXPRESSION_EXHAUSTIVE("switchExpr.exhaustive", Group.MAYBE, 1.5, 14),
	// a catch parameter, for-each variable, lambda parameter or pattern binding named _, which can't be read
	UNNAMED("unnamed", Group.MAYBE, 0.3, 22),
	// several patterns in one case label, case Integer _, Long _; they have to be unnamed
	SWITCH_MULTI_PATTERN("switch.multiPattern", Group.MAYBE, 0.5, 22),
	// a guard on a pattern case, case Integer x when x > 3
	SWITCH_GUARD("switch.guard", Group.MAYBE, 0.5, 21),
	// the last catch clause catches Throwable, instead of Exception or RuntimeException
	CATCH_THROWABLE("catch.throwable", Group.MAYBE, 0.3),
	// throws a variable, like the parameter of a catch clause, instead of a new exception
	THROW_VARIABLE("throw.variable", Group.MAYBE, 0.4),
	// var instead of the type of a local or, from Java 11, of lambda parameters
	VAR("var", Group.MAYBE, 0.3, 10),
	// final for a local, parameter or pattern binding; a local can get its value later
	FINAL("final", Group.MAYBE, 0.25),
	// the name of another variable or a field for a local, parameter or field of an anonymous class
	NAME_REUSED("name.reused", Group.MAYBE, 0.3),
	// a field with what it's a member of, this.field1 or Class1.this.field1
	FIELD_QUALIFIED("field.qualified", Group.MAYBE, 0.3),
	// a variable or array of a boxed type, Integer instead of int
	BOXED("boxed", Group.MAYBE, 0.2),
	// a cast of a primitive to its boxed type, (Integer) 3, where a primitive is needed
	BOXED_CAST("boxed.cast", Group.EXPRESSION, 0.1),
	// inlineIncrement of a boxed variable; not a choice of its own, so its weight only turns it on or off
	BOXED_INCREMENT("boxed.increment", Group.MAYBE, 1),
	// a variable, field, parameter, array or return value of a functional interface, like IntSupplier
	FUNCTIONAL("functional", Group.MAYBE, 0.1),
	// a variable, field, parameter or return value of a generic type, List<Integer> or Supplier<String>
	GENERIC("generic", Group.MAYBE, 0.15),
	// a Map or Optional as that type
	MAP("map", Group.MAYBE, 0.2),
	OPTIONAL("optional", Group.MAYBE, 0.15),
	// type parameters for a generated method, <T> T method1(T a); only with generic
	METHOD_GENERIC("method.generic", Group.MAYBE, 0.3),
	// type parameters for a generated record, record Record1<T>(T part1); only with generic
	RECORD_GENERIC("record.generic", Group.MAYBE, 0.3, 16),
	// a compact constructor for a generated record, record Record1(int part1) { Record1 { ... } }
	RECORD_CONSTRUCTOR("record.constructor", Group.MAYBE, 0.3, 16),
	// an accessor of a component that the record declares itself, public int part1() { ... }
	RECORD_ACCESSOR("record.accessor", Group.MAYBE, 0.15, 16),
	// a generated method that is a static one of a record
	RECORD_METHOD("record.method", Group.MAYBE, 0.2, 16),
	// a bound on such a type parameter, <T extends Number & Comparable<T>>
	GENERIC_BOUND("generic.bound", Group.MAYBE, 0.7),
	// a wildcard as type argument of a List or functional interface, List<? extends Number>
	GENERIC_WILDCARD("generic.wildcard", Group.MAYBE, 0.4),
	// leave the type arguments of a call for javac to infer where that is sure to give the same ones,
	// method1(3) instead of this.<Integer>method1(3)
	CALL_INFERRED("call.inferred", Group.MAYBE, 2),
	;

	public static final String JUMP_OUT = "jumpOut";

	private static final Map<String, Feature> BY_KEY = Arrays.stream(values())
		.collect(Collectors.toUnmodifiableMap(Feature::key, Function.identity()));

	private final String key;
	private final Group group;
	private final double defaultWeight;
	private final int minJavaVersion;

	Feature(String key, Group group, double defaultWeight, int minJavaVersion) {
		this.key = key;
		this.group = group;
		this.defaultWeight = defaultWeight;
		this.minJavaVersion = minJavaVersion;
	}

	Feature(String key, Group group, double defaultWeight) {
		this(key, group, defaultWeight, 0);
	}

	public String key() {
		return this.key;
	}

	public Group group() {
		return this.group;
	}

	public double defaultWeight() {
		return this.defaultWeight;
	}

	public int minJavaVersion() {
		return this.minJavaVersion;
	}

	/**
	 * Counters a limit can refer to besides the feature's own key.
	 */
	public boolean isJumpOut() {
		return this.group == Group.JUMP;
	}

	public static Feature byKey(String key) {
		Feature feature = BY_KEY.get(key);
		if (feature == null) {
			throw new IllegalArgumentException("Unknown feature: " + key);
		}
		return feature;
	}

	public static boolean isKey(String key) {
		return BY_KEY.containsKey(key);
	}

	public static boolean isCounter(String key) {
		return JUMP_OUT.equals(key) || BY_KEY.containsKey(key);
	}

	public enum Group {
		STATEMENT,
		SIMPLE_STATEMENT,
		JUMP,
		SWITCH_KIND,
		STATEMENT_EXPRESSION,
		EXPRESSION,
		MAYBE,
	}
}
