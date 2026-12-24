package org.vineflower.javacodegen;

/**
 * The configured weights, rules or limits left no valid option. The caller retries with another seed.
 */
public class GenerationRejected extends RuntimeException {
	public GenerationRejected(String message) {
		super(message, null, false, false);
	}
}
