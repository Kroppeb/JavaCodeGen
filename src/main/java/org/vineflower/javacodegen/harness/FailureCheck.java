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
	// a decompile takes milliseconds in this JVM, and enough of them find output that is different in one of ten runs
	private static final int NONDETERMINISM_RUNS = 30;

	private final String className;
	private final Report.Category category;
	private final String signature;
	private final GeneratorConfig generator;
	private final HarnessConfig harness;
	// absent when the config has no jar, which only findings about decompiled code need
	private final Optional<VineflowerLibrary> vineflower;
	private final Ecj ecj;
	private final List<FileValidator> validators;
	private final Path agentJar;
	private final Path work;
	// the last source that showed the finding: a rare one may not show up when evaluating it again
	private String foundIn;
	private Outcome found;

	FailureCheck(String className, Report.Category category, String signature, GeneratorConfig generator, HarnessConfig harness, Path agentJar, Path work) {
		this.className = className;
		this.category = category;
		this.signature = signature;
		this.generator = generator;
		this.harness = harness;
		this.vineflower = harness.vineflowerJar().map(jar -> new VineflowerLibrary(jar, harness.vineflowerArgs()));
		this.validators = Harness.validators(generator, harness);
		this.ecj = new Ecj(harness.ecjJar(), harness.ecjSeconds());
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
		if (source.equals(this.foundIn)) {
			return Optional.of(this.found);
		}
		Optional<Outcome> outcome = this.evaluateAgain(source);
		if (outcome.isPresent()) {
			this.foundIn = source;
			this.found = outcome.get();
		}
		return outcome;
	}

	private Optional<Outcome> evaluateAgain(String source) {
		Path compiled = this.work.resolve("compiled");
		Path decompiled = this.work.resolve("decompiled");
		Path recompiled = this.work.resolve("recompiled");
		Path sourceDir = this.work.resolve("source");
		for (Path dir : List.of(sourceDir, compiled, decompiled, recompiled)) {
			Files2.recreateDirectory(dir);
		}
		int release = this.generator.javaVersion();
		boolean ecj = this.harness.compiler() == HarnessConfig.Compiler.ECJ;
		InProcessJavac.Result original = ecj
			? this.ecj.compileTogether(List.of(Harness.write(sourceDir.resolve(this.className + ".java"), source).toString()), release, this.harness.ecjArgs(), compiled)
			: InProcessJavac.compile(this.className, source, release, compiled);
		if (original.crashed()) {
			// ecj also generates code for a source with errors, and can crash on that; javac crashes itself on some valid code
			if (ecj) {
				InProcessJavac.Result other = InProcessJavac.compile(this.className, source, release, recompiled);
				if (!other.success() && !other.crashed()) {
					return Optional.empty();
				}
			}
			// and javac may crash on a candidate with errors, so the other compiler mustn't report any; it crashes itself on some valid code
			if (!ecj) {
				InProcessJavac.Result other = this.ecj.compileTogether(List.of(Harness.write(sourceDir.resolve(this.className + ".java"), source).toString()), release, List.of(), recompiled);
				if (!other.success() && !other.crashed()) {
					return Optional.empty();
				}
			}
			return this.matches(ecj ? Report.Category.ECJ_CRASH : Report.Category.JAVAC_CRASH, original.errors(), "");
		}
		if (!original.success()) {
			// the other compiler has to accept the candidate, or most of them would only have an error of their own
			boolean valid = this.category == Report.Category.GENERATOR_COMPILE_ERROR && (ecj
				? InProcessJavac.compile(this.className, source, release, recompiled)
				: this.ecj.compileTogether(List.of(Harness.write(sourceDir.resolve(this.className + ".java"), source).toString()), release, List.of(), recompiled)).success();
			return valid ? this.matches(this.category, original.errors(), "") : Optional.empty();
		}
		if (this.category == Report.Category.COMPILER_MISMATCH) {
			return this.compilerMismatch(source, release, compiled, recompiled);
		}
		if (this.category == Report.Category.RUN_ERROR) {
			return this.loadFailure(compiled);
		}
		if (this.category == Report.Category.ECJ_LOAD_FAILURE) {
			// ecj may accept a candidate that isn't valid; javac crashes itself on some valid code
			InProcessJavac.Result other = InProcessJavac.compile(this.className, source, release, recompiled);
			return other.success() || other.crashed() ? this.loadFailure(compiled) : Optional.empty();
		}
		if (this.vineflower.isEmpty()) {
			return Optional.empty();
		}
		VineflowerLibrary vineflower = this.vineflower.get();
		try {
			vineflower.decompile(compiled, decompiled);
		} catch (IllegalStateException e) {
			return Optional.empty();
		}
		Path file = decompiled.resolve(this.className + ".java");
		if (!Files.exists(file)) {
			return this.matches(Report.Category.NOT_DECOMPILED, "", "");
		}
		String text = Harness.read(file);
		if (this.category == Report.Category.DECOMPILE_NONDETERMINISTIC) {
			return this.nondeterministic(vineflower, compiled, decompiled, file, text);
		}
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
	 * Whether Vineflower's output varies between runs.
	 */
	private Optional<Outcome> nondeterministic(VineflowerLibrary vineflower, Path compiled, Path decompiled, Path file, String first) {
		for (int run = 1; run < NONDETERMINISM_RUNS; run++) {
			try {
				vineflower.decompile(compiled, decompiled);
			} catch (IllegalStateException e) {
				return Optional.empty();
			}
			String difference = OutputDifference.describe(first, Harness.read(file));
			Optional<Outcome> outcome = difference.isEmpty() ? Optional.empty() : this.matches(this.category, difference, first);
			if (outcome.isPresent()) {
				return outcome;
			}
		}
		return Optional.empty();
	}

	/**
	 * Whether the compiled class fails to load, e.g. because it doesn't verify.
	 */
	private Optional<Outcome> loadFailure(Path compiled) {
		Runner.Launch launch = Runner.launch(this.agentJar, Harness.CLASS_PREFIX, compiled, compiled,
			this.harness.fuel(), this.harness.runSeconds(), this.work.resolve("results.tsv"), List.of(this.className), this.harness.timeoutSeconds());
		Runner.Result run = launch.completed().get(this.className);
		return run != null && run.verdict() == Runner.Verdict.ERROR ? this.matches(this.category, run.detail(), "") : Optional.empty();
	}

	/**
	 * Whether the classes ecj compiled behave differently from javac's build of the same source.
	 */
	private Optional<Outcome> compilerMismatch(String source, int release, Path byEcj, Path byJavac) {
		if (!InProcessJavac.compile(this.className, source, release, byJavac).success()) {
			return Optional.empty();
		}
		Runner.Launch launch = Runner.launch(this.agentJar, Harness.CLASS_PREFIX, byJavac, byEcj,
			this.harness.fuel(), this.harness.runSeconds(), this.work.resolve("results.tsv"), List.of(this.className), this.harness.timeoutSeconds());
		Runner.Result run = launch.completed().get(this.className);
		if (run == null) {
			return Optional.empty();
		}
		return switch (run.verdict()) {
			case MISMATCH, HANG -> this.matches(Report.Category.COMPILER_MISMATCH, run.detail(), "");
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
