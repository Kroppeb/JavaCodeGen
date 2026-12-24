package org.vineflower.javacodegen.harness;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Describes what a run depends on besides its seed: the generator, the known issues it avoids and the config.
 */
final class RunOrigin {
	private RunOrigin() {
	}

	static String describe(Optional<Path> configFile, Optional<Path> knownIssues) {
		StringBuilder out = new StringBuilder();
		out.append("JavaCodeGen commit: ").append(commit(Path.of(""), "src", "agent", "build.gradle")).append('\n');
		knownIssues.ifPresent(dir -> out.append("Known issues commit: ").append(commit(dir, ".")).append('\n'));
		configFile.ifPresentOrElse(
			file -> out.append("Config, without comments:\n").append(withoutComments(Harness.read(file)).indent(2)),
			() -> out.append("Config: defaults\n"));
		return out.toString();
	}

	/**
	 * @param paths where uncommitted changes matter, relative to {@code dir}
	 */
	private static String commit(Path dir, String... paths) {
		List<String> status = new ArrayList<>(List.of("git", "status", "--porcelain", "--"));
		status.addAll(List.of(paths));
		try {
			ProcessOutput head = ProcessOutput.run(List.of("git", "rev-parse", "--short", "HEAD"), 0, dir.toAbsolutePath());
			if (head.exitCode() != 0) {
				return "unknown, not in a git repository";
			}
			boolean changed = !ProcessOutput.run(status, 0, dir.toAbsolutePath()).output().isBlank();
			return head.output().strip() + (changed ? " with uncommitted changes" : "");
		} catch (UncheckedIOException e) {
			return "unknown, can't run git";
		}
	}

	private static String withoutComments(String toml) {
		return String.join("\n", toml.lines().filter(line -> !line.isBlank() && !line.stripLeading().startsWith("#")).toList());
	}
}
