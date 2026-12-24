package org.vineflower.javacodegen;

import com.sun.source.util.JavacTask;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Compiles generated sources with the JDK's own javac, independently of the generator.
 */
public final class InMemoryJavac {
	private static final JavaCompiler COMPILER = ToolProvider.getSystemJavaCompiler();

	private InMemoryJavac() {
	}

	public static JavaFileObject source(GeneratedClass generated) {
		return new SimpleJavaFileObject(URI.create("string:///" + generated.name() + ".java"), JavaFileObject.Kind.SOURCE) {
			@Override
			public CharSequence getCharContent(boolean ignoreEncodingErrors) {
				return generated.source();
			}
		};
	}

	/**
	 * @param outputDir where class files go, or null to only check
	 * @return the compile errors per class name
	 */
	public static Map<String, List<String>> compile(List<GeneratedClass> classes, int release, Path outputDir) {
		DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
		List<String> options = new ArrayList<>(List.of("--release", Integer.toString(release), "-g", "-nowarn", "-Xlint:none"));
		if (outputDir != null) {
			options.addAll(List.of("-d", outputDir.toString()));
		} else {
			options.add("-proc:none");
		}
		try (StandardJavaFileManager fileManager = COMPILER.getStandardFileManager(diagnostics, null, null)) {
			JavacTask task = (JavacTask) COMPILER.getTask(null, fileManager, diagnostics, options, null,
				classes.stream().map(InMemoryJavac::source).toList());
			if (outputDir != null) {
				if (!task.call() && diagnostics.getDiagnostics().stream().noneMatch(d -> d.getKind() == Diagnostic.Kind.ERROR)) {
					return Map.of("<javac>", List.of("failed without reporting an error, probably a crash"));
				}
			} else {
				task.analyze();
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}

		Map<String, List<String>> errors = new TreeMap<>();
		for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
			if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
				String name = diagnostic.getSource() == null ? "<none>" : Path.of(diagnostic.getSource().toUri().getPath()).getFileName().toString();
				errors.computeIfAbsent(name, k -> new ArrayList<>())
					.add(diagnostic.getLineNumber() + ": " + diagnostic.getMessage(null));
			}
		}
		return errors;
	}
}
