package org.vineflower.javacodegen.harness;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vineflower.javacodegen.config.GeneratorConfig;

import java.nio.file.Path;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ReducerTest {
	@Test
	void keepsOnlyWhatTheCheckNeeds(@TempDir Path dir) {
		GeneratorConfig config = GeneratorConfig.defaults();
		String name = Harness.CLASS_PREFIX + "Reduce";
		// not a generated class, as those change with the generator
		String original = """
			import java.util.*;

			public class %s {
				record Pair(int first, String second) {
				}

				static class Counter {
					private int count = 3;

					int next(int step) {
						this.count += step;
						System.out.println(this.count);
						return this.count;
					}
				}

				private final Counter field1 = new Counter();

				static String describe(Pair pair) {
					String text = pair.second();
					for (int i = 0; i < pair.first(); i++) {
						text += i;
					}
					return text;
				}

				void test(Random rnd) {
					int total = 0;
					System.out.println(describe(new Pair(2, "a")));
					while (total < 20) {
						if (rnd.nextBoolean()) {
							total += this.field1.next(2);
							continue;
						}
						try {
							total = total + 7 %% (this.field1.count + 1);
						} finally {
							total++;
						}
					}
					System.out.println(total);
				}
			}
			""".formatted(name);

		Predicate<String> check = source -> source.contains(" % ")
			&& InProcessJavac.compile(name, source, config.javaVersion(), dir).success();
		String reduced = Reducer.reduce(name, original, config.javaVersion(), check, line -> {
		});

		assertTrue(check.test(reduced));
		long statements = reduced.lines()
			.filter(line -> line.trim().endsWith(";") && !line.startsWith("import "))
			.count();
		assertTrue(statements <= 3, "still " + statements + " statements:\n" + reduced);
		assertTrue(reduced.length() < original.length() / 4, reduced);
	}
}
