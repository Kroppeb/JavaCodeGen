package org.vineflower.javacodegen.config;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * @param count          amount of classes per run
 * @param seed           global seed; a random one is picked and printed when absent
 * @param output         directory that receives fuzzed/compiled/decompiled/recompiled
 * @param javaHome       JDK used for javac and for running the classes
 * @param vineflowerJar  decompiler to test; without it the run stops after compiling
 * @param vineflowerArgs extra arguments passed to Vineflower before the input and output paths
 * @param fuel           back-edges and method entries the original class may use before it counts as non-terminating
 * @param timeoutSeconds wall-clock limit of one runner process
 */
public record HarnessConfig(
	int count,
	OptionalLong seed,
	Path output,
	Path javaHome,
	Optional<Path> vineflowerJar,
	List<String> vineflowerArgs,
	long fuel,
	long timeoutSeconds
) {
	public static final int DEFAULT_COUNT = 500;
	public static final Path DEFAULT_OUTPUT = Path.of("output");
	public static final List<String> DEFAULT_VINEFLOWER_ARGS = List.of("-jrt=1");
	public static final long DEFAULT_FUEL = 1_000_000;
	public static final long DEFAULT_TIMEOUT_SECONDS = 300;

	public HarnessConfig {
		vineflowerArgs = List.copyOf(vineflowerArgs);
	}

	public static Path runningJavaHome() {
		return Path.of(System.getProperty("java.home"));
	}

	public static HarnessConfig defaults() {
		return new HarnessConfig(
			DEFAULT_COUNT, OptionalLong.empty(), DEFAULT_OUTPUT, runningJavaHome(), Optional.empty(),
			DEFAULT_VINEFLOWER_ARGS, DEFAULT_FUEL, DEFAULT_TIMEOUT_SECONDS);
	}
}
