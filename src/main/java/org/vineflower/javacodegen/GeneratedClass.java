package org.vineflower.javacodegen;

import org.vineflower.javacodegen.config.GeneratorConfig;
import org.vineflower.javacodegen.statement.LabelIds;
import org.vineflower.javacodegen.statement.Statement;

/**
 * A generated class; {@code public void test(Random rnd)} is what the harness runs.
 *
 * @param seed     the seed that generated it; with the same config it generates the same source
 * @param attempts how many seeds were rejected before this one, see {@link GenerationRejected}
 */
public record GeneratedClass(String name, long seed, int attempts, String source) {
	public static final String METHOD_NAME = "test";
	private static final int MAX_ATTEMPTS = 100;

	/**
	 * Generates from {@code seed}, or when the config rejects it, from the seeds derived from it.
	 */
	public static GeneratedClass generate(String name, GeneratorConfig config, long seed) {
		long attemptSeed = seed;
		for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
			try {
				Creator creator = new Creator(name, config, attemptSeed);
				String source = render(name, attemptSeed, creator.method());
				return new GeneratedClass(name, attemptSeed, attempt, creator.reuseNames(source));
			} catch (GenerationRejected e) {
				attemptSeed = deriveSeed(attemptSeed);
			}
		}
		throw new IllegalStateException("Config rejected " + MAX_ATTEMPTS + " seeds in a row, starting at " + seed);
	}

	static long deriveSeed(long seed) {
		// splitmix64 step
		long z = seed + 0x9E3779B97F4A7C15L;
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}

	public static String render(String name, long seed, Creator.GeneratedMethod method) {
		LabelIds.reset();
		StringBuilder builder = new StringBuilder();
		builder.append("import java.io.Serializable;\n");
		builder.append("import java.util.*;\n");
		builder.append("import java.util.function.*;\n");
		builder.append("import java.util.stream.*;\n");
		builder.append("import java.lang.annotation.*;\n\n");
		builder.append("// seed: ").append(seed).append('\n');
		if (method.swarm() != null) {
			builder.append("// ").append(method.swarm()).append('\n');
		}
		builder.append("public class ").append(name).append(" {\n");
		method.members().javaLike(builder, "\t");
		builder.append("\tpublic void ").append(METHOD_NAME).append("(Random ").append(Creator.RANDOM_PARAMETER).append(") {\n");
		for (Statement statement : method.body().statements()) {
			statement.javaLike(builder, "\t\t");
		}
		builder.append("\t}\n");
		builder.append("}\n");
		return builder.toString();
	}
}
