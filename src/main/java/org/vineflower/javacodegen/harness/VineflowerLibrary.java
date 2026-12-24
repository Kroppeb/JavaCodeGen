package org.vineflower.javacodegen.harness;

import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs Vineflower in this JVM, which is much faster than a process per decompile.
 */
final class VineflowerLibrary {
	private final Method main;
	private final List<String> args;

	VineflowerLibrary(Path jar, List<String> args) {
		// URLClassLoader takes a missing jar without complaint and only fails on the first class
		if (!Files.isRegularFile(jar)) {
			throw new IllegalArgumentException("No Vineflower jar at " + jar);
		}
		try {
			URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
			this.main = loader.loadClass("org.jetbrains.java.decompiler.main.decompiler.ConsoleDecompiler").getMethod("main", String[].class);
		} catch (MalformedURLException | ReflectiveOperationException e) {
			throw new IllegalStateException("Can't load Vineflower from " + jar, e);
		}
		this.args = args;
	}

	void decompile(Path classes, Path output) {
		this.decompile(classes, output, this.args);
	}

	/**
	 * @param options passed before the input and output paths, instead of the configured ones
	 */
	void decompile(Path classes, Path output, List<String> options) {
		List<String> args = new ArrayList<>(options);
		args.add(classes.toString());
		args.add(output.toString());
		PrintStream out = System.out;
		// Vineflower logs every class to stdout
		System.setOut(new PrintStream(OutputStream.nullOutputStream()));
		try {
			this.main.invoke(null, (Object) args.toArray(String[]::new));
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		} catch (InvocationTargetException e) {
			throw new IllegalStateException("Vineflower failed", e.getCause());
		} finally {
			System.setOut(out);
		}
	}
}
