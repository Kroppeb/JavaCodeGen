package org.vineflower.javacodegen.harness;

import org.vineflower.javacodegen.GeneratedClass;
import org.vineflower.javacodegen.agent.Fuel;
import org.vineflower.javacodegen.agent.FuelExhausted;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/**
 * Runs the original and the recompiled version of each class and compares what they do.
 * Needs the fuel agent: {@code -javaagent:agent.jar=<class prefix>}, and should run with
 * {@code -XX:-ShowCodeDetailsInExceptionMessages}, as those messages mention local variable names.
 * <p>
 * Arguments: original classes dir, recompiled classes dir, fuel, seconds per run, results file, class names...
 * Each result is written as soon as it is known, so a crash or timeout loses only the current class.
 */
public final class Runner {
	/**
	 * Seed of the {@code Random} passed to the generated method.
	 */
	public static final long INPUT_SEED = 42;
	private static final int KEPT_OUTPUT = 64 * 1024;

	private Runner() {
	}

	public enum Verdict {
		MATCH,
		/**
		 * Output, outcome, trace or final field values differ.
		 */
		MISMATCH,
		/**
		 * The recompiled class ran out of fuel where the original didn't.
		 */
		HANG,
		/**
		 * The original itself runs out of fuel, so there's nothing to compare.
		 */
		SKIPPED,
		/**
		 * Two runs of the original differ: a generator bug.
		 */
		NONDETERMINISTIC,
		/**
		 * The original couldn't be loaded or run at all.
		 */
		ERROR,
	}

	public record Result(String className, Verdict verdict, String detail) {
		String toLine() {
			return this.className + "\t" + this.verdict + "\t" + this.detail.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t");
		}

		static Result fromLine(String line) {
			String[] parts = line.split("\t", 3);
			String detail = parts[2].replace("\\t", "\t").replace("\\n", "\n").replace("\\\\", "\\");
			return new Result(parts[0], Verdict.valueOf(parts[1]), detail);
		}
	}

	/**
	 * @param outcome  "return", the class of the thrown exception, out of fuel, too slow, or a load failure
	 * @param output   the start of what was printed
	 * @param digest   hash of everything that was printed
	 * @param fields   the values of the fields afterwards
	 */
	record Run(String outcome, long fuelUsed, String output, String digest, List<String> trace, List<String> fields) {
		boolean sameBehavior(Run other) {
			return this.outcome.equals(other.outcome) && this.digest.equals(other.digest) && this.trace.equals(other.trace)
				&& this.fields.equals(other.fields);
		}
	}

	/**
	 * @param results   where the runner writes its results
	 * @param completed the result of every class that finished; those missing were running or
	 *                  waiting when the process died or timed out
	 */
	record Launch(ProcessOutput process, Map<String, Result> completed) {
	}

	/**
	 * Runs {@link #main} in a new JVM with the fuel agent attached.
	 */
	static Launch launch(Path agentJar, String classPrefix, Path originalDir, Path recompiledDir, long fuel, long runSeconds, Path results, List<String> names, long timeoutSeconds) {
		List<String> command = new ArrayList<>(List.of(
			Path.of(System.getProperty("java.home"), "bin", "java").toString(),
			"-XX:-ShowCodeDetailsInExceptionMessages",
			"-javaagent:" + agentJar.toAbsolutePath() + "=" + classPrefix,
			"-cp", System.getProperty("java.class.path"),
			Runner.class.getName(),
			originalDir.toAbsolutePath().toString(),
			recompiledDir.toAbsolutePath().toString(),
			Long.toString(fuel),
			Long.toString(runSeconds),
			results.toAbsolutePath().toString()));
		command.addAll(names);
		ProcessOutput process = ProcessOutput.run(command, timeoutSeconds);

		Map<String, Result> completed = new LinkedHashMap<>();
		try {
			if (Files.exists(results)) {
				for (String line : Files.readAllLines(results)) {
					Result result = Result.fromLine(line);
					completed.put(result.className(), result);
				}
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return new Launch(process, completed);
	}

	public static void main(String[] args) throws IOException {
		Path original = Path.of(args[0]);
		Path recompiled = Path.of(args[1]);
		long fuel = Long.parseLong(args[2]);
		long runSeconds = Long.parseLong(args[3]);
		Path results = Path.of(args[4]);
		Files.writeString(results, "");
		for (String name : Arrays.asList(args).subList(5, args.length)) {
			Result result = compare(original, recompiled, name, fuel, runSeconds);
			Files.writeString(results, result.toLine() + "\n", StandardOpenOption.APPEND);
		}
	}

	public static Result compare(Path originalDir, Path recompiledDir, String name, long fuel, long runSeconds) {
		Run first = run(originalDir, name, fuel, runSeconds);
		if (first.outcome.startsWith(LOAD_FAILURE)) {
			return new Result(name, Verdict.ERROR, "original: " + first.outcome);
		}
		Run second = run(originalDir, name, fuel, runSeconds);
		if (first.outcome.equals(TOO_SLOW) || second.outcome.equals(TOO_SLOW)) {
			// where the deadline hits depends on the machine, so slow runs can't be compared
			return new Result(name, Verdict.SKIPPED, "original: " + TOO_SLOW);
		}
		if (!first.sameBehavior(second)) {
			return new Result(name, Verdict.NONDETERMINISTIC, describe(first, second));
		}
		if (first.outcome.equals(FUEL) || first.outcome.equals(TOO_SLOW)) {
			return new Result(name, Verdict.SKIPPED, "original: " + first.outcome);
		}

		// the recompiled code may legitimately take a different number of steps, just not unboundedly more
		Run recompiled = run(recompiledDir, name, 10 * first.fuelUsed + 10_000, runSeconds);
		if (recompiled.outcome.equals(FUEL) || recompiled.outcome.equals(TOO_SLOW)) {
			return new Result(name, Verdict.HANG, "original finished in " + first.fuelUsed + " steps\n" + describe(first, recompiled));
		}
		if (!first.sameBehavior(recompiled)) {
			return new Result(name, Verdict.MISMATCH, describe(first, recompiled));
		}
		return new Result(name, Verdict.MATCH, "");
	}

	private static final String LOAD_FAILURE = "load failure: ";
	private static final String STATIC_INITIALIZER = "in a static initializer: ";
	private static final String FUEL = "out of fuel";
	private static final String TOO_SLOW = "too slow";

	static Run run(Path dir, String name, long budget, long runSeconds) {
		CappedOutput captured = new CappedOutput();
		PrintStream realOut = System.out;
		String outcome;
		List<String> fields = List.of();
		try (URLClassLoader loader = new URLClassLoader(new URL[]{dir.toUri().toURL()}, Runner.class.getClassLoader());
			 PrintStream capture = new PrintStream(captured, true, StandardCharsets.UTF_8)) {
			loader.setDefaultAssertionStatus(true);
			Class<?> type = loader.loadClass(name);
			Fuel.reset(budget, System.nanoTime() + runSeconds * 1_000_000_000L);
			System.setOut(capture);
			Object instance = null;
			try {
				instance = type.getDeclaredConstructor().newInstance();
				type.getMethod(GeneratedClass.METHOD_NAME, Random.class).invoke(instance, new Random(INPUT_SEED));
				outcome = "return";
			} catch (InvocationTargetException e) {
				outcome = describe(e.getCause());
			} catch (ExceptionInInitializerError e) {
				outcome = STATIC_INITIALIZER + e.getCause().getClass().getName();
			} catch (AssertionError e) {
				// only an Exception thrown by a static initializer gets wrapped
				outcome = STATIC_INITIALIZER + describe(e);
			} catch (FuelExhausted e) {
				// likewise
				outcome = FUEL;
			} finally {
				System.setOut(realOut);
			}
			if (Fuel.exhausted()) {
				// a finally or catch (Throwable) block may have swallowed the error, but the run didn't finish on its own
				outcome = Fuel.tooSlow() ? TOO_SLOW : FUEL;
			} else if (!outcome.startsWith(STATIC_INITIALIZER)) {
				// a static field that wasn't used yet initializes its class, which runs code
				System.setOut(capture);
				try {
					fields = FieldValues.of(type, instance);
				} catch (FuelExhausted e) {
					outcome = FUEL;
				} finally {
					System.setOut(realOut);
				}
			}
		} catch (ReflectiveOperationException | LinkageError e) {
			// verification errors end up here too, as linking happens on first use
			outcome = LOAD_FAILURE + e;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return new Run(outcome, Fuel.used(), captured.kept(), captured.digest(), Fuel.trace(), fields);
	}

	private static String describe(Throwable thrown) {
		String name = thrown.getClass().getName();
		return thrown instanceof AssertionError ? name + ": " + thrown.getMessage() : name;
	}

	private static String describe(Run expected, Run actual) {
		StringBuilder out = new StringBuilder();
		if (!expected.outcome.equals(actual.outcome)) {
			out.append("outcome: ").append(expected.outcome).append(" -> ").append(actual.outcome).append('\n');
		}
		if (!expected.trace.equals(actual.trace)) {
			out.append("trace: ").append(expected.trace).append(" -> ").append(actual.trace).append('\n');
		}
		if (!expected.fields.equals(actual.fields)) {
			out.append("fields: ").append(expected.fields).append(" -> ").append(actual.fields).append('\n');
		}
		if (!expected.digest.equals(actual.digest)) {
			List<String> a = expected.output.lines().toList();
			List<String> b = actual.output.lines().toList();
			int line = 0;
			while (line < a.size() && line < b.size() && a.get(line).equals(b.get(line))) {
				line++;
			}
			out.append("output differs at line ").append(line + 1).append(": ")
				.append(line < a.size() ? a.get(line) : "<end>").append(" -> ")
				.append(line < b.size() ? b.get(line) : "<end>").append('\n');
		}
		return out.toString();
	}

	/**
	 * Keeps the start of the output for reports, and a hash of all of it for comparing.
	 */
	private static final class CappedOutput extends OutputStream {
		private final MessageDigest digest;
		private final byte[] kept = new byte[KEPT_OUTPUT];
		private int size;

		CappedOutput() {
			try {
				this.digest = MessageDigest.getInstance("SHA-256");
			} catch (NoSuchAlgorithmException e) {
				throw new IllegalStateException(e);
			}
		}

		@Override
		public void write(int b) {
			this.write(new byte[]{(byte) b}, 0, 1);
		}

		@Override
		public void write(byte[] b, int off, int len) {
			Objects.checkFromIndexSize(off, len, b.length);
			this.digest.update(b, off, len);
			int keep = Math.min(len, KEPT_OUTPUT - this.size);
			System.arraycopy(b, off, this.kept, this.size, keep);
			this.size += keep;
		}

		String kept() {
			return new String(this.kept, 0, this.size, StandardCharsets.UTF_8);
		}

		String digest() {
			return HexFormat.of().formatHex(this.digest.digest());
		}
	}
}
