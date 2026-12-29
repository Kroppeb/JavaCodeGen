package org.vineflower.javacodegen.harness;

import org.vineflower.javacodegen.GeneratedClass;
import org.vineflower.javacodegen.config.ConfigLoader;
import org.vineflower.javacodegen.config.GeneratorConfig;
import org.vineflower.javacodegen.config.HarnessConfig;
import org.vineflower.javacodegen.validation.FileValidator;
import org.vineflower.javacodegen.validation.IntTrueValidator;
import org.vineflower.javacodegen.validation.NoLabelValidator;
import org.vineflower.javacodegen.validation.NoStackVarValidator;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Generates classes, compiles them, decompiles them with Vineflower, recompiles the result and
 * compares how the original and recompiled classes behave.
 * <p>
 * Argument: the config file; without it everything is default and the run stops after compiling.
 */
public final class Harness {
	public static final String CLASS_PREFIX = "FuzzedClass_";
	/**
	 * Path of the fuel agent jar; the Gradle run task sets it.
	 */
	public static final String AGENT_JAR_PROPERTY = "jcg.agentJar";
	/**
	 * Path of the jar that changes identity hash codes; the Gradle run task sets it.
	 */
	private static final String HASH_AGENT_JAR_PROPERTY = "jcg.hashAgentJar";
	private static final int MAX_SKIPPED_HASHES = 200_000;
	static final String GAVE_UP_MARKER = "$VF: Couldn't be decompiled";

	private final GeneratorConfig generator;
	private final HarnessConfig harness;
	private final List<KnownIssue> knownIssues;
	private final Path fuzzed;
	private final Path compiled;
	/**
	 * The originals compiled by javac, to compare with ecj's when ecj is the compiler.
	 */
	private final Path compiledByJavac;
	private final Path decompiled;
	private final Path recompiled;
	private final Path failures;
	private final Ecj ecj;

	public Harness(GeneratorConfig generator, HarnessConfig harness) {
		this.knownIssues = harness.knownIssues().map(dir -> KnownIssue.loadAll(dir, harness.compiler())).orElse(List.of());
		this.generator = KnownIssue.disableAll(generator, this.knownIssues);
		this.harness = harness;
		Path output = harness.output();
		this.fuzzed = output.resolve("fuzzed");
		this.compiled = output.resolve("compiled");
		this.compiledByJavac = output.resolve("compiled-javac");
		this.decompiled = output.resolve("decompiled");
		this.recompiled = output.resolve("recompiled");
		this.failures = output.resolve("failures");
		this.ecj = new Ecj(harness.ecjJar(), harness.ecjSeconds());
	}

	public static void main(String[] args) {
		ConfigLoader.Config config = args.length > 0
			? ConfigLoader.load(Path.of(args[0]))
			: new ConfigLoader.Config(GeneratorConfig.defaults(), HarnessConfig.defaults());
		// before the run, as the files can change during it
		String origin = RunOrigin.describe(args.length > 0 ? Optional.of(Path.of(args[0])) : Optional.empty(), config.harness().knownIssues());
		Report report = new Harness(config.generator(), config.harness()).run();
		String text = report + "\n" + origin;
		System.out.println(text);
		try {
			Files.writeString(config.harness().output().resolve("report.txt"), text);
			Files.writeString(config.harness().output().resolve("findings.tsv"), report.toTsv());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	public Report run() {
		long globalSeed = this.harness.seed().orElseGet(() -> new Random().nextLong());
		Report report = new Report(globalSeed);
		if (!this.knownIssues.isEmpty()) {
			report.notes.add("Applied the disable config of " + this.knownIssues.size() + " known issues.");
		}
		// reductions belong to the findings of one run
		for (Path dir : List.of(this.fuzzed, this.compiled, this.decompiled, this.recompiled, this.failures, this.harness.output().resolve("reduced"))) {
			Files2.recreateDirectory(dir);
		}

		// generate
		Random seeds = new Random(globalSeed);
		List<Path> sources = new ArrayList<>();
		for (int i = 0; i < this.harness.count(); i++) {
			GeneratedClass generated = GeneratedClass.generate(CLASS_PREFIX + i, this.generator, seeds.nextLong());
			report.rejectedSeeds += generated.attempts();
			sources.add(write(this.fuzzed.resolve(generated.name() + ".java"), generated.source()));
		}
		report.generated = sources.size();

		// compile; failures are generator bugs
		Javac javac = new Javac(this.harness.javaHome(), this.generator.javaVersion(), this.harness.javacSeconds(), this.harness.output());
		boolean ecj = this.harness.compiler() == HarnessConfig.Compiler.ECJ;
		Map<Path, Javac.Failure> compileErrors = ecj
			? this.ecj.compile(sources, this.generator.javaVersion(), this.harness.ecjArgs(), this.compiled)
			: javac.compile(sources, this.compiled);
		Report.Category crash = ecj ? Report.Category.ECJ_CRASH : Report.Category.JAVAC_CRASH;
		compileErrors.forEach((path, failure) -> this.recordFailure(report,
			failure.crashed() ? crash : Report.Category.GENERATOR_COMPILE_ERROR, className(path), failure.output()));
		List<String> names = new ArrayList<>(sources.stream().filter(p -> !compileErrors.containsKey(p.toAbsolutePath())).map(Harness::className).toList());
		if (ecj) {
			this.compareCompilers(report, javac, sources, names);
		}

		if (this.harness.vineflowerJar().isEmpty()) {
			report.notes.add("No vineflowerJar configured, stopped after compiling.");
			return report;
		}

		// decompile
		Decompiler.Result vineflower = this.decompiler(List.of()).decompile(this.compiled, names, this.decompiled);
		StringBuilder log = new StringBuilder(vineflower.log());
		Set<String> notes = new LinkedHashSet<>(vineflower.notes());
		vineflower.hung().forEach((name, output) -> this.recordFailure(report, Report.Category.DECOMPILE_HANG, name, output));
		this.decompileAgain(report, names.stream().filter(name -> !vineflower.hung().containsKey(name)).toList(), log, notes);
		write(this.harness.output().resolve("vineflower.log"), log.toString());
		report.notes.addAll(notes);

		// validate and recompile
		List<FileValidator> validators = validators(this.generator, this.harness);
		List<Path> decompiledSources = new ArrayList<>();
		for (String name : names) {
			if (vineflower.hung().containsKey(name)) {
				continue;
			}
			Path source = this.decompiled.resolve(name + ".java");
			if (!Files.exists(source)) {
				this.recordFailure(report, Report.Category.NOT_DECOMPILED, name, "");
				continue;
			}
			if (read(source).contains(GAVE_UP_MARKER)) {
				// the method body is only a comment, so it compiles but there's nothing to compare
				this.recordFailure(report, Report.Category.GAVE_UP, name, read(source));
				continue;
			}
			decompiledSources.add(source);
			String findings = validate(validators, read(source));
			if (!findings.isEmpty()) {
				this.recordFailure(report, Report.Category.VALIDATOR, name, findings);
			}
		}
		Map<Path, Javac.Failure> recompileErrors = javac.compile(decompiledSources, this.recompiled);
		recompileErrors.forEach((path, failure) -> this.recordFailure(report,
			failure.crashed() ? Report.Category.JAVAC_CRASH : Report.Category.RECOMPILE_ERROR, className(path), failure.output()));
		List<String> runnable = decompiledSources.stream().filter(p -> !recompileErrors.containsKey(p.toAbsolutePath())).map(Harness::className).toList();

		this.runAndCompare(report, runnable);
		return report;
	}

	private Decompiler decompiler(List<String> jvmArgs) {
		// a frequent exception would otherwise lose its message and stack trace, and so its signature
		List<String> command = new ArrayList<>(List.of(javaExecutable(), "-XX:-OmitStackTraceInFastThrow"));
		command.addAll(jvmArgs);
		command.addAll(List.of("-jar", this.harness.vineflowerJar().orElseThrow().toString()));
		command.addAll(this.harness.vineflowerArgs());
		return new Decompiler(command, this.harness.decompileSeconds(), this.harness.output().resolve("vineflower-input"));
	}

	/**
	 * Repeats the decompilation, and records each class the first time its output isn't that of the first run.
	 * Each repeat has other identity hash codes, which the order of a hash set or map can depend on: by
	 * default a thread gets the same ones in every run, so a small batch may not vary on few processors.
	 */
	private void decompileAgain(Report report, List<String> names, StringBuilder log, Set<String> notes) {
		Path again = this.harness.output().resolve("decompiled-again");
		List<String> remaining = names;
		Random skips = new Random(report.globalSeed);
		String hashAgentJar = System.getProperty(HASH_AGENT_JAR_PROPERTY);
		if (hashAgentJar == null && this.harness.decompileRuns() > 1) {
			notes.add("System property " + HASH_AGENT_JAR_PROPERTY + " isn't set, so all decompile runs had the default identity hash codes. Use ./gradlew run.");
		}
		for (int run = 1; run < this.harness.decompileRuns(); run++) {
			List<String> jvmArgs = hashAgentJar == null ? List.of() : List.of("-XX:+UnlockExperimentalVMOptions", "-XX:hashCode=0",
				"-javaagent:" + hashAgentJar + "=" + skips.nextInt(MAX_SKIPPED_HASHES));
			String description = "run " + (run + 1) + (jvmArgs.isEmpty() ? "" : " (" + String.join(" ", jvmArgs) + ")");
			Files2.recreateDirectory(again);
			Decompiler.Result result = this.decompiler(jvmArgs).decompile(this.compiled, remaining, again);
			log.append(result.log());
			notes.addAll(result.notes());
			List<String> same = new ArrayList<>();
			for (String name : remaining) {
				if (result.hung().containsKey(name)) {
					this.recordFailure(report, Report.Category.DECOMPILE_HANG, name, "in " + description + ", but not in the first\n" + result.hung().get(name));
					continue;
				}
				String difference = OutputDifference.describe(readIfExists(this.decompiled.resolve(name + ".java")), readIfExists(again.resolve(name + ".java")));
				if (difference.isEmpty()) {
					same.add(name);
				} else {
					this.recordFailure(report, Report.Category.DECOMPILE_NONDETERMINISTIC, name, difference + "\nfirst seen in " + description + "\n");
				}
			}
			remaining = same;
		}
		Files2.deleteRecursively(again);
	}

	private static String readIfExists(Path path) {
		return Files.exists(path) ? read(path) : "";
	}

	static List<FileValidator> validators(GeneratorConfig generator, HarnessConfig harness) {
		List<FileValidator> validators = new ArrayList<>();
		for (String name : harness.validators()) {
			switch (name) {
				case "stackVar" -> validators.add(NoStackVarValidator.INSTANCE);
				case "intTrue" -> validators.add(IntTrueValidator.INSTANCE);
				// labels are only unexpected when the source has none
				case "label" -> {
					if (!generator.labels()) {
						validators.add(NoLabelValidator.INSTANCE);
					}
				}
				default -> throw new IllegalArgumentException("Unknown validator: " + name);
			}
		}
		return validators;
	}

	/**
	 * What the validators find in decompiled source, one message per line; empty when nothing.
	 */
	static String validate(List<FileValidator> validators, String source) {
		List<String> findings = new ArrayList<>();
		for (FileValidator validator : validators) {
			try {
				validator.validate(source);
			} catch (IllegalStateException e) {
				findings.add(e.getMessage());
			}
		}
		return String.join("\n", findings);
	}

	/**
	 * Runs the originals compiled by javac against those compiled by ecj: they should behave the same.
	 *
	 * @param names the classes ecj compiled
	 */
	private void compareCompilers(Report report, Javac javac, List<Path> sources, List<String> names) {
		Map<Path, Javac.Failure> javacErrors = javac.compile(sources, this.compiledByJavac);
		// the generated code should compile, and javac decides what is valid
		javacErrors.forEach((path, failure) -> this.recordFailure(report,
			failure.crashed() ? Report.Category.JAVAC_CRASH : Report.Category.GENERATOR_COMPILE_ERROR, className(path), failure.output()));
		Set<String> rejected = javacErrors.keySet().stream().map(Harness::className).collect(Collectors.toSet());
		Set<String> crashed = javacErrors.entrySet().stream().filter(e -> e.getValue().crashed()).map(e -> className(e.getKey())).collect(Collectors.toSet());
		List<String> both = names.stream().filter(name -> !rejected.contains(name)).toList();

		Map<String, Runner.Result> results = this.runAll(report, this.compiledByJavac, this.compiled, both, "runner-compilers.log");
		if (results == null) {
			return;
		}
		report.compilersAgree = 0;
		// javac crashed on these, or its class doesn't load
		List<String> onlyByEcj = new ArrayList<>(names.stream().filter(crashed::contains).toList());
		for (String name : both) {
			Runner.Result result = results.get(name);
			if (result == null) {
				continue;
			}
			switch (result.verdict()) {
				case MATCH -> report.compilersAgree++;
				case SKIPPED -> {
				}
				case MISMATCH, HANG -> this.recordFailure(report, Report.Category.COMPILER_MISMATCH, name, result.detail());
				case NONDETERMINISTIC -> this.recordFailure(report, Report.Category.GENERATOR_NONDETERMINISTIC, name, result.detail());
				case ERROR -> {
					this.recordFailure(report, Report.Category.RUN_ERROR, name, "compiled by javac\n" + result.detail());
					onlyByEcj.add(name);
				}
			}
		}
		this.checkLoads(report, onlyByEcj);
	}

	/**
	 * Checks that the classes ecj compiled load, for those without a javac build to compare them with.
	 */
	private void checkLoads(Report report, List<String> names) {
		this.runAll(report, this.compiled, this.compiled, names, "runner-ecj.log").forEach((name, result) -> {
			if (result.verdict() == Runner.Verdict.ERROR) {
				this.recordFailure(report, Report.Category.ECJ_LOAD_FAILURE, name, result.detail());
			}
		});
	}

	private void runAndCompare(Report report, List<String> names) {
		Map<String, Runner.Result> results = this.runAll(report, this.compiled, this.recompiled, names, "runner.log");
		if (results == null) {
			return;
		}
		for (String name : names) {
			Runner.Result result = results.get(name);
			if (result == null) {
				continue;
			}
			switch (result.verdict()) {
				case MATCH -> report.matches++;
				case SKIPPED -> report.skipped++;
				case MISMATCH -> this.recordFailure(report, Report.Category.MISMATCH, name, result.detail());
				case HANG -> this.recordFailure(report, Report.Category.HANG, name, result.detail());
				case NONDETERMINISTIC -> this.recordFailure(report, Report.Category.GENERATOR_NONDETERMINISTIC, name, result.detail());
				case ERROR -> this.recordFailure(report, Report.Category.RUN_ERROR, name, result.detail());
			}
		}
	}

	/**
	 * Runs each class from {@code reference} and from {@code other}; a class the runner dies on is recorded and skipped.
	 *
	 * @return the result per class, or null when nothing could be run
	 */
	private Map<String, Runner.Result> runAll(Report report, Path reference, Path other, List<String> names, String logName) {
		String agentJar = System.getProperty(AGENT_JAR_PROPERTY);
		if (agentJar == null) {
			report.notes.add("System property " + AGENT_JAR_PROPERTY + " isn't set, so nothing was run. Use ./gradlew run.");
			return null;
		}
		Map<String, Runner.Result> results = new HashMap<>();
		List<String> remaining = names;
		StringBuilder log = new StringBuilder();
		while (!remaining.isEmpty()) {
			Runner.Launch launch = Runner.launch(
				Path.of(agentJar), CLASS_PREFIX, reference, other, this.harness.fuel(), this.harness.runSeconds(),
				this.harness.output().resolve("run-results.tsv"), remaining, this.harness.timeoutSeconds());
			ProcessOutput run = launch.process();
			log.append(run.output());
			results.putAll(launch.completed());
			remaining = remaining.stream().filter(name -> !results.containsKey(name)).toList();
			if (!remaining.isEmpty()) {
				// results come in order, so the first one missing is the one the runner died on
				String culprit = remaining.get(0);
				this.recordFailure(report, Report.Category.RUNNER_DIED, culprit,
					(run.timedOut() ? "timed out" : "runner exited with " + run.exitCode()) + "\n" + run.output());
				remaining = remaining.subList(1, remaining.size());
			}
		}
		write(this.harness.output().resolve(logName), log.toString());
		return results;
	}

	private void recordFailure(Report report, Report.Category category, String name, String detail) {
		List<String> signatures = Signatures.of(category, detail);
		// several issues can share a signature; it only leaked if every one of them should have been disabled
		List<KnownIssue> known = this.knownIssues.stream().filter(issue -> issue.matches(signatures)).toList();
		report.findings.add(new Report.Finding(name, category, signatures,
			known.isEmpty() ? null : String.join(" / ", known.stream().map(KnownIssue::name).toList()),
			!known.isEmpty() && known.stream().allMatch(KnownIssue::isDisabled)));
		Path file = this.failures.resolve(category.name().toLowerCase()).resolve(name + ".txt");
		try {
			Files.createDirectories(file.getParent());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		write(file, detail);
	}

	private static String className(Path source) {
		String file = source.getFileName().toString();
		return file.substring(0, file.length() - ".java".length());
	}

	private static String javaExecutable() {
		return Path.of(System.getProperty("java.home"), "bin", "java").toString();
	}

	static String read(Path path) {
		try {
			return Files.readString(path);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	static Path write(Path path, String text) {
		try {
			return Files.writeString(path, text);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
