package org.vineflower.javacodegen.harness;

import org.vineflower.javacodegen.config.GeneratorConfig;
import org.vineflower.javacodegen.config.HarnessConfig;
import org.vineflower.javacodegen.validation.FileValidator;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Whether a candidate source still shows one specific finding: it has to compile, and its
 * decompiled form has to produce the same signature in the same category.
 */
final class FailureCheck implements Predicate<String> {
	private final String className;
	private final Report.Category category;
	private final String signature;
	private final GeneratorConfig generator;
	private final HarnessConfig harness;
	private final VineflowerLibrary vineflower;
	private final List<FileValidator> validators;
	private final Path agentJar;
	private final Path work;

	FailureCheck(String className, Report.Category category, String signature, GeneratorConfig generator, HarnessConfig harness, Path agentJar, Path work) {
		this.className = className;
		this.category = category;
		this.signature = signature;
		this.generator = generator;
		this.harness = harness;
		this.vineflower = new VineflowerLibrary(harness.vineflowerJar().orElseThrow(), harness.vineflowerArgs());
		this.validators = Harness.validators(generator, harness);
		this.agentJar = agentJar;
		this.work = work;
	}

	@Override
	public boolean test(String source) {
		return this.evaluate(source).isPresent();
	}

	/**
	 * @return the details of the finding, when the candidate still shows it
	 */
	Optional<Outcome> evaluate(String source) {
		Path compiled = this.work.resolve("compiled");
		Path decompiled = this.work.resolve("decompiled");
		Path recompiled = this.work.resolve("recompiled");
		for (Path dir : List.of(compiled, decompiled, recompiled)) {
			Files2.recreateDirectory(dir);
		}
		int release = this.generator.javaVersion();
		if (!InProcessJavac.compile(this.className, source, release, compiled).success()) {
			return Optional.empty();
		}
		try {
			this.vineflower.decompile(compiled, decompiled);
		} catch (IllegalStateException e) {
			return Optional.empty();
		}
		Path file = decompiled.resolve(this.className + ".java");
		if (!Files.exists(file)) {
			return this.matches(Report.Category.NOT_DECOMPILED, "", "");
		}
		String text = Harness.read(file);
		if (text.contains(Harness.GAVE_UP_MARKER)) {
			return this.matches(Report.Category.GAVE_UP, text, text);
		}
		if (this.category == Report.Category.VALIDATOR) {
			return this.matches(Report.Category.VALIDATOR, Harness.validate(this.validators, text), text);
		}

		InProcessJavac.Result result = InProcessJavac.compile(this.className, text, release, recompiled);
		if (result.crashed()) {
			return this.matches(Report.Category.JAVAC_CRASH, "", text);
		}
		if (!result.errors().isEmpty()) {
			return this.matches(Report.Category.RECOMPILE_ERROR, result.errors(), text);
		}
		if (this.category != Report.Category.MISMATCH && this.category != Report.Category.HANG) {
			return Optional.empty();
		}

		Runner.Launch launch = Runner.launch(this.agentJar, Harness.CLASS_PREFIX, compiled, recompiled,
			this.harness.fuel(), this.harness.runSeconds(), this.work.resolve("results.tsv"), List.of(this.className), this.harness.timeoutSeconds());
		Runner.Result run = launch.completed().get(this.className);
		if (run == null) {
			return Optional.empty();
		}
		return switch (run.verdict()) {
			case MISMATCH -> this.matches(Report.Category.MISMATCH, run.detail(), text);
			case HANG -> this.matches(Report.Category.HANG, run.detail(), text);
			default -> Optional.empty();
		};
	}

	/**
	 * @param decompiled what Vineflower made of the candidate
	 */
	record Outcome(String detail, String decompiled) {
	}

	private Optional<Outcome> matches(Report.Category category, String detail, String decompiled) {
		if (category == this.category && Signatures.of(category, detail).contains(this.signature)) {
			return Optional.of(new Outcome(detail, decompiled));
		}
		return Optional.empty();
	}
}
