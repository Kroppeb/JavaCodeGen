package org.vineflower.javacodegen.harness;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs Vineflower in processes of its own, and finds the classes it hangs on.
 */
final class Decompiler {
	// Vineflower only writes its output once every class is done, so a hang loses its whole batch
	private static final int BATCH_SIZE = 250;

	private final List<String> command;
	private final long timeoutSeconds;
	private final Path workDir;

	/**
	 * @param command        starts Vineflower; the input and output directories are added to it
	 * @param timeoutSeconds limit of each process, which decompiles at most {@value #BATCH_SIZE} classes
	 * @param workDir        directory for the input of each process
	 */
	Decompiler(List<String> command, long timeoutSeconds, Path workDir) {
		this.command = List.copyOf(command);
		this.timeoutSeconds = timeoutSeconds;
		this.workDir = workDir;
	}

	/**
	 * @param hung  the output of Vineflower for each class it doesn't finish on its own
	 * @param notes what else went wrong
	 */
	record Result(Map<String, String> hung, List<String> notes, String log) {
	}

	/**
	 * @param names the top-level classes to decompile
	 */
	Result decompile(Path compiled, List<String> names, Path output) {
		Map<String, List<Path>> classFiles = classFiles(compiled);
		Map<String, String> hung = new LinkedHashMap<>();
		List<String> notes = new ArrayList<>();
		StringBuilder log = new StringBuilder();
		for (int start = 0; start < names.size(); start += BATCH_SIZE) {
			List<String> batch = names.subList(start, Math.min(start + BATCH_SIZE, names.size()));
			this.decompileGroup(batch, classFiles, output, hung, notes, log);
		}
		Files2.deleteRecursively(this.workDir);
		if (log.indexOf("java.lang.OutOfMemoryError") >= 0) {
			notes.add("Vineflower ran out of memory, see vineflower.log");
		}
		return new Result(hung, notes, log.toString());
	}

	private void decompileGroup(List<String> names, Map<String, List<Path>> classFiles, Path output, Map<String, String> hung, List<String> notes, StringBuilder log) {
		Files2.recreateDirectory(this.workDir);
		try {
			for (String name : names) {
				for (Path file : classFiles.get(name)) {
					Files.copy(file, this.workDir.resolve(file.getFileName()));
				}
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		List<String> command = new ArrayList<>(this.command);
		command.add(this.workDir.toAbsolutePath().toString());
		command.add(output.toAbsolutePath().toString());
		ProcessOutput process = ProcessOutput.run(command, this.timeoutSeconds);
		log.append(process.output());

		if (!process.timedOut()) {
			if (process.exitCode() != 0) {
				notes.add("Vineflower exited with " + process.exitCode() + ", see vineflower.log");
			}
		} else if (names.size() == 1) {
			hung.put(names.get(0), process.output());
		} else {
			int before = hung.size();
			int half = names.size() / 2;
			this.decompileGroup(names.subList(0, half), classFiles, output, hung, notes, log);
			this.decompileGroup(names.subList(half, names.size()), classFiles, output, hung, notes, log);
			if (hung.size() == before) {
				notes.add("Vineflower timed out on " + names.get(0) + " to " + names.get(names.size() - 1) + " together, but not on smaller groups of them");
			}
		}
	}

	/**
	 * The class files of each top-level class, including those of its nested and synthetic classes.
	 */
	private static Map<String, List<Path>> classFiles(Path compiled) {
		Map<String, List<Path>> out = new HashMap<>();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(compiled, "*.class")) {
			for (Path file : files) {
				String name = file.getFileName().toString();
				String topLevel = name.substring(0, name.length() - ".class".length()).split("\\$", 2)[0];
				out.computeIfAbsent(topLevel, k -> new ArrayList<>()).add(file);
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return out;
	}
}
