package org.vineflower.javacodegen.harness;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vineflower.javacodegen.GeneratedClass;
import org.vineflower.javacodegen.config.GeneratorConfig;

import java.nio.file.Path;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ReducerTest {
	@Test
	void keepsOnlyWhatTheCheckNeeds(@TempDir Path dir) {
		GeneratorConfig config = GeneratorConfig.defaults();
		String name = Harness.CLASS_PREFIX + "Reduce";
		String original = null;
		for (long seed = 0; original == null || !original.contains(" % "); seed++) {
			original = GeneratedClass.generate(name, config, seed).source();
		}

		Predicate<String> check = source -> source.contains(" % ")
			&& InProcessJavac.compile(name, source, config.javaVersion(), dir).success();
		String reduced = Reducer.reduce(name, original, config.javaVersion(), GeneratedClass.METHOD_NAME, check, line -> {
		});

		assertTrue(check.test(reduced));
		long statements = reduced.lines().filter(line -> line.trim().endsWith(";")).count() - 3;  // the imports
		assertTrue(statements <= 3, "still " + statements + " statements:\n" + reduced);
		assertTrue(reduced.length() < original.length() / 4, reduced);
	}
}
