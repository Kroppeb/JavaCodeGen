package org.vineflower.javacodegen;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.GeneratorConfig;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.spi.ToolProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReadLocalsTest {
	private static final Pattern STORE = Pattern.compile("^\\s+(\\d+): [ilfda]store(?:_(\\d)| (\\d+))$");
	private static final Pattern PC = Pattern.compile("^\\s+(\\d+): ");
	private static final Pattern LINE = Pattern.compile("^\\s+line (\\d+): (\\d+)$");
	private static final Pattern LVT_ROW = Pattern.compile("^\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+\\S+\\s+\\S+$");
	private static final Pattern NO_FALL_THROUGH = Pattern.compile(": (?:goto|goto_w|athrow|[ilfda]?return)\\b");
	// a local variable declaration statement, not a for, for-each, try-with-resources or pattern
	private static final Pattern DECLARATION = Pattern.compile("^\\s*(?!return\\b)[A-Z]?[a-zA-Z]+(\\[])*\\s+vvv\\d+\\b");
	// a boxed variable's old value and the operand of a pattern go in a temporary, which gets no entry
	private static final Pattern TEMPORARY = Pattern.compile("(?:\\+\\+|--)(?!\\s*[\\w(])|instanceof (?:final )?\\w+(?: \\w|\\()");

	@Test
	void declaredLocalsGetATableEntry(@TempDir Path out) throws IOException {
		List<String> without = declarationsWithoutEntry(0, out.resolve("without"));
		List<String> with = declarationsWithoutEntry(1e9, out.resolve("with"));
		assertTrue(!without.isEmpty(), "the generator no longer declares a local at the end of a block");
		assertEquals(List.of(), with);
	}

	/**
	 * Stores of a declaration that javac gave no LocalVariableTable entry, as "class:line".
	 */
	private static List<String> declarationsWithoutEntry(double weight, Path out) throws IOException {
		// javac can crash on switch expressions, patterns in initializers and local classes in lambdas
		GeneratorConfig config = GeneratorConfig.defaults()
			.withWeight(Feature.READ_LOCALS, weight)
			.withWeight(Feature.SWITCH_EXPRESSION, 0)
			.withWeight(Feature.SWITCH_PATTERN, 0)
			.withWeight(Feature.INSTANCEOF_PATTERN, 0)
			.withWeight(Feature.LOCAL_CLASS, 0);
		List<GeneratedClass> classes = new ArrayList<>();
		for (int seed = 0; seed < 100; seed++) {
			classes.add(GeneratedClass.generate("ReadLocals_" + seed, config, seed));
		}
		Files.createDirectories(out);
		assertEquals(Map.of(), InMemoryJavac.compile(classes, config.javaVersion(), out));

		ToolProvider javap = ToolProvider.findFirst("javap").orElseThrow();
		List<String> missing = new ArrayList<>();
		for (GeneratedClass generated : classes) {
			String[] source = generated.source().split("\n");
			StringWriter text = new StringWriter();
			javap.run(new PrintWriter(text), new PrintWriter(new StringWriter()), "-c", "-l", "-p", out.resolve(generated.name() + ".class").toString());
			// methods are separated by blank lines; each has its code, then its tables
			for (String method : text.toString().split("\n\n")) {
				List<int[]> stores = new ArrayList<>();
				List<int[]> entries = new ArrayList<>();
				TreeMap<Integer, Integer> lines = new TreeMap<>();
				String[] rows = method.split("\n");
				for (int i = 0; i < rows.length; i++) {
					Matcher store = STORE.matcher(rows[i]);
					Matcher line = LINE.matcher(rows[i]);
					Matcher entry = LVT_ROW.matcher(rows[i]);
					// after an instruction that doesn't continue, it stores the exception at the start of a handler
					if (store.matches() && i + 1 < rows.length && !NO_FALL_THROUGH.matcher(rows[i - 1]).find()) {
						Matcher next = PC.matcher(rows[i + 1]);
						if (next.find()) {
							int slot = Integer.parseInt(store.group(2) != null ? store.group(2) : store.group(3));
							stores.add(new int[]{Integer.parseInt(store.group(1)), Integer.parseInt(next.group(1)), slot});
						}
					} else if (line.matches()) {
						lines.put(Integer.parseInt(line.group(2)), Integer.parseInt(line.group(1)));
					} else if (entry.matches()) {
						entries.add(new int[]{Integer.parseInt(entry.group(1)), Integer.parseInt(entry.group(2)), Integer.parseInt(entry.group(3))});
					}
				}
				for (int[] store : stores) {
					// an entry starts right after the store that defines the local
					boolean covered = entries.stream().anyMatch(e -> e[2] == store[2] && e[0] <= store[1] && store[1] < e[0] + e[1]);
					Map.Entry<Integer, Integer> line = lines.floorEntry(store[0]);
					if (!covered && line != null && DECLARATION.matcher(source[line.getValue() - 1]).find()
						&& !TEMPORARY.matcher(source[line.getValue() - 1]).find()) {
						missing.add(generated.name() + ":" + line.getValue());
					}
				}
			}
		}
		return missing;
	}
}
