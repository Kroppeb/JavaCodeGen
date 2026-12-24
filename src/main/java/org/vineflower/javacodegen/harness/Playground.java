package org.vineflower.javacodegen.harness;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.vineflower.javacodegen.config.ConfigLoader;
import org.vineflower.javacodegen.config.HarnessConfig;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.spi.ToolProvider;
import java.util.stream.Stream;

/**
 * A local web page to type Java and see what a compile, decompile and recompile round makes of it.
 * <p>
 * Usage: {@code ./gradlew playground --args="<config> [port]"}; the config gives the Vineflower jar,
 * its arguments, the known issues and the Java version.
 */
public final class Playground {
	private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);
	private static final Pattern PUBLIC_TYPE = Pattern.compile("^\\s*public\\s+(?:(?:final|abstract|sealed|non-sealed|strictfp)\\s+)*(?:class|interface|enum|record|@interface)\\s+(\\w+)", Pattern.MULTILINE);
	private static final Pattern ANY_TYPE = Pattern.compile("^\\s*(?:(?:final|abstract|sealed|non-sealed|strictfp)\\s+)*(?:class|interface|enum|record|@interface)\\s+(\\w+)", Pattern.MULTILINE);

	private final VineflowerLibrary vineflower;
	private final List<String> defaultArgs;
	private final int defaultRelease;
	private final List<KnownIssue> knownIssues;
	private final ObjectMapper json = new ObjectMapper();

	private Playground(ConfigLoader.Config config) {
		Path jar = config.harness().vineflowerJar().orElseThrow(() -> new IllegalArgumentException("the config has no harness.vineflowerJar"));
		this.vineflower = new VineflowerLibrary(jar, config.harness().vineflowerArgs());
		this.defaultArgs = config.harness().vineflowerArgs();
		this.defaultRelease = config.generator().javaVersion();
		// the page compiles with javac
		this.knownIssues = config.harness().knownIssues().map(dir -> KnownIssue.loadAll(dir, HarnessConfig.Compiler.JAVAC)).orElse(List.of());
	}

	public static void main(String[] args) throws IOException {
		if (args.length < 1) {
			System.err.println("Usage: playground <config> [port]");
			System.exit(2);
		}
		Playground playground = new Playground(ConfigLoader.load(Path.of(args[0])));
		int port = args.length > 1 ? Integer.parseInt(args[1]) : 8080;
		// only this machine: the page compiles and decompiles whatever it's sent
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
		server.createContext("/", playground::page);
		server.createContext("/run", playground::run);
		server.createContext("/reduce", playground::reduce);
		server.start();
		System.out.println("Playground at http://localhost:" + port + "/");
	}

	private void page(HttpExchange exchange) throws IOException {
		if (!exchange.getRequestURI().getPath().equals("/")) {
			send(exchange, 404, "text/plain", "not found".getBytes(StandardCharsets.UTF_8));
			return;
		}
		Map<String, Object> defaults = new LinkedHashMap<>();
		defaults.put("release", this.defaultRelease);
		defaults.put("vineflowerArgs", String.join(" ", this.defaultArgs));
		String page;
		try (InputStream in = Playground.class.getResourceAsStream("playground.html")) {
			page = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		page = page.replace("/*DEFAULTS*/null", this.json.writeValueAsString(defaults));
		send(exchange, 200, "text/html; charset=utf-8", page.getBytes(StandardCharsets.UTF_8));
	}

	record Request(String source, int release, String vineflowerArgs) {
	}

	private void run(HttpExchange exchange) throws IOException {
		if (!exchange.getRequestMethod().equals("POST")) {
			send(exchange, 405, "text/plain", "POST only".getBytes(StandardCharsets.UTF_8));
			return;
		}
		Request request = this.json.readValue(exchange.getRequestBody(), Request.class);
		Map<String, Object> result;
		// Vineflower swaps System.out while it runs, so one round at a time
		synchronized (this) {
			result = this.round(request.source(), request.release(), request.vineflowerArgs());
		}
		send(exchange, 200, "application/json", this.json.writeValueAsBytes(result));
	}

	record ReduceRequest(String source, int release, String vineflowerArgs, String signature) {
	}

	/**
	 * Streams a line of JSON per step of the reducer, then one with the reduced source or an error.
	 */
	private void reduce(HttpExchange exchange) throws IOException {
		if (!exchange.getRequestMethod().equals("POST")) {
			send(exchange, 405, "text/plain", "POST only".getBytes(StandardCharsets.UTF_8));
			return;
		}
		ReduceRequest request = this.json.readValue(exchange.getRequestBody(), ReduceRequest.class);
		exchange.getResponseHeaders().set("Content-Type", "application/x-ndjson");
		exchange.sendResponseHeaders(200, 0);
		try (OutputStream out = exchange.getResponseBody()) {
			Predicate<String> stillFails = candidate -> {
				// an empty line per candidate notices a closed page within one round
				this.line(out, null);
				return this.signatures(candidate, request).contains(request.signature());
			};
			Map<String, Object> result = new LinkedHashMap<>();
			if (!stillFails.test(request.source())) {
				result.put("error", "The source doesn't show " + request.signature() + " anymore");
			} else {
				String reduced = Reducer.reduce(className(request.source()), request.source(), request.release(), null, stillFails,
					step -> this.line(out, Map.of("step", step)));
				// deleted statements leave their indentation behind
				String withoutBlankLines = reduced.replaceAll("\n[ \t]*(?=\n)", "");
				result.put("source", !withoutBlankLines.equals(reduced) && stillFails.test(withoutBlankLines) ? withoutBlankLines : reduced);
			}
			this.line(out, result);
		} catch (UncheckedIOException e) {
			// the page stopped the reduction or went away
		}
	}

	private List<String> signatures(String source, ReduceRequest request) {
		Map<String, Object> result;
		try {
			// one round at a time, but runs from the page can go in between
			synchronized (this) {
				result = this.round(source, request.release(), request.vineflowerArgs());
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		@SuppressWarnings("unchecked")
		List<String> signatures = (List<String>) result.getOrDefault("signatures", List.of());
		return signatures;
	}

	private void line(OutputStream out, Object value) {
		try {
			if (value != null) {
				out.write(this.json.writeValueAsBytes(value));
			}
			out.write('\n');
			out.flush();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private Map<String, Object> round(String source, int release, String vineflowerArgs) throws IOException {
		Map<String, Object> out = new LinkedHashMap<>();
		Path work = Files.createTempDirectory("jcg-playground");
		try {
			String className = className(source);
			Path classes = work.resolve("classes");
			long start = System.nanoTime();
			InProcessJavac.Result compiled = InProcessJavac.compile(className, source, release, classes);
			out.put("compileMillis", (System.nanoTime() - start) / 1_000_000);
			if (!compiled.success()) {
				out.put("compileErrors", compiled.crashed() ? "javac crashed" : compiled.errors());
				return out;
			}
			out.put("bytecode", javap(classes));

			Path decompiled = work.resolve("decompiled");
			Files.createDirectories(decompiled);
			List<String> args = vineflowerArgs == null || vineflowerArgs.isBlank()
				? List.of() : Arrays.asList(vineflowerArgs.trim().split("\\s+"));
			start = System.nanoTime();
			try {
				this.vineflower.decompile(classes, decompiled, args);
			} catch (IllegalStateException e) {
				out.put("decompileError", stackTrace(e));
				return out;
			}
			out.put("decompileMillis", (System.nanoTime() - start) / 1_000_000);
			Map<String, String> sources = sources(decompiled);
			out.put("decompiled", sources.size() == 1 ? sources.values().iterator().next() : joined(sources));

			List<String> signatures = new ArrayList<>();
			String all = String.join("\n", sources.values());
			if (all.contains(Harness.GAVE_UP_MARKER)) {
				signatures.addAll(Signatures.of(Report.Category.GAVE_UP, all));
			}
			start = System.nanoTime();
			InProcessJavac.Result recompiled = InProcessJavac.compile(sources, release, work.resolve("recompiled"));
			out.put("recompileMillis", (System.nanoTime() - start) / 1_000_000);
			if (recompiled.crashed()) {
				out.put("recompileErrors", "javac crashed");
			} else if (!recompiled.errors().isEmpty()) {
				out.put("recompileErrors", recompiled.errors());
				signatures.addAll(Signatures.of(Report.Category.RECOMPILE_ERROR, recompiled.errors()));
			}
			out.put("signatures", signatures);
			out.put("knownIssues", this.knownIssues.stream().filter(issue -> issue.matches(signatures)).map(KnownIssue::name).toList());
			return out;
		} finally {
			Files2.deleteRecursively(work);
		}
	}

	/**
	 * The name javac needs for the file: its public top-level type, or else its first one.
	 */
	static String className(String source) {
		Matcher type = PUBLIC_TYPE.matcher(source);
		if (!type.find()) {
			type = ANY_TYPE.matcher(source);
			if (!type.find()) {
				return "Main";
			}
		}
		Matcher pkg = PACKAGE.matcher(source);
		return pkg.find() ? pkg.group(1).replace('.', '/') + "/" + type.group(1) : type.group(1);
	}

	private static String javap(Path classes) throws IOException {
		ToolProvider javap = ToolProvider.findFirst("javap").orElseThrow();
		StringWriter out = new StringWriter();
		try (Stream<Path> files = Files.walk(classes)) {
			for (Path file : files.filter(f -> f.toString().endsWith(".class")).sorted().toList()) {
				javap.run(new PrintWriter(out), new PrintWriter(out), "-c", "-p", "-l", file.toString());
			}
		}
		return out.toString();
	}

	private static Map<String, String> sources(Path dir) throws IOException {
		Map<String, String> sources = new LinkedHashMap<>();
		try (Stream<Path> files = Files.walk(dir)) {
			for (Path file : files.filter(f -> f.toString().endsWith(".java")).sorted().toList()) {
				String name = dir.relativize(file).toString().replace('\\', '/');
				sources.put(name.substring(0, name.length() - ".java".length()), Files.readString(file));
			}
		}
		return sources;
	}

	private static String joined(Map<String, String> sources) {
		StringBuilder out = new StringBuilder();
		sources.forEach((name, source) -> out.append("// ==== ").append(name).append(".java\n").append(source).append('\n'));
		return out.toString();
	}

	private static String stackTrace(Throwable e) {
		StringWriter out = new StringWriter();
		(e.getCause() != null ? e.getCause() : e).printStackTrace(new PrintWriter(out));
		return out.toString();
	}

	private static void send(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
		exchange.getResponseHeaders().set("Content-Type", type);
		exchange.sendResponseHeaders(status, body.length);
		try (var out = exchange.getResponseBody()) {
			out.write(body);
		}
	}
}
