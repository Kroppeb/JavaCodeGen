package org.vineflower.javacodegen.config;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * @param count            amount of classes per run
 * @param seed             global seed; a random one is picked and printed when absent
 * @param output           directory that receives fuzzed/compiled/decompiled/recompiled
 * @param javaHome         JDK whose javac compiles the generated and the decompiled classes; needs {@code --release}, so 9+
 * @param javacSeconds     wall-clock limit of one javac process, which compiles up to 250 classes
 * @param compiler         compiler of the generated classes; the decompiled ones are always compiled by javac
 * @param ecjJar           ecj jar or classes directory to use instead of the bundled ecj, e.g. a nightly build with fixes
 * @param ecjArgs          extra arguments for ecj, when it is the compiler
 * @param ecjSeconds       wall-clock limit of ecj on one class
 * @param vineflowerJar    decompiler to test; without it the run stops after compiling
 * @param vineflowerArgs   extra arguments passed to Vineflower before the input and output paths
 * @param decompileSeconds wall-clock limit of one Vineflower process, which decompiles up to 250 classes
 * @param decompileRuns    how often to decompile everything, to find classes whose output varies; only the first output is checked further
 * @param fuel             back-edges and method entries the original class may use before it counts as non-terminating
 * @param runSeconds       wall-clock limit of one run of one class, for loops that are short but slow
 * @param timeoutSeconds   wall-clock limit of the runner process, which runs all classes
 * @param knownIssues      directory with a folder per known issue, see {@code README.md}
 * @param validators       checks on the decompiled source: stackVar, intTrue, label
 */
public record HarnessConfig(
	int count,
	OptionalLong seed,
	Path output,
	Path javaHome,
	long javacSeconds,
	Compiler compiler,
	Optional<Path> ecjJar,
	List<String> ecjArgs,
	long ecjSeconds,
	Optional<Path> vineflowerJar,
	List<String> vineflowerArgs,
	long decompileSeconds,
	int decompileRuns,
	long fuel,
	long runSeconds,
	long timeoutSeconds,
	Optional<Path> knownIssues,
	List<String> validators
) {
	public static final int DEFAULT_COUNT = 500;
	public static final Path DEFAULT_OUTPUT = Path.of("output");
	public static final List<String> DEFAULT_VINEFLOWER_ARGS = List.of("-jrt=1");
	public static final long DEFAULT_JAVAC_SECONDS = 180;
	public static final long DEFAULT_ECJ_SECONDS = 30;
	public static final long DEFAULT_DECOMPILE_SECONDS = 60;
	public static final int DEFAULT_DECOMPILE_RUNS = 1;
	public static final long DEFAULT_FUEL = 100_000;
	public static final long DEFAULT_RUN_SECONDS = 5;
	public static final long DEFAULT_TIMEOUT_SECONDS = 1800;

	public static final Compiler DEFAULT_COMPILER = Compiler.JAVAC;

	public enum Compiler {
		JAVAC,
		ECJ,
	}

	public static final List<String> DEFAULT_VALIDATORS = List.of("stackVar", "intTrue", "label");

	public HarnessConfig {
		ecjArgs = List.copyOf(ecjArgs);
		vineflowerArgs = List.copyOf(vineflowerArgs);
		validators = List.copyOf(validators);
	}

	public static Path runningJavaHome() {
		return Path.of(System.getProperty("java.home"));
	}

	public static HarnessConfig defaults() {
		return new HarnessConfig(
			DEFAULT_COUNT, OptionalLong.empty(), DEFAULT_OUTPUT, runningJavaHome(), DEFAULT_JAVAC_SECONDS, DEFAULT_COMPILER, Optional.empty(), List.of(), DEFAULT_ECJ_SECONDS, Optional.empty(),
			DEFAULT_VINEFLOWER_ARGS, DEFAULT_DECOMPILE_SECONDS, DEFAULT_DECOMPILE_RUNS, DEFAULT_FUEL, DEFAULT_RUN_SECONDS, DEFAULT_TIMEOUT_SECONDS, Optional.empty(), DEFAULT_VALIDATORS);
	}
}
