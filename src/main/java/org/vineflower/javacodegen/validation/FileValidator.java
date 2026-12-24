package org.vineflower.javacodegen.validation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Looks for patterns in decompiled source that point at a decompiler bug.
 */
@FunctionalInterface
public interface FileValidator {
	/**
	 * @throws IllegalStateException describing what was found
	 */
	void validate(String text);

	default void validate(Path path) {
		try {
			this.validate(Files.readString(path));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
