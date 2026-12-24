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
import java.util.List;
import java.util.Map;
import java.util.Random;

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
	static final String GAVE_UP_MARKER = "$VF: Couldn't be decompiled";

	private final GeneratorConfig generator;
	private final HarnessConfig harness;
	private final List<KnownIssue> knownIssues;
	private final Path fuzzed;
	private final Path compiled;
	private final Path decompiled;
	private final Path recompiled;
	private final Path failures;

	public Harness(GeneratorConfig generator, HarnessConfig harness) {
		this.knownIssues = harness.knownIssues().map(KnownIssue::loadAll).orElse(List.of());
		this.generator = KnownIssue.disableAll(generator, this.knownIssues);
		this.harness = harness;
		Path output = harness.output();
		this.fuzzed = output.resolve("fuzzed");
		this.compiled = output.resolve("compiled");
		this.decompiled = output.resolve("decompiled");
		this.recompiled = output.resolve("recompiled");
		this.failures = output.resolve("failures");
	}

	public static void main(String[] args) {
		ConfigLoader.Config config = args.length > 0
			? ConfigLoader.load(Path.of(args[0]))
			: new ConfigLoader.Config(GeneratorConfig.defaults(), HarnessConfig.defaults());
		Report report = new Harness(config.generator(), config.harness()).run();
		String text = report.toString();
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
		Javac javac = new Javac(this.harness.javaHome(), this.generator.javaVersion(), this.harness.output());
		Map<Path, Javac.Failure> compileErrors = javac.compile(sources, this.compiled);
		compileErrors.forEach((path, failure) -> this.recordFailure(report,
			failure.crashed() ? Report.Category.JAVAC_CRASH : Report.Category.GENERATOR_COMPILE_ERROR, className(path), failure.output()));
		List<String> names = new ArrayList<>(sources.stream().filter(p -> !compileErrors.containsKey(p.toAbsolutePath())).map(Harness::className).toList());

		if (this.harness.vineflowerJar().isEmpty()) {
			report.notes.add("No vineflowerJar configured, stopped after compiling.");
			return report;
		}

		// decompile
		List<String> command = new ArrayList<>(List.of(javaExecutable(), "-jar", this.harness.vineflowerJar().get().toString()));
		command.addAll(this.harness.vineflowerArgs());
		command.add(this.compiled.toAbsolutePath().toString());
		command.add(this.decompiled.toAbsolutePath().toString());
		ProcessOutput vineflower = ProcessOutput.run(command, 0);
		write(this.harness.output().resolve("vineflower.log"), vineflower.output());
		if (vineflower.exitCode() != 0) {
			report.notes.add("Vineflower exited with " + vineflower.exitCode() + ", see vineflower.log");
		}

		// validate and recompile
		List<FileValidator> validators = validators(this.generator, this.harness);
		List<Path> decompiledSources = new ArrayList<>();
		for (String name : names) {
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

	private void runAndCompare(Report report, List<String> names) {
		String agentJar = System.getProperty(AGENT_JAR_PROPERTY);
		if (agentJar == null) {
			report.notes.add("System property " + AGENT_JAR_PROPERTY + " isn't set, so nothing was run. Use ./gradlew run.");
			return;
		}
		if (names.isEmpty()) {
			return;
		}
		Map<String, Runner.Result> results = new HashMap<>();
		List<String> remaining = names;
		StringBuilder log = new StringBuilder();
		while (!remaining.isEmpty()) {
			Runner.Launch launch = Runner.launch(
				Path.of(agentJar), CLASS_PREFIX, this.compiled, this.recompiled, this.harness.fuel(), this.harness.runSeconds(),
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
		write(this.harness.output().resolve("runner.log"), log.toString());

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
