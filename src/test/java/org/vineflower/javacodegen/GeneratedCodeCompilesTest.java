package org.vineflower.javacodegen;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.GeneratorConfig;
import org.vineflower.javacodegen.config.SwarmConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC1: whatever the configuration, the generator only produces code that javac accepts.
 */
class GeneratedCodeCompilesTest {
	private static final int SEEDS = 200;

	static Stream<Arguments> profiles() {
		GeneratorConfig defaults = GeneratorConfig.defaults();
		return Stream.of(
			Arguments.of("default", defaults),
			Arguments.of("java8", defaults.withJavaVersion(8)),
			Arguments.of("java17", defaults.withJavaVersion(17)),
			Arguments.of("boxed", defaults.withWeight(Feature.BOXED, 5)),
			Arguments.of("functional", defaults.withWeight(Feature.FUNCTIONAL, 2).withWeight(Feature.CAST_INTERSECTION, 0.5)),
			Arguments.of("generic", defaults.withWeight(Feature.GENERIC, 2).withWeight(Feature.FUNCTIONAL, 1)),
			Arguments.of("generic-declarations", defaults.withWeight(Feature.GENERIC, 2).withWeight(Feature.METHOD_GENERIC, 4)
				.withWeight(Feature.RECORD_GENERIC, 4).withWeight(Feature.METHOD, 4).withWeight(Feature.CALL, 3)),
			Arguments.of("bounds-and-wildcards", defaults.withWeight(Feature.GENERIC, 2).withWeight(Feature.GENERIC_BOUND, 4).withWeight(Feature.GENERIC_WILDCARD, 2)
				.withWeight(Feature.METHOD_GENERIC, 4).withWeight(Feature.RECORD_GENERIC, 4).withWeight(Feature.METHOD, 4)
				.withWeight(Feature.METHOD_OVERLOAD, 1).withWeight(Feature.CALL, 3).withWeight(Feature.FUNCTIONAL, 0.5).withWeight(Feature.BOXED, 1)),
			Arguments.of("overloads", defaults.withWeight(Feature.METHOD_OVERLOAD, 4).withWeight(Feature.METHOD, 6).withWeight(Feature.CALL, 4)
				.withWeight(Feature.GENERIC, 1).withWeight(Feature.METHOD_GENERIC, 1).withWeight(Feature.BOXED, 1)),
			Arguments.of("generic-java8", defaults.withWeight(Feature.GENERIC, 2).withJavaVersion(8)),
			Arguments.of("declarations-and-bindings", defaults.withWeight(Feature.VAR, 3).withWeight(Feature.FINAL, 1).withWeight(Feature.VAR_DEF, 0.6)
				.withWeight(Feature.ASSERT, 0.3).withWeight(Feature.INSTANCEOF, 2).withWeight(Feature.INSTANCEOF_PATTERN, 4)
				.withWeight(Feature.GENERIC, 1).withWeight(Feature.FUNCTIONAL, 0.5)),
			Arguments.of("enums", defaults.withWeight(Feature.ENUM, 9).withWeight(Feature.SWITCH, 5).withWeight(Feature.SWITCH_ENUM, 4)
				.withWeight(Feature.SWITCH_EXPRESSION, 1).withWeight(Feature.METHOD_OVERLOAD, 1).withWeight(Feature.GENERIC, 0.5)),
			Arguments.of("enum-bodies", defaults.withWeight(Feature.ENUM, 9).withWeight(Feature.ENUM_METHOD, 4).withWeight(Feature.ENUM_BODY, 1).withWeight(Feature.LOCAL_ENUM, 0.1)
				.withWeight(Feature.CALL, 2).withWeight(Feature.FUNCTIONAL, 0.5).withWeight(Feature.GENERIC, 0.3).withWeight(Feature.CLASS, 2).withWeight(Feature.ANONYMOUS, 1)
				.withWeight(Feature.LOCAL_CLASS, 0.1).withWeight(Feature.SEALED, 1)),
			Arguments.of("sealed", defaults.withWeight(Feature.SEALED, 20).withWeight(Feature.SEALED_GENERIC, 1).withWeight(Feature.RECORD, 4).withWeight(Feature.SWITCH, 4)
				.withWeight(Feature.SWITCH_PATTERN, 6).withWeight(Feature.SWITCH_EXPRESSION, 0.6).withWeight(Feature.INSTANCEOF, 1)
				.withWeight(Feature.METHOD_OVERLOAD, 1).withWeight(Feature.CALL, 2).withWeight(Feature.GENERIC, 0.5).withWeight(Feature.FUNCTIONAL, 0.3)),
			Arguments.of("iterators-and-comparables", defaults.withWeight(Feature.ITERABLE, 2).withWeight(Feature.ITERATOR, 1).withWeight(Feature.COMPARABLE, 1).withWeight(Feature.FOR_ITERATOR, 1)
				.withWeight(Feature.CLASS, 5).withWeight(Feature.INTERFACE, 1).withWeight(Feature.FOREACH, 5).withWeight(Feature.FOR, 4).withWeight(Feature.GENERIC, 1).withWeight(Feature.CLASS_GENERIC, 1)),
			Arguments.of("records", defaults.withWeight(Feature.RECORD, 5).withWeight(Feature.RECORD_CONSTRUCTOR, 3).withWeight(Feature.RECORD_ACCESSOR, 1)
				.withWeight(Feature.RECORD_METHOD, 1).withWeight(Feature.METHOD, 4).withWeight(Feature.METHOD_OVERLOAD, 1).withWeight(Feature.CALL, 2)
				.withWeight(Feature.GENERIC, 0.5).withWeight(Feature.RECORD_GENERIC, 1).withWeight(Feature.FUNCTIONAL, 0.3).withWeight(Feature.SEALED, 1)),
			Arguments.of("classes", defaults.withWeight(Feature.CLASS, 9).withWeight(Feature.CLASS_EXTENDS, 4).withWeight(Feature.CLASS_CONSTRUCTOR, 3).withWeight(Feature.CLASS_FIELD, 4)
				.withWeight(Feature.CLASS_METHOD, 2).withWeight(Feature.GENERIC, 1).withWeight(Feature.CLASS_GENERIC, 2).withWeight(Feature.FUNCTIONAL, 0.5)
				.withWeight(Feature.CALL, 2).withWeight(Feature.INSTANCEOF, 1).withWeight(Feature.VAR, 1).withWeight(Feature.FINAL, 1)),
			Arguments.of("classes-in-classes", defaults.withWeight(Feature.CLASS_NESTED, 4).withWeight(Feature.CLASS, 12).withWeight(Feature.INTERFACE, 0.7).withWeight(Feature.CLASS_FIELD, 3)
				.withWeight(Feature.CLASS_METHOD, 2).withWeight(Feature.CLASS_CONSTRUCTOR, 2).withWeight(Feature.CLASS_EXTENDS, 1).withWeight(Feature.CLASS_STATIC, 0.6).withWeight(Feature.CALL, 3)
				.withWeight(Feature.GENERIC, 0.5).withWeight(Feature.ANONYMOUS_SUBCLASS, 2).withWeight(Feature.LOCAL_CLASS, 0.1)),
			Arguments.of("object-methods", defaults.withWeight(Feature.OBJECT_METHOD, 2).withWeight(Feature.OBJECT_TEXT, 1).withWeight(Feature.CLASS, 5).withWeight(Feature.CLASS_NESTED, 0.7)
				.withWeight(Feature.CLASS_FIELD, 3).withWeight(Feature.CLASS_EXTENDS, 2).withWeight(Feature.RECORD, 3).withWeight(Feature.ENUM, 2).withWeight(Feature.ENUM_BODY, 0.5)
				.withWeight(Feature.CALL, 3).withWeight(Feature.LOCAL_CLASS, 0.1).withWeight(Feature.GENERIC, 0.5).withWeight(Feature.CLASS_GENERIC, 0.5).withWeight(Feature.FUNCTIONAL, 0.3)),
			Arguments.of("local-types", defaults.withWeight(Feature.LOCAL_CLASS, 0.5).withWeight(Feature.LOCAL_RECORD, 0.1).withWeight(Feature.LOCAL_ENUM, 0.1)
				.withWeight(Feature.CLASS_EXTENDS, 4).withWeight(Feature.CLASS_CONSTRUCTOR, 3).withWeight(Feature.CLASS_FIELD, 4).withWeight(Feature.CLASS_METHOD, 2)
				.withWeight(Feature.GENERIC, 0.5).withWeight(Feature.CLASS_GENERIC, 1).withWeight(Feature.METHOD_GENERIC, 1).withWeight(Feature.FUNCTIONAL, 0.5)
				.withWeight(Feature.INSTANCEOF, 1)),
			Arguments.of("interfaces", defaults.withWeight(Feature.INTERFACE, 6).withWeight(Feature.INTERFACE_CONSTANT, 1).withWeight(Feature.INTERFACE_STATIC, 1)
				.withWeight(Feature.INTERFACE_IMPLEMENTED, 3).withWeight(Feature.INTERFACE_GENERIC, 1).withWeight(Feature.LOCAL_INTERFACE, 0.1).withWeight(Feature.LOCAL_CLASS, 0.1)
				.withWeight(Feature.RECORD, 2).withWeight(Feature.ENUM, 2).withWeight(Feature.ENUM_BODY, 0.6).withWeight(Feature.LOCAL_RECORD, 0.05).withWeight(Feature.LOCAL_ENUM, 0.05)
				.withWeight(Feature.CLASS, 2).withWeight(Feature.CLASS_EXTENDS, 2).withWeight(Feature.CALL, 3).withWeight(Feature.LAMBDA_VALUE, 2).withWeight(Feature.METHOD_REFERENCE, 2)
				.withWeight(Feature.GENERIC, 0.5).withWeight(Feature.METHOD_OVERLOAD, 1).withWeight(Feature.VAR, 1).withWeight(Feature.INSTANCEOF, 1)),
			Arguments.of("exceptions-and-resources", defaults.withWeight(Feature.EXCEPTION, 2).withWeight(Feature.CLOSEABLE, 2).withWeight(Feature.CLASS, 5).withWeight(Feature.INTERFACE, 1)
				.withWeight(Feature.TRY, 10).withWeight(Feature.TRY_RESOURCE, 2).withWeight(Feature.TRY_RESOURCE_EXTRA, 1).withWeight(Feature.CATCH_EXTRA, 2).withWeight(Feature.CATCH_MULTI, 1)
				.withWeight(Feature.CLASS_EXTENDS, 2).withWeight(Feature.CLASS_CONSTRUCTOR, 2).withWeight(Feature.LOCAL_CLASS, 0.1).withWeight(Feature.GENERIC, 0.5).withWeight(Feature.VAR, 1)),
			Arguments.of("checked-exceptions", defaults.withWeight(Feature.EXCEPTION, 2).withWeight(Feature.EXCEPTION_CHECKED, 2).withWeight(Feature.METHOD_THROWS, 1)
				.withWeight(Feature.TRY, 10).withWeight(Feature.TRY_RESOURCE, 1).withWeight(Feature.CATCH_EXTRA, 2).withWeight(Feature.CATCH_MULTI, 1).withWeight(Feature.CALL, 3)
				.withWeight(Feature.CLASS, 5).withWeight(Feature.CLASS_EXTENDS, 2).withWeight(Feature.CLASS_CONSTRUCTOR, 2).withWeight(Feature.INTERFACE, 2).withWeight(Feature.CLOSEABLE, 1)
				.withWeight(Feature.LAMBDA_VALUE, 2).withWeight(Feature.ENUM_BODY, 0.6).withWeight(Feature.LOCAL_CLASS, 0.1)),
			Arguments.of("anonymous", defaults.withWeight(Feature.ANONYMOUS, 4).withWeight(Feature.ANONYMOUS_CALL, 0.4).withWeight(Feature.ANONYMOUS_METHOD, 1)
				.withWeight(Feature.FUNCTIONAL, 0.5).withWeight(Feature.GENERIC, 0.5).withWeight(Feature.METHOD_OVERLOAD, 1).withWeight(Feature.VAR, 1)
				.withWeight(Feature.SWITCH_EXPRESSION, 0.4)),
			Arguments.of("anonymous-subclasses", defaults.withWeight(Feature.ANONYMOUS_SUBCLASS, 3).withWeight(Feature.CLASS, 9).withWeight(Feature.CLASS_ABSTRACT, 1).withWeight(Feature.CLASS_EXTENDS, 1)
				.withWeight(Feature.CLASS_FIELD, 3).withWeight(Feature.CLASS_METHOD, 2).withWeight(Feature.CLASS_CONSTRUCTOR, 2).withWeight(Feature.CALL, 3).withWeight(Feature.FIELD, 3)
				.withWeight(Feature.LOCAL_CLASS, 0.1).withWeight(Feature.LOCAL_RECORD, 0.05).withWeight(Feature.GENERIC, 0.5).withWeight(Feature.CLASS_GENERIC, 1).withWeight(Feature.VAR, 1)),
			Arguments.of("strings-and-literals", defaults.withWeight(Feature.LITERAL_SPECIAL, 1).withWeight(Feature.TEXT_BLOCK, 1).withWeight(Feature.STRING_CALL, 3)
				.withWeight(Feature.STRING_BUILDER, 2).withWeight(Feature.CONCAT, 3).withWeight(Feature.CONSTANT, 1).withWeight(Feature.SWITCH_CONSTANT, 2).withWeight(Feature.SWITCH, 5).withWeight(Feature.SWITCH_STRING, 3).withWeight(Feature.SYNC, 4)
				.withWeight(Feature.GENERIC, 0.5).withWeight(Feature.BOXED, 1).withWeight(Feature.TERNARY, 1).withWeight(Feature.SWITCH_EXPRESSION, 0.4)),
			Arguments.of("static-members", defaults.withWeight(Feature.CLASS, 9).withWeight(Feature.CLASS_STATIC, 2).withWeight(Feature.CLASS_STATIC_BLOCK, 2).withWeight(Feature.FIELD, 5)
				.withWeight(Feature.METHOD, 5).withWeight(Feature.METHOD_OVERLOAD, 1).withWeight(Feature.CALL, 3).withWeight(Feature.FINAL, 1).withWeight(Feature.CLASS_FIELD, 3)
				.withWeight(Feature.CLASS_METHOD, 2).withWeight(Feature.CLASS_EXTENDS, 2).withWeight(Feature.EXCEPTION, 1).withWeight(Feature.GENERIC, 0.5).withWeight(Feature.VAR, 1)),
			Arguments.of("library", defaults.withWeight(Feature.LIBRARY_CALL, 3).withWeight(Feature.ARRAY_LENGTH, 2).withWeight(Feature.ARRAY_CLONE, 2).withWeight(Feature.CLASS_LITERAL, 1)
				.withWeight(Feature.BOXED, 1).withWeight(Feature.TERNARY, 1).withWeight(Feature.SWITCH_EXPRESSION, 0.4).withWeight(Feature.GENERIC, 0.5).withWeight(Feature.VAR, 1)),
			Arguments.of("streams", defaults.withWeight(Feature.STREAM, 3).withWeight(Feature.GENERIC, 1).withWeight(Feature.BOXED, 1).withWeight(Feature.VAR, 1)
				.withWeight(Feature.FUNCTIONAL, 0.5).withWeight(Feature.ANONYMOUS, 2).withWeight(Feature.RECORD, 2).withWeight(Feature.RECORD_GENERIC, 1).withWeight(Feature.CLASS_GENERIC, 1)),
			Arguments.of("maps-and-optionals", defaults.withWeight(Feature.GENERIC, 1).withWeight(Feature.MAP, 0.5).withWeight(Feature.OPTIONAL, 0.4).withWeight(Feature.FOREACH, 5)
				.withWeight(Feature.RECORD, 2).withWeight(Feature.CLASS, 2).withWeight(Feature.ENUM, 2).withWeight(Feature.VAR, 1).withWeight(Feature.CALL, 2).withWeight(Feature.METHOD_GENERIC, 1)
				.withWeight(Feature.STREAM, 0.5).withWeight(Feature.OBJECT_METHOD, 0.5)),
			Arguments.of("recursion", defaults.withWeight(Feature.RECURSION, 0.8).withWeight(Feature.METHOD, 8).withWeight(Feature.CALL, 3).withWeight(Feature.METHOD_OVERLOAD, 0.5)
				.withWeight(Feature.METHOD_THROWS, 0.3).withWeight(Feature.EXCEPTION, 0.5).withWeight(Feature.RECORD, 2).withWeight(Feature.CLASS, 2).withWeight(Feature.CLASS_STATIC, 0.3)
				.withWeight(Feature.LOCAL_RECORD, 0.05).withWeight(Feature.LOCAL_CLASS, 0.1).withWeight(Feature.GENERIC, 0.4).withWeight(Feature.METHOD_GENERIC, 0.5).withWeight(Feature.FUNCTIONAL, 0.3)),
			Arguments.of("labels", defaults.withLabels(true)),
			Arguments.of("swarm", defaults.withSwarm(SwarmConfig.enabledWithDefaults())),
			Arguments.of("swarm-labels-java11", defaults.withJavaVersion(11).withLabels(true).withSwarm(SwarmConfig.enabledWithDefaults()))
		);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void compiles(String profile, GeneratorConfig config) {
		List<GeneratedClass> classes = new ArrayList<>();
		int rejected = 0;
		for (int i = 0; i < SEEDS; i++) {
			GeneratedClass generated = GeneratedClass.generate("Fuzzed_" + profile.replace('-', '_') + "_" + i, config, profile.hashCode() * 1000L + i);
			rejected += generated.attempts();
			classes.add(generated);
		}

		Map<String, List<String>> errors = InMemoryJavac.compile(classes, config.javaVersion(), null);

		StringBuilder message = new StringBuilder();
		errors.forEach((name, list) -> {
			message.append(name).append(":\n");
			list.stream().limit(3).forEach(e -> message.append("  ").append(e).append('\n'));
		});
		assertTrue(errors.isEmpty(), errors.size() + " of " + SEEDS + " classes don't compile:\n" + message);

		double rejectionRate = rejected / (double) (rejected + SEEDS);
		System.out.printf("%s: rejected %d seeds (%.1f%%)%n", profile, rejected, 100 * rejectionRate);
		assertTrue(rejectionRate < 0.2, "rejection rate " + rejectionRate);
	}
}
