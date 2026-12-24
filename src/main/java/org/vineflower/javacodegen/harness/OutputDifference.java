package org.vineflower.javacodegen.harness;

import java.util.List;

/**
 * Compares what two runs of Vineflower made of the same class.
 */
final class OutputDifference {
	static final String KIND = "differs in: ";

	private OutputDifference() {
	}

	/**
	 * @return the kind of difference, then the lines that differ in both outputs; empty when they're the same
	 */
	static String describe(String first, String other) {
		if (first.equals(other)) {
			return "";
		}
		List<String> a = first.lines().toList();
		List<String> b = other.lines().toList();
		int start = 0;
		while (start < Math.min(a.size(), b.size()) && a.get(start).equals(b.get(start))) {
			start++;
		}
		int end = 0;
		while (end < Math.min(a.size(), b.size()) - start && a.get(a.size() - 1 - end).equals(b.get(b.size() - 1 - end))) {
			end++;
		}
		return KIND + kind(first, other) + "\n"
			+ "\none run, from line " + (start + 1) + ":\n" + String.join("\n", a.subList(start, a.size() - end)) + "\n"
			+ "\nanother run, from line " + (start + 1) + ":\n" + String.join("\n", b.subList(start, b.size() - end)) + "\n";
	}

	private static String kind(String first, String other) {
		if (Signatures.normalize(first).equals(Signatures.normalize(other))) {
			return "names or constants";
		}
		if (withoutJumps(first).equals(withoutJumps(other))) {
			return "jumps and labels";
		}
		if (sortedLines(first).equals(sortedLines(other))) {
			return "order";
		}
		return "code";
	}

	/**
	 * Braces go too, as a label can need a block of its own.
	 */
	private static String withoutJumps(String source) {
		return source.replaceAll("\\blabel\\d+:|\\b(?:break|continue)(?: label\\d+)?;|[{}\\s]", "");
	}

	private static List<String> sortedLines(String source) {
		return source.lines().map(String::trim).sorted().toList();
	}
}
