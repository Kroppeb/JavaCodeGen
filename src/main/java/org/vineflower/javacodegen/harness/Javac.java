package org.vineflower.javacodegen.harness;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Runs the configured JDK's javac on a batch of files. A file that doesn't compile is left out
 * and the rest is compiled again, so one bad file doesn't cost the whole batch. A file javac
 * crashes on or doesn't finish is left out the same way.
 */
final class Javac {
	private static final Pattern ERROR_LINE = Pattern.compile("^(.+\\.java):\\d+: error: ");
	// with -verbose; javac handles one class at a time up to code generation, so the last one checked is the one it crashed on
	private static final Pattern CHECKING = Pattern.compile("^\\[checking (\\S+)]");
	private static final String CRASH = "An exception has occurred in the compiler";
	private static final int BATCH_SIZE = 250;
	static final String TIMED_OUT = "javac timed out";

	private final Path javaHome;
	private final int release;
	private final long timeoutSeconds;
	private final Path workDir;

	/**
	 * @param timeoutSeconds limit of each process, which compiles at most {@value #BATCH_SIZE} classes; inferring
	 *                       the types of deeply nested generic calls can take javac hours
	 */
	Javac(Path javaHome, int release, long timeoutSeconds, Path workDir) {
		this.javaHome = javaHome;
		this.release = release;
		this.timeoutSeconds = timeoutSeconds;
		this.workDir = workDir;
	}

	/**
	 * @param crashed javac itself failed on this file or didn't finish, rather than reporting errors in it
	 */
	record Failure(boolean crashed, String output) {
	}

	/**
	 * Compiles into an emptied {@code outputDir}.
	 *
	 * @return the failure of each source that doesn't compile
	 */
	Map<Path, Failure> compile(List<Path> sources, Path outputDir) {
		Files2.recreateDirectory(outputDir);
		Map<Path, Failure> failed = new LinkedHashMap<>();
		List<Path> absolute = sources.stream().map(Path::toAbsolutePath).toList();
		// a crash compiles the rest of its batch again, so large runs with many crashes need small batches
		for (int start = 0; start < absolute.size(); start += BATCH_SIZE) {
			this.compileGroup(absolute.subList(start, Math.min(start + BATCH_SIZE, absolute.size())), outputDir, failed);
		}
		return failed;
	}

	private void compileGroup(List<Path> sources, Path outputDir, Map<Path, Failure> failed) {
		List<Path> remaining = new ArrayList<>(sources);
		// every round leaves out at least one file, so this ends
		while (!remaining.isEmpty()) {
			ProcessOutput result = this.run(remaining, outputDir);
			if (result.exitCode() == 0) {
				return;
			}
			if (result.timedOut()) {
				Path stuck = lastChecked(result.output(), remaining);
				if (stuck == null) {
					throw new IllegalStateException(TIMED_OUT + ", before checking any class:\n" + crashReport(result.output()));
				}
				failed.put(stuck, new Failure(true, TIMED_OUT));
				remaining.remove(stuck);
				continue;
			}
			Map<Path, StringBuilder> errors = parseErrors(result.output());
			if (errors.isEmpty()) {
				Path crashed = result.output().contains(CRASH) ? lastChecked(result.output(), remaining) : null;
				this.deleteCrashArguments();
				if (crashed != null) {
					failed.put(crashed, new Failure(true, crashReport(result.output())));
					remaining.remove(crashed);
					continue;
				}
				// no idea which file it failed on: bisect
				if (remaining.size() == 1) {
					failed.put(remaining.get(0), new Failure(true, crashReport(result.output())));
				} else {
					int half = remaining.size() / 2;
					this.compileGroup(remaining.subList(0, half), outputDir, failed);
					this.compileGroup(remaining.subList(half, remaining.size()), outputDir, failed);
				}
				return;
			}
			errors.forEach((path, text) -> failed.put(path.toAbsolutePath(), new Failure(false, text.toString())));
			remaining.removeIf(errors.keySet().stream().map(Path::toAbsolutePath).toList()::contains);
		}
	}

	private ProcessOutput run(List<Path> sources, Path outputDir) {
		try {
			Path argFile = this.workDir.resolve("javac-sources.txt");
			Files.write(argFile, sources.stream().map(p -> p.toAbsolutePath().toString()).toList());
			return ProcessOutput.run(List.of(
				this.javaHome.resolve("bin").resolve("javac").toString(),
				"--release", Integer.toString(this.release),
				"-encoding", "UTF-8",
				"-g",
				"-nowarn",
				"-Xmaxerrs", "100000",
				"-verbose",
				"-d", outputDir.toAbsolutePath().toString(),
				"@" + argFile.toAbsolutePath()
			), this.timeoutSeconds, this.workDir);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * javac writes its arguments to javac.&lt;date&gt;.args in the working directory when it crashes.
	 */
	private void deleteCrashArguments() {
		try (var files = Files.newDirectoryStream(this.workDir, "javac.*.args")) {
			for (Path file : files) {
				Files.delete(file);
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static Path lastChecked(String output, List<Path> sources) {
		String checked = null;
		for (String line : output.lines().toList()) {
			Matcher matcher = CHECKING.matcher(line);
			if (matcher.find()) {
				checked = matcher.group(1);
			}
		}
		if (checked == null) {
			return null;
		}
		String file = checked.substring(checked.lastIndexOf('.') + 1) + ".java";
		return sources.stream().filter(p -> p.getFileName().toString().equals(file)).findFirst().orElse(null);
	}

	/**
	 * The output without the -verbose noise.
	 */
	private static String crashReport(String output) {
		return output.lines()
			.filter(line -> !line.startsWith("[") || line.startsWith("[checking"))
			.collect(Collectors.joining("\n"));
	}

	private static Map<Path, StringBuilder> parseErrors(String output) {
		Map<Path, StringBuilder> errors = new LinkedHashMap<>();
		StringBuilder current = null;
		for (String line : output.lines().toList()) {
			if (line.startsWith("[")) {
				// -verbose progress, e.g. [checking X]
				continue;
			}
			Matcher matcher = ERROR_LINE.matcher(line);
			if (matcher.find()) {
				current = errors.computeIfAbsent(Path.of(matcher.group(1)), p -> new StringBuilder());
			} else if (line.matches("^\\S.*\\.java:\\d+: .*")) {
				// a warning or note of another file
				current = null;
			}
			if (current != null) {
				current.append(line).append('\n');
			}
		}
		return errors;
	}
}
