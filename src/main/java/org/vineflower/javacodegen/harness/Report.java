package org.vineflower.javacodegen.harness;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * What a harness run found. Details of every failure are in {@code output/failures/<category>/}.
 */
public final class Report {
	public enum Category {
		// bugs in the generator or harness
		GENERATOR_COMPILE_ERROR("generated code doesn't compile (generator bug)"),
		GENERATOR_NONDETERMINISTIC("original behaves differently between runs (generator bug)"),
		RUN_ERROR("original doesn't load or verify (javac or harness bug)"),
		JAVAC_CRASH("javac crashed or didn't finish (javac bug)"),
		ECJ_CRASH("ecj crashed or didn't finish on the original (ecj bug)"),
		ECJ_LOAD_FAILURE("ecj's class doesn't load or verify, and javac made none to compare with (ecj bug)"),
		COMPILER_MISMATCH("the original behaves differently compiled by javac and by ecj (bug in either)"),
		// decompiler findings
		NOT_DECOMPILED("no decompiled source"),
		DECOMPILE_HANG("Vineflower doesn't finish"),
		DECOMPILE_NONDETERMINISTIC("Vineflower's output varies between runs"),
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

	/**
	 * @param knownIssue      the names of the known issues it matches, null when it's new
	 * @param knownIssueLeaked whether all of them have a disable config, which should have prevented this
	 */
	record Finding(String className, Category category, List<String> signatures, String knownIssue, boolean knownIssueLeaked) {
	}

	public final long globalSeed;
	int generated;
	int rejectedSeeds;
	int matches;
	int skipped;
	/**
	 * Classes whose javac and ecj builds behaved the same, or -1 when they weren't compared.
	 */
	int compilersAgree = -1;
	final List<Finding> findings = new ArrayList<>();
	final List<String> notes = new ArrayList<>();

	Report(long globalSeed) {
		this.globalSeed = globalSeed;
	}

	/**
	 * One line per finding: class, category, known issue or "-", signatures separated by " | ".
	 */
	String toTsv() {
		StringBuilder out = new StringBuilder();
		for (Finding finding : this.findings) {
			out.append(finding.className).append('\t').append(finding.category.name().toLowerCase()).append('\t')
				.append(finding.knownIssue == null ? "-" : finding.knownIssue).append('\t')
				.append(String.join(" | ", finding.signatures)).append('\n');
		}
		return out.toString();
	}

	@Override
	public String toString() {
		StringBuilder out = new StringBuilder();
		out.append("Global seed: ").append(this.globalSeed).append('\n');
		out.append("Generated ").append(this.generated).append(" classes (").append(this.rejectedSeeds).append(" seeds rejected by the config)\n");
		out.append("Behaved the same after recompiling: ").append(this.matches).append('\n');
		out.append("Not compared, the original doesn't terminate: ").append(this.skipped).append('\n');
		if (this.compilersAgree >= 0) {
			out.append("Behaved the same compiled by javac and by ecj: ").append(this.compilersAgree).append('\n');
		}

		Map<Category, List<Finding>> byCategory = this.findings.stream()
			.collect(Collectors.groupingBy(Finding::category, () -> new EnumMap<>(Category.class), Collectors.toList()));
		byCategory.forEach((category, list) -> out.append(category.description).append(": ").append(list.size()).append('\n'));

		// a class with several errors counts for each of them
		Map<String, List<String>> bySignature = new LinkedHashMap<>();
		Map<String, List<String>> leaked = new TreeMap<>();
		Map<String, List<String>> expected = new TreeMap<>();
		for (Finding finding : this.findings) {
			if (finding.knownIssue != null) {
				(finding.knownIssueLeaked ? leaked : expected).computeIfAbsent(finding.knownIssue, k -> new ArrayList<>()).add(finding.className);
			} else {
				for (String signature : finding.signatures) {
					bySignature.computeIfAbsent(signature, k -> new ArrayList<>()).add(finding.className);
				}
			}
		}
		out.append("\nNew findings by signature:\n");
		appendGroups(out, bySignature);
		if (!leaked.isEmpty()) {
			out.append("\nKnown issues that still showed up despite their disable config (check: imprecise disable, or another bug):\n");
			appendGroups(out, leaked);
		}
		if (!expected.isEmpty()) {
			out.append("\nKnown issues without a way to disable them:\n");
			appendGroups(out, expected);
		}
		if (!this.notes.isEmpty()) {
			out.append('\n');
			this.notes.forEach(note -> out.append(note).append('\n'));
		}
		return out.toString();
	}

	private static void appendGroups(StringBuilder out, Map<String, List<String>> groups) {
		groups.entrySet().stream()
			.sorted(Comparator.comparingInt((Map.Entry<String, List<String>> e) -> e.getValue().size()).reversed())
			.forEach(e -> {
				List<String> names = e.getValue().stream().distinct().toList();
				out.append(String.format("%5d  %s%n", names.size(), e.getKey()));
				out.append("       ").append(String.join(", ", names.stream().limit(8).toList()))
					.append(names.size() > 8 ? ", ..." : "").append('\n');
			});
	}
}
