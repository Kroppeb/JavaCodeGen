package org.vineflower.javacodegen.harness;

import com.fasterxml.jackson.databind.JsonNode;
import org.vineflower.javacodegen.config.Adjustments;
import org.vineflower.javacodegen.config.ConfigLoader;
import org.vineflower.javacodegen.config.GeneratorConfig;
import org.vineflower.javacodegen.config.HarnessConfig;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A bug that already has a report: {@code <dir>/<name>/issue.toml}.
 *
 * @param signatures patterns, found anywhere in a finding's signature; none for a limitation that
 *                   fails in too many ways to recognize, which is then only disabled
 * @param disable    the config that should stop generating it; a finding that still matches leaked past it.
 *                   Empty when there's no precise way to avoid it: matches are then expected.
 * @param compiler   the compiler of the generated classes it shows up with; empty for any
 */
public record KnownIssue(String name, String title, List<Pattern> signatures, Adjustments disable, Optional<HarnessConfig.Compiler> compiler) {
	public static final String FILE = "issue.toml";

	/**
	 * The known issues that apply to runs with this compiler.
	 */
	public static List<KnownIssue> loadAll(Path dir, HarnessConfig.Compiler compiler) {
		List<KnownIssue> out = new ArrayList<>();
		try (Stream<Path> folders = Files.list(dir)) {
			for (Path folder : folders.sorted().toList()) {
				Path file = folder.resolve(FILE);
				if (Files.isRegularFile(file)) {
					KnownIssue issue = parse(folder.getFileName().toString(), Files.readString(file));
					if (issue.compiler.isEmpty() || issue.compiler.get() == compiler) {
						out.add(issue);
					}
				}
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return out;
	}

	static KnownIssue parse(String name, String toml) {
		JsonNode root = ConfigLoader.readToml(toml);
		ConfigLoader.checkKeys(root, name, Set.of("title", "compiler", "signatures", "disable"));
		ConfigLoader.checkKeys(root.path("disable"), name + ".disable", Set.of("weights", "rules", "limits"));
		List<Pattern> signatures = new ArrayList<>();
		for (JsonNode signature : root.path("signatures")) {
			signatures.add(Pattern.compile(signature.asText()));
		}
		Optional<HarnessConfig.Compiler> compiler = root.has("compiler") ? Optional.of(ConfigLoader.compiler(root.get("compiler").asText())) : Optional.empty();
		return new KnownIssue(name, root.path("title").asText(name), signatures, ConfigLoader.parseAdjustments(root.path("disable")), compiler);
	}

	public static GeneratorConfig disableAll(GeneratorConfig config, List<KnownIssue> issues) {
		for (KnownIssue issue : issues) {
			config = issue.disable.applyTo(config);
		}
		return config;
	}

	boolean isDisabled() {
		return !this.disable.weights().isEmpty() || !this.disable.rules().isEmpty() || !this.disable.limits().isEmpty();
	}

	boolean matches(List<String> findingSignatures) {
		return findingSignatures.stream().anyMatch(s -> this.signatures.stream().anyMatch(p -> p.matcher(s).find()));
	}
}
