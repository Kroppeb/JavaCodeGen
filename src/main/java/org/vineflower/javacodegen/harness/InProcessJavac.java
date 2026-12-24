package org.vineflower.javacodegen.harness;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.Trees;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * javac of the running JDK, for the many small compiles of the reducer.
 */
final class InProcessJavac {
	private static final JavaCompiler COMPILER = ToolProvider.getSystemJavaCompiler();

	private InProcessJavac() {
	}

	/**
	 * @param errors javac's output in the same format as the command line, empty when it compiled, or
	 *                the stack trace when it crashed
	 * @param crashed javac threw instead of reporting errors
	 */
	record Result(String errors, boolean crashed) {
		boolean success() {
			return this.errors.isEmpty() && !this.crashed;
		}
	}

	static Result compile(String className, String source, int release, Path outputDir) {
		return compile(Map.of(className, source), release, outputDir);
	}

	/**
	 * @param sources the source of each top-level class, by class name
	 */
	static Result compile(Map<String, String> sources, int release, Path outputDir) {
		DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
		List<String> options = List.of("--release", Integer.toString(release), "-g", "-nowarn", "-proc:none", "-d", outputDir.toString());
		StringWriter output = new StringWriter();
		boolean success;
		try {
			success = COMPILER.getTask(output, null, diagnostics, options, null,
				sources.entrySet().stream().map(e -> source(e.getKey(), e.getValue())).toList()).call();
		} catch (RuntimeException | AssertionError e) {
			// the stack trace, for the crash signature
			StringWriter trace = new StringWriter();
			e.printStackTrace(new PrintWriter(trace));
			return new Result(trace.toString(), true);
		}
		boolean reportedErrors = diagnostics.getDiagnostics().stream().anyMatch(d -> d.getKind() == Diagnostic.Kind.ERROR);
		if (!success && !reportedErrors) {
			// javac catches its own crashes, and only prints the stack trace
			return new Result(output.toString(), true);
		}
		StringBuilder errors = new StringBuilder();
		for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
			if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
				String file = diagnostic.getSource() == null ? "<none>" : Path.of(diagnostic.getSource().toUri().getPath()).getFileName().toString();
				// the command line format, which Signatures understands
				errors.append(file).append(':').append(diagnostic.getLineNumber()).append(": error: ")
					.append(diagnostic.getMessage(null)).append('\n');
			}
		}
		return new Result(errors.toString(), false);
	}

	/**
	 * Parses and attributes, so the tree has types; null if the source doesn't compile.
	 */
	static Parsed analyze(String className, String source, int release) {
		DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
		JavacTask task = (JavacTask) COMPILER.getTask(null, null, diagnostics,
			List.of("--release", Integer.toString(release), "-proc:none"), null, List.of(source(className, source)));
		try {
			CompilationUnitTree unit = task.parse().iterator().next();
			task.analyze();
			boolean failed = diagnostics.getDiagnostics().stream().anyMatch(d -> d.getKind() == Diagnostic.Kind.ERROR);
			return failed ? null : new Parsed(unit, Trees.instance(task));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		} catch (RuntimeException | AssertionError e) {
			return null;
		}
	}

	record Parsed(CompilationUnitTree unit, Trees trees) {
	}

	private static JavaFileObject source(String className, String source) {
		return new SimpleJavaFileObject(URI.create("string:///" + className + ".java"), JavaFileObject.Kind.SOURCE) {
			@Override
			public CharSequence getCharContent(boolean ignoreEncodingErrors) {
				return source;
			}
		};
	}
}
