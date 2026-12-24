package org.vineflower.javacodegen.harness;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * What a harness run found. Details of every failure are in {@code output/failures/<category>/}.
 */
public final class Report {
	public enum Category {
		// bugs in the generator or harness
		GENERATOR_COMPILE_ERROR("generated code doesn't compile (generator bug)"),
		GENERATOR_NONDETERMINISTIC("original behaves differently between runs (generator bug)"),
		RUN_ERROR("original doesn't load or verify (javac or harness bug)"),
		JAVAC_CRASH("javac crashed (javac bug)"),
		// decompiler findings
		NOT_DECOMPILED("no decompiled source"),
		GAVE_UP("Vineflower couldn't decompile a method"),
		VALIDATOR("suspicious decompiled source"),
		RECOMPILE_ERROR("decompiled code doesn't compile"),
		MISMATCH("recompiled code behaves differently"),
		HANG("recompiled code doesn't terminate"),
		RUNNER_DIED("runner crashed or timed out on this one"),
		;

		private final String description;

		Category(String description) {
			this.description = description;
		}
	}

	public final long globalSeed;
	int generated;
	int rejectedSeeds;
	int matches;
	int skipped;
	final Map<Category, List<String>> failures = new EnumMap<>(Category.class);
	final List<String> notes = new ArrayList<>();

	Report(long globalSeed) {
		this.globalSeed = globalSeed;
	}

	@Override
	public String toString() {
		StringBuilder out = new StringBuilder();
		out.append("Global seed: ").append(this.globalSeed).append('\n');
		out.append("Generated ").append(this.generated).append(" classes (").append(this.rejectedSeeds).append(" seeds rejected by the config)\n");
		out.append("Behaved the same after recompiling: ").append(this.matches).append('\n');
		out.append("Not compared, the original doesn't terminate: ").append(this.skipped).append('\n');
		this.failures.forEach((category, names) -> {
			out.append(category.description).append(": ").append(names.size()).append('\n');
			out.append("    ").append(String.join(", ", names.stream().limit(30).toList()));
			if (names.size() > 30) {
				out.append(", ...");
			}
			out.append('\n');
		});
		this.notes.forEach(note -> out.append(note).append('\n'));
		return out.toString();
	}
}
