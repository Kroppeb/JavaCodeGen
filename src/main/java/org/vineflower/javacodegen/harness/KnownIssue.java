package org.vineflower.javacodegen.harness;

import com.fasterxml.jackson.databind.JsonNode;
import org.vineflower.javacodegen.config.Adjustments;
import org.vineflower.javacodegen.config.ConfigLoader;
import org.vineflower.javacodegen.config.GeneratorConfig;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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
 */
public record KnownIssue(String name, String title, List<Pattern> signatures, Adjustments disable) {
	public static final String FILE = "issue.toml";

	public static List<KnownIssue> loadAll(Path dir) {
		List<KnownIssue> out = new ArrayList<>();
		try (Stream<Path> folders = Files.list(dir)) {
			for (Path folder : folders.sorted().toList()) {
				Path file = folder.resolve(FILE);
				if (Files.isRegularFile(file)) {
					out.add(parse(folder.getFileName().toString(), Files.readString(file)));
				}
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return out;
	}

	static KnownIssue parse(String name, String toml) {
		JsonNode root = ConfigLoader.readToml(toml);
		ConfigLoader.checkKeys(root, name, Set.of("title", "signatures", "disable"));
		ConfigLoader.checkKeys(root.path("disable"), name + ".disable", Set.of("weights", "rules", "limits"));
		List<Pattern> signatures = new ArrayList<>();
		for (JsonNode signature : root.path("signatures")) {
			signatures.add(Pattern.compile(signature.asText()));
		}
		return new KnownIssue(name, root.path("title").asText(name), signatures, ConfigLoader.parseAdjustments(root.path("disable")));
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
