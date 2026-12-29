package org.vineflower.javacodegen.harness;

import org.eclipse.jdt.core.compiler.batch.BatchCompiler;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Eclipse compiler, in process, as an alternative to javac for the generated classes: its bytecode
 * has other shapes for Vineflower to decompile. Either the bundled ecj or one from a jar or classes directory.
 */
final class Ecj {
	static final String TIMED_OUT = "ecj timed out";
	private static final Pattern INTERNAL_ERROR = Pattern.compile("Internal compiler error: (\\S+?(?:: .*?)?)(?: at (\\S+\\(.*?\\)))?$", Pattern.MULTILINE);

	static {
		// otherwise an internal error is wrapped in a RuntimeException that only says which file it was
		System.setProperty("jdt.compiler.useSingleThread", "true");
	}

	private final Method compile;
	private final long timeoutSeconds;

	/**
	 * @param jar ecj to load instead of the bundled one: a jar, or a directory of its classes
	 * @param timeoutSeconds limit of each {@link #compileTogether}
	 */
	Ecj(Optional<Path> jar, long timeoutSeconds) {
		this.timeoutSeconds = timeoutSeconds;
		try {
			Class<?> batchCompiler = jar.isEmpty() ? BatchCompiler.class : load(jar.get(), BatchCompiler.class.getName());
			this.compile = batchCompiler.getMethod("compile", String[].class, PrintWriter.class, PrintWriter.class,
				batchCompiler.getClassLoader().loadClass("org.eclipse.jdt.core.compiler.CompilationProgress"));
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Can't load ecj" + jar.map(j -> " from " + j).orElse(""), e);
		}
	}

	private static Class<?> load(Path jar, String className) throws ClassNotFoundException {
		// URLClassLoader takes a missing jar without complaint and only fails on the first class
		if (!Files.exists(jar)) {
			throw new IllegalArgumentException("No ecj jar or classes directory at " + jar);
		}
		try {
			// the platform loader as parent, so the bundled ecj can't shadow the jar's classes
			return new URLClassLoader(new URL[]{jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader()).loadClass(className);
		} catch (MalformedURLException e) {
			throw new IllegalArgumentException(e);
		}
	}

	/**
	 * Compiles every file on its own, because a crash stops ecj from compiling the files after it.
	 *
	 * @return the failure of each source that doesn't compile
	 */
	Map<Path, Javac.Failure> compile(List<Path> sources, int release, List<String> extraArgs, Path outputDir) {
		Files2.recreateDirectory(outputDir);
		Map<Path, Javac.Failure> failed = new LinkedHashMap<>();
		for (Path source : sources) {
			InProcessJavac.Result result = this.compileTogether(List.of(source.toAbsolutePath().toString()), release, extraArgs, outputDir);
			if (!result.success()) {
				failed.put(source.toAbsolutePath(), new Javac.Failure(result.crashed(), result.errors()));
			}
		}
		return failed;
	}

	/**
	 * @param files the source files to compile together
	 */
	InProcessJavac.Result compileTogether(List<String> files, int release, List<String> extraArgs, Path outputDir) {
		FutureTask<InProcessJavac.Result> task = new FutureTask<>(() -> this.run(files, release, extraArgs, outputDir));
		// a thread can't be stopped, so one that hangs keeps running until JavaCodeGen itself is done
		Thread.ofPlatform().daemon().name("ecj").start(task);
		try {
			return task.get(this.timeoutSeconds, TimeUnit.SECONDS);
		} catch (TimeoutException e) {
			return new InProcessJavac.Result(TIMED_OUT, true);
		} catch (ExecutionException e) {
			throw new IllegalStateException(e.getCause());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}

	private InProcessJavac.Result run(List<String> files, int release, List<String> extraArgs, Path outputDir) {
		List<String> args = new ArrayList<>(List.of(
			"--release", Integer.toString(release), "-g", "-nowarn",
			// errors as file:line: error: message, like javac, which Signatures understands
			"-Xemacs", "-encoding", "UTF-8", "-d", outputDir.toString()));
		args.addAll(extraArgs);
		args.addAll(files);
		StringWriter out = new StringWriter();
		boolean success;
		try {
			success = (boolean) this.compile.invoke(null, args.toArray(String[]::new), new PrintWriter(out), new PrintWriter(out), null);
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		} catch (InvocationTargetException e) {
			// ecj reports its exceptions as internal errors, but lets its assertions through
			if (!(e.getCause() instanceof AssertionError assertion)) {
				throw new IllegalStateException("ecj failed", e.getCause());
			}
			StringWriter trace = new StringWriter();
			assertion.printStackTrace(new PrintWriter(trace));
			return new InProcessJavac.Result(trace.toString(), true);
		}
		if (success) {
			return new InProcessJavac.Result("", false);
		}
		Matcher internal = INTERNAL_ERROR.matcher(out.toString());
		if (internal.find()) {
			// as a stack trace, so the crash signature is the exception and where it was thrown
			return new InProcessJavac.Result(internal.group(1) + (internal.group(2) == null ? "" : "\n\tat " + internal.group(2)) + "\n", true);
		}
		return new InProcessJavac.Result(out.toString(), false);
	}
}
