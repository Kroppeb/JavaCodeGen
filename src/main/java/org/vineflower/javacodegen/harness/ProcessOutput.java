package org.vineflower.javacodegen.harness;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * @param timedOut whether the process was killed for running too long
 */
record ProcessOutput(int exitCode, String output, boolean timedOut) {
	/**
	 * Runs a command with stderr merged into stdout.
	 *
	 * @param timeoutSeconds 0 for no limit
	 */
	static ProcessOutput run(List<String> command, long timeoutSeconds) {
		return run(command, timeoutSeconds, null);
	}

	/**
	 * @param workDir null for the current directory
	 */
	static ProcessOutput run(List<String> command, long timeoutSeconds, Path workDir) {
		try {
			ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
			if (workDir != null) {
				builder.directory(workDir.toFile());
			}
			Process process = builder.start();
			// read on another thread, a full pipe would block the process
			StringBuilder output = new StringBuilder();
			Thread reader = Thread.ofVirtual().start(() -> {
				try {
					output.append(new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
				} catch (IOException e) {
					throw new UncheckedIOException(e);
				}
			});
			boolean finished = true;
			if (timeoutSeconds == 0) {
				process.waitFor();
			} else {
				finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
			}
			if (!finished) {
				process.destroyForcibly().waitFor();
			}
			reader.join();
			return new ProcessOutput(finished ? process.exitValue() : -1, output.toString(), !finished);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}
}
