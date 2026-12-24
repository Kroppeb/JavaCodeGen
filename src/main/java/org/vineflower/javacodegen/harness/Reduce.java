package org.vineflower.javacodegen.harness;

import org.vineflower.javacodegen.GeneratedClass;
import org.vineflower.javacodegen.config.ConfigLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Reduces a finding of the last harness run to a small class that still shows it.
 * <p>
 * Arguments: the config file, the class name, and optionally a part of the signature to keep when
 * the class has several. The result goes to {@code output/reduced/<class>/}.
 * <p>
 * Or: the config file, {@code --file} and a case of a report, which is then reduced further in place.
 */
public final class Reduce {
	private Reduce() {
	}

	public static void main(String[] args) throws IOException {
		ConfigLoader.Config config = ConfigLoader.load(Path.of(args[0]));
		if (args[1].equals("--file")) {
			reduceCase(config, Path.of(args[2]));
		} else {
			reduceFinding(config, args[1], args.length > 2 ? args[2] : null);
		}
	}

	/**
	 * Reduces a finding of the last run into {@code output/reduced/<class>/<signature>/}.
	 */
	private static void reduceFinding(ConfigLoader.Config config, String className, String wanted) throws IOException {
		Path output = config.harness().output();
		// a class can have several findings, e.g. a validator hit and a recompile error
		List<String[]> findings = Files.readAllLines(output.resolve("findings.tsv")).stream()
			.map(line -> line.split("\t", 4))
			.filter(parts -> parts[0].equals(className))
			.toList();
		if (findings.isEmpty()) {
			throw new IllegalArgumentException(className + " has no finding in " + output.resolve("findings.tsv"));
		}
		Report.Category category = null;
		String signature = null;
		for (String[] finding : findings) {
			for (String candidate : finding[3].split(" \\| ")) {
				if (signature == null && (wanted == null || candidate.contains(wanted))) {
					category = Report.Category.valueOf(finding[1].toUpperCase());
					signature = candidate;
				}
			}
		}
		if (signature == null) {
			throw new IllegalArgumentException("No signature containing " + wanted + " in " + findings.stream().map(f -> f[3]).toList());
		}

		// a class can be reduced for each of its signatures
		String slug = signature.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
		Path target = output.resolve("reduced").resolve(className).resolve(slug.substring(0, Math.min(slug.length(), 48)));
		Files2.recreateDirectory(target);
		String original = Harness.read(output.resolve("fuzzed").resolve(className + ".java"));
		reduce(config, className, category, signature, original, target.resolve("work"),
			target.resolve(className + ".java"), target.resolve("decompiled.java"), target.resolve("finding.txt"));
		System.out.println("Result: " + target);
	}

	/**
	 * Reduces a case of a report further, in place: {@code <case>.java}, with its finding in
	 * {@code <case>.finding.txt} (category, then signature) and Vineflower's output in {@code <case>.decompiled.java}.
	 */
	private static void reduceCase(ConfigLoader.Config config, Path file) throws IOException {
		String fileName = file.getFileName().toString();
		String className = fileName.substring(0, fileName.length() - ".java".length());
		Path dir = file.toAbsolutePath().getParent();
		Path findingFile = dir.resolve(className + ".finding.txt");
		List<String> finding = Files.readAllLines(findingFile);
		Report.Category category = Report.Category.valueOf(finding.get(0).trim().toUpperCase());
		String signature = finding.get(1).trim();
		reduce(config, className, category, signature, Harness.read(file), config.harness().output().resolve("reduce-work").resolve(className),
			file, dir.resolve(className + ".decompiled.java"), findingFile);
	}

	private static void reduce(
		ConfigLoader.Config config, String className, Report.Category category, String signature, String original, Path work,
		Path source, Path decompiled, Path findingFile
	) {
		if (category == Report.Category.DECOMPILE_HANG) {
			// candidates are decompiled in this JVM, without a time limit
			throw new IllegalArgumentException("Can't reduce " + className + ": Vineflower doesn't finish on it");
		}
		System.out.println("Reducing " + className + " (" + category.name().toLowerCase() + "): " + signature);
		// the same config the harness ran with, including the known issues it applied
		var generator = config.harness().knownIssues()
			.map(dir -> KnownIssue.disableAll(config.generator(), KnownIssue.loadAll(dir, config.harness().compiler())))
			.orElse(config.generator());
		FailureCheck check = new FailureCheck(className, category, signature, generator, config.harness(),
			Path.of(System.getProperty(Harness.AGENT_JAR_PROPERTY)), work);

		if (!check.test(original)) {
			throw new IllegalStateException("The original doesn't show the finding anymore; is the config the same as for the run?");
		}
		String reduced = Reducer.reduce(className, original, generator.javaVersion(), GeneratedClass.METHOD_NAME, check, System.out::println);
		// deleted statements leave their indentation behind; generated methods have no blank lines of their own
		int body = Math.max(0, reduced.indexOf("public class"));
		String withoutBlankLines = reduced.substring(0, body) + reduced.substring(body).replaceAll("\n[ \t]*(?=\n)", "");
		if (check.test(withoutBlankLines)) {
			reduced = withoutBlankLines;
		}

		FailureCheck.Outcome outcome = check.evaluate(reduced).orElseThrow();
		Harness.write(source, reduced);
		Harness.write(decompiled, outcome.decompiled());
		Harness.write(findingFile, category.name().toLowerCase() + "\n" + signature + "\n\n" + outcome.detail());
		Files2.deleteRecursively(work);
		System.out.println("Reduced from " + original.lines().count() + " to " + reduced.lines().count() + " lines");
	}
}
