package org.vineflower.javacodegen.harness;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the details of a finding into short signatures, so findings caused by the same bug group
 * together: names, numbers and literals are replaced by placeholders.
 */
final class Signatures {
	private static final Pattern COMPILE_ERROR = Pattern.compile("\\.java:\\d+: error: (.*)");
	private static final Pattern SYMBOL = Pattern.compile("^\\s*symbol:\\s+(\\w+)\\s+(.*)$");
	private static final Pattern EXCEPTION = Pattern.compile("^(?:// )?(?:[\\w$]+\\.)*([\\w$]+(?:Error|Exception))(?::\\s*(.*))?$");
	private static final Pattern FRAME = Pattern.compile("^\\s*(?:// )?\\s*at (?:[\\w.]+/)?(?:[\\w$]+\\.)*([\\w$]+\\.[\\w$<>]+)\\(");

	private Signatures() {
	}

	static List<String> of(Report.Category category, String detail) {
		return switch (category) {
			case GENERATOR_COMPILE_ERROR -> compileErrors("compile", detail);
			case RECOMPILE_ERROR -> compileErrors("recompile", detail);
			case JAVAC_CRASH -> List.of(detail.equals(Javac.TIMED_OUT) ? "javac hang" : "javac crash: " + exception(detail));
			case ECJ_CRASH -> List.of(detail.equals(Ecj.TIMED_OUT) ? "ecj hang" : "ecj crash: " + exception(detail));
			// the verifier's "Reason:" is on a line of its own, so its message tells verify errors apart
			case RUN_ERROR -> List.of("load failure: " + firstMatching(detail, "VerifyError", "Error"));
			case ECJ_LOAD_FAILURE -> List.of("ecj load failure: " + firstMatching(detail, "VerifyError", "Error"));
			case DECOMPILE_HANG -> List.of("decompile hang");
			case DECOMPILE_NONDETERMINISTIC -> List.of("decompiled differently: " + detail.lines().findFirst().orElseThrow().substring(OutputDifference.KIND.length()));
			case GAVE_UP -> List.of("gave up: " + exception(detail));
			case VALIDATOR -> detail.lines().map(line -> "validator: " + normalize(line)).distinct().toList();
			case MISMATCH -> mismatch("mismatch", detail);
			case COMPILER_MISMATCH -> mismatch("compiler mismatch", detail);
			case HANG -> List.of("hang");
			case NOT_DECOMPILED -> List.of("not decompiled");
			case GENERATOR_NONDETERMINISTIC -> List.of("nondeterministic");
			case RUNNER_DIED -> List.of("runner died");
		};
	}

	static String normalize(String text) {
		return text
			.replaceAll("\"(?:[^\"\\\\]|\\\\.)*\"", "S")
			// javac qualifies types in some messages, depending on how it's invoked
			.replaceAll("\\b(?:[a-z]\\w*\\.)+([A-Z])", "$1")
			.replaceAll("\\b" + Harness.CLASS_PREFIX + "\\w+\\.(?=[A-Z])", "")
			.replace("<nulltype>", "<null>")
			.replaceAll("\\b(?:vvv|var)\\d+(?:x+|_\\d+)?\\b", "V")
			.replaceAll("\\b(field|method|Record|part)\\d+\\b", "$1N")
			.replaceAll("\\b" + Harness.CLASS_PREFIX + "\\w+", "C")
			.replaceAll("-?\\b\\d+(?:\\.\\d+)?(?:E-?\\d+)?[LlFfDd]?\\b", "N")
			.trim();
	}

	private static List<String> compileErrors(String prefix, String output) {
		Set<String> out = new LinkedHashSet<>();
		List<String> lines = output.lines().toList();
		for (int i = 0; i < lines.size(); i++) {
			Matcher matcher = COMPILE_ERROR.matcher(lines.get(i));
			if (matcher.find()) {
				String message = normalize(matcher.group(1));
				if (message.equals("cannot find symbol")) {
					// which kind of symbol tells bugs apart: an undeclared variable or a method of the wrong type
					message += ": " + symbol(lines, i + 1);
				}
				out.add(prefix + ": " + message);
			}
		}
		return out.isEmpty() ? List.of(prefix + ": unknown") : List.copyOf(out);
	}

	private static String symbol(List<String> lines, int from) {
		for (int i = from; i < lines.size() && !COMPILE_ERROR.matcher(lines.get(i)).find(); i++) {
			Matcher matcher = SYMBOL.matcher(lines.get(i));
			if (matcher.find()) {
				return matcher.group(1) + " " + normalize(matcher.group(2));
			}
		}
		return "unknown";
	}

	/**
	 * The exception and the frame it was thrown from, e.g. {@code AssertionError at Code$State.join}.
	 */
	private static String exception(String text) {
		String exception = null;
		for (String line : text.lines().map(String::trim).toList()) {
			if (exception == null) {
				Matcher matcher = EXCEPTION.matcher(line);
				if (matcher.find()) {
					exception = matcher.group(1) + (matcher.group(2) == null ? "" : ": " + normalize(matcher.group(2)));
				}
			} else {
				Matcher frame = FRAME.matcher(line);
				// skip assertion helpers and the JDK, they say nothing about where it went wrong
				if (frame.find() && !frame.group(1).startsWith("Assert.") && !line.contains("java.base/")) {
					return exception + " at " + frame.group(1);
				}
			}
		}
		return exception == null ? "unknown" : exception;
	}

	private static String firstMatching(String text, String... markers) {
		for (String marker : markers) {
			for (String line : text.lines().toList()) {
				int at = line.indexOf(marker);
				if (at >= 0) {
					return normalize(line.substring(at));
				}
			}
		}
		return "unknown";
	}

	private static List<String> mismatch(String prefix, String detail) {
		List<String> out = new ArrayList<>();
		for (String line : detail.lines().toList()) {
			if (line.startsWith("outcome: ")) {
				// a verify error names a bytecode offset, which changes with every edit while reducing
				out.add(prefix + ": outcome " + line.substring("outcome: ".length()).replaceAll("\\b\\d+\\b", "N"));
			} else if (line.startsWith("trace: ")) {
				out.add(prefix + ": trace");
			} else if (line.startsWith("fields: ")) {
				out.add(prefix + ": fields");
			} else if (line.startsWith("output differs")) {
				out.add(prefix + ": output");
			}
		}
		return out.isEmpty() ? List.of(prefix + ": unknown") : out;
	}
}
