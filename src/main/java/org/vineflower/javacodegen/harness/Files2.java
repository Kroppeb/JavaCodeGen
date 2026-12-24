package org.vineflower.javacodegen.harness;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

final class Files2 {
	private Files2() {
	}

	static void recreateDirectory(Path dir) {
		deleteRecursively(dir);
		try {
			Files.createDirectories(dir);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	static void deleteRecursively(Path dir) {
		try {
			if (Files.exists(dir)) {
				try (Stream<Path> walk = Files.walk(dir)) {
					for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
						Files.delete(path);
					}
				}
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
