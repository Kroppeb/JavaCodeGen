package org.vineflower.javacodegen.harness;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vineflower.javacodegen.GeneratedClass;
import org.vineflower.javacodegen.InMemoryJavac;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.GeneratorConfig;
import org.vineflower.javacodegen.config.SwarmConfig;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC6-AC8: the runner tells apart matching, mismatching, hanging and non-terminating classes, through
 * the real interface: a separate JVM with the fuel agent attached.
 */
class RunnerTest {
	private static final long FUEL = 100_000;
	private static final Map<String, String[]> PAIRS = new LinkedHashMap<>();
	private static Map<String, Runner.Result> results;

	@TempDir
	static Path dir;

	static {
		// name -> {original body, recompiled body}
		String counting = """
			int sum = 0;
			for (int i = 0; i < 10; i++) {
				sum += rnd.nextInt(100);
				System.out.println(sum);
			}
			""";
		pair("Same", counting, counting);
		pair("OtherOutput", counting, counting.replace("i < 10", "i < 9"));
		pair("OtherException", "System.out.println(1 / (rnd.nextInt(1) + 0));", "System.out.println(1);");
		pair("ExtraLoop", counting, counting + "while (rnd != null) { }");
		pair("LostFieldWrite", "field = rnd; numbers[0] = 1;", "field = rnd; numbers[1] = 1;");
		String nested = "Nested nested = new Nested(); nested.value = %d; field = nested; } static class Nested { int value; Nested self = this; } void other() {";
		pair("LostNestedFieldWrite", nested.formatted(1), nested.formatted(0));
		String nestedStatic = "Nested.value = %d; } static class Nested { static int value; } void other() {";
		pair("LostStaticFieldWrite", nestedStatic.formatted(1), nestedStatic.formatted(0));
		String subclass = "Nested nested = new Nested() { }; nested.value = %d; field = nested; } static class Nested { int value; } void other() {";
		pair("LostAnonymousFieldWrite", subclass.formatted(1), subclass.formatted(0));
		String exception = "field = new Failure(\"%s\"); } static class Failure extends RuntimeException { Failure(String message) { super(message); } } void other() {";
		pair("OtherMessageInField", exception.formatted("a"), exception.formatted("b"));
		pair("NeverEnds", "while (rnd != null) { System.out.println(1); }", "while (rnd != null) { System.out.println(1); }");
		// the fuel error is swallowed by the finally, but the run still counts as not terminating
		pair("SwallowedFuel", "try { while (rnd != null) { } } finally { return; }", "try { while (rnd != null) { } } finally { return; }");
		// every way back into the loop needs fuel, so catching the error can't keep it going
		String caught = "while (rnd != null) { try { while (rnd != null) { } } catch (Throwable t) { try { continue; } catch (Throwable u) { continue; } } }";
		pair("CaughtFuel", caught, caught);
		// well within the fuel, but each iteration does a lot of work
		String slow = "for (int i = 0; i < 50000; i++) { String.valueOf(i).repeat(100000).hashCode(); }";
		pair("TooSlow", slow, slow);
		pair("SlowAfterRecompiling", counting, slow + counting);
		pair("Nondeterministic", "System.out.println(System.nanoTime());", "System.out.println(System.nanoTime());");
		// javac compiles an enum switch to a synthetic switch map class; recompiled code may not have one
		pair("OtherAssertDetail", "assert rnd == null : 1;", "assert rnd == null : 2;");
		String local = "new Object() { void call() { class Local { void call() { } } new Local().call(); } }.call();";
		pair("OtherAnonymousNumber", local, "if (rnd == null) { new Object() { }; } " + local);
		// after the test method comes a static initializer
		pair("StaticAssert", "} static { assert numbers == null : 1; } void other() {", "} static { assert numbers == null : 2; } void other() {");
		pair("SwitchMap", "switch (java.lang.annotation.ElementType.TYPE) { case FIELD: System.out.println(1); }",
			"if (java.lang.annotation.ElementType.TYPE == java.lang.annotation.ElementType.FIELD) { System.out.println(1); }");
	}

	private static void pair(String name, String original, String recompiled) {
		PAIRS.put(Harness.CLASS_PREFIX + name, new String[]{original, recompiled});
	}

	private static GeneratedClass source(String name, String body) {
		return new GeneratedClass(name, 0, 0, """
			import java.util.*;
			public class %s {
				Object field;
				static int[] numbers = new int[2];
				public void test(Random rnd) {
					%s
				}
			}
			""".formatted(name, body));
	}

	@BeforeAll
	static void runAll() throws Exception {
		Path original = Files.createDirectories(dir.resolve("original"));
		Path recompiled = Files.createDirectories(dir.resolve("recompiled"));
		List<GeneratedClass> originals = new ArrayList<>();
		List<GeneratedClass> recompileds = new ArrayList<>();
		PAIRS.forEach((name, bodies) -> {
			originals.add(source(name, bodies[0]));
			recompileds.add(source(name, bodies[1]));
		});
		assertEquals(Map.of(), InMemoryJavac.compile(originals, 21, original));
		assertEquals(Map.of(), InMemoryJavac.compile(recompileds, 21, recompiled));

		Runner.Launch launch = Runner.launch(agentJar(), Harness.CLASS_PREFIX, original, recompiled, FUEL, 2,
			dir.resolve("results.tsv"), List.copyOf(PAIRS.keySet()), 120);
		assertEquals(0, launch.process().exitCode(), launch.process().output());
		results = launch.completed();
	}

	static Path agentJar() {
		return Path.of(System.getProperty(Harness.AGENT_JAR_PROPERTY));
	}

	private static Runner.Result result(String name) {
		return results.get(Harness.CLASS_PREFIX + name);
	}

	@Test
	void identicalClassesMatch() {
		assertEquals(Runner.Verdict.MATCH, result("Same").verdict());
	}

	@Test
	void compilerGeneratedCodeIsNotTraced() {
		assertEquals(Runner.Verdict.MATCH, result("SwitchMap").verdict(), result("SwitchMap").detail());
	}

	@Test
	void numbersOfAnonymousClassesAreNotCompared() {
		assertEquals(Runner.Verdict.MATCH, result("OtherAnonymousNumber").verdict(), result("OtherAnonymousNumber").detail());
	}

	@Test
	void differentOutputIsAMismatch() {
		Runner.Result result = result("OtherOutput");
		assertEquals(Runner.Verdict.MISMATCH, result.verdict());
		assertTrue(result.detail().contains("output differs at line 10"), result.detail());
	}

	@Test
	void differentExceptionIsAMismatch() {
		Runner.Result result = result("OtherException");
		assertEquals(Runner.Verdict.MISMATCH, result.verdict());
		assertTrue(result.detail().contains("java.lang.ArithmeticException -> return"), result.detail());
	}

	@Test
	void differentAssertDetailIsAMismatch() {
		Runner.Result result = result("OtherAssertDetail");
		assertEquals(Runner.Verdict.MISMATCH, result.verdict());
		assertTrue(result.detail().contains("java.lang.AssertionError: 1 -> java.lang.AssertionError: 2"), result.detail());
	}

	@Test
	void failingAssertInStaticInitializerIsCompared() {
		Runner.Result result = result("StaticAssert");
		assertEquals(Runner.Verdict.MISMATCH, result.verdict());
		assertTrue(result.detail().contains("in a static initializer: java.lang.AssertionError: 1 -> "), result.detail());
	}

	@Test
	void differentFieldValuesAreAMismatch() {
		Runner.Result result = result("LostFieldWrite");
		assertEquals(Runner.Verdict.MISMATCH, result.verdict());
		assertTrue(result.detail().contains("numbers = int[] [Integer 1, Integer 0]] -> "), result.detail());
	}

	@Test
	void differentFieldsOfANestedObjectAreAMismatch() {
		Runner.Result result = result("LostNestedFieldWrite");
		assertEquals(Runner.Verdict.MISMATCH, result.verdict());
	}

	@Test
	void differentStaticFieldsOfANestedClassAreAMismatch() {
		assertEquals(Runner.Verdict.MISMATCH, result("LostStaticFieldWrite").verdict());
	}

	@Test
	void differentFieldsOfAnAnonymousSubclassAreAMismatch() {
		assertEquals(Runner.Verdict.MISMATCH, result("LostAnonymousFieldWrite").verdict());
	}

	@Test
	void differentMessageOfAnExceptionInAFieldIsAMismatch() {
		Runner.Result result = result("OtherMessageInField");
		assertEquals(Runner.Verdict.MISMATCH, result.verdict());
		assertTrue(result.detail().contains("message = String a"), result.detail());
	}

	@Test
	void addedInfiniteLoopIsAHang() {
		assertEquals(Runner.Verdict.HANG, result("ExtraLoop").verdict());
	}

	@Test
	void slowRecompiledCodeIsAHang() {
		assertEquals(Runner.Verdict.HANG, result("SlowAfterRecompiling").verdict());
	}

	@Test
	void nonTerminatingOriginalsAreSkipped() {
		assertEquals(Runner.Verdict.SKIPPED, result("NeverEnds").verdict());
		assertEquals(Runner.Verdict.SKIPPED, result("SwallowedFuel").verdict());
		assertEquals(Runner.Verdict.SKIPPED, result("CaughtFuel").verdict());
		assertEquals(Runner.Verdict.SKIPPED, result("TooSlow").verdict());
	}

	@Test
	void nondeterminismIsDetected() {
		assertEquals(Runner.Verdict.NONDETERMINISTIC, result("Nondeterministic").verdict());
	}

	/**
	 * AC6: every generated class behaves the same in two runs, and the instrumentation keeps it loadable.
	 */
	@Test
	void generatedClassesAreDeterministic(@TempDir Path classes) {
		GeneratorConfig config = GeneratorConfig.defaults().withLabels(true).withSwarm(SwarmConfig.enabledWithDefaults())
			.withWeight(Feature.CATCH_THROWABLE, 1)
			// javac crashes on some switch expressions: JDK-8396810, JDK-8396813
			.withWeight(Feature.SWITCH_EXPRESSION, 0)
			// and on patterns in initializers and local classes in lambdas
			.withWeight(Feature.SWITCH_PATTERN, 0)
			.withWeight(Feature.INSTANCEOF_PATTERN, 0)
			.withWeight(Feature.LOCAL_CLASS, 0);
		List<GeneratedClass> generated = new ArrayList<>();
		for (int i = 0; i < 150; i++) {
			generated.add(GeneratedClass.generate(Harness.CLASS_PREFIX + i, config, 1000 + i));
		}
		assertEquals(Map.of(), InMemoryJavac.compile(generated, config.javaVersion(), classes));

		// comparing the classes with themselves leaves only runs that differ from each other
		Runner.Launch launch = Runner.launch(agentJar(), Harness.CLASS_PREFIX, classes, classes, 100_000, 5,
			classes.resolve("results.tsv"), generated.stream().map(GeneratedClass::name).toList(), 600);
		assertEquals(generated.size(), launch.completed().size(), launch.process().output());
		Map<Runner.Verdict, Integer> verdicts = new LinkedHashMap<>();
		launch.completed().values().forEach(r -> {
			verdicts.merge(r.verdict(), 1, Integer::sum);
			// javac 21 writes wrong stack maps for some valid code
			boolean unverifiable = r.verdict() == Runner.Verdict.ERROR && r.detail().startsWith("original: load failure: java.lang.VerifyError");
			assertTrue(r.verdict() == Runner.Verdict.MATCH || r.verdict() == Runner.Verdict.SKIPPED || unverifiable, r.className() + ": " + r.verdict() + "\n" + r.detail());
		});
		System.out.println("generated classes run against themselves: " + verdicts);
		assertTrue(verdicts.getOrDefault(Runner.Verdict.MATCH, 0) > generated.size() / 2, verdicts.toString());
	}
}
