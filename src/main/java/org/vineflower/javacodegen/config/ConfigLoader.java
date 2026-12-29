package org.vineflower.javacodegen.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.toml.TomlMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/**
 * Reads the TOML config. Unknown keys are errors, so typos don't silently fall back to defaults.
 */
public final class ConfigLoader {
	private ConfigLoader() {
	}

	public record Config(GeneratorConfig generator, HarnessConfig harness) {
	}

	public static Config load(Path path) {
		try {
			return parse(Files.readString(path), path.toAbsolutePath().getParent());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * @param baseDir relative paths in the config resolve against this
	 */
	public static Config parse(String toml, Path baseDir) {
		JsonNode root = readToml(toml);
		checkKeys(root, "", Set.of("generator", "weights", "rules", "limits", "swarm", "harness"));

		return new Config(parseGenerator(root), parseHarness(root.path("harness"), baseDir));
	}

	private static GeneratorConfig parseGenerator(JsonNode root) {
		JsonNode generator = root.path("generator");
		checkKeys(generator, "generator", Set.of("size", "java", "labels", "infiniteLoops"));

		Adjustments adjustments = parseAdjustments(root);

		int javaVersion = generator.path("java").asInt(GeneratorConfig.DEFAULT_JAVA_VERSION);
		if (javaVersion < 8) {
			throw new IllegalArgumentException("javac supports --release 8 and up, not " + javaVersion);
		}
		return new GeneratorConfig(
			generator.path("size").asDouble(GeneratorConfig.DEFAULT_SIZE),
			javaVersion,
			generator.path("labels").asBoolean(false),
			generator.path("infiniteLoops").asBoolean(true),
			adjustments.weights(),
			adjustments.rules(),
			adjustments.limits(),
			parseSwarm(root.path("swarm")));
	}

	/**
	 * The {@code [weights]}, {@code [rules]} and {@code [limits]} tables of {@code root}.
	 */
	public static Adjustments parseAdjustments(JsonNode root) {
		Map<Feature, Double> weights = new EnumMap<>(Feature.class);
		flatten(root.path("weights")).forEach((key, value) -> {
			double weight = requireNumber(value, "weights." + key);
			if (weight < 0) {
				throw new IllegalArgumentException("Weight must not be negative: " + key);
			}
			weights.put(Feature.byKey(key), weight);
		});

		List<Rule> rules = new ArrayList<>();
		JsonNode rulesNode = root.path("rules");
		for (Iterator<Map.Entry<String, JsonNode>> it = rulesNode.fields(); it.hasNext(); ) {
			var entry = it.next();
			rules.add(Rule.parse(entry.getKey(), requireNumber(entry.getValue(), "rules." + entry.getKey())));
		}

		List<Limit> limits = new ArrayList<>();
		flatten(root.path("limits")).forEach((key, value) ->
			limits.add(Limit.parse(key, (int) requireNumber(value, "limits." + key))));

		return new Adjustments(weights, rules, limits);
	}

	public static JsonNode readToml(String toml) {
		try {
			return new TomlMapper().readTree(toml);
		} catch (IOException e) {
			throw new IllegalArgumentException("Invalid TOML: " + e.getMessage(), e);
		}
	}

	private static SwarmConfig parseSwarm(JsonNode swarm) {
		checkKeys(swarm, "swarm", Set.of("enabled", "disableProbability", "minMultiplier", "maxMultiplier", "keep"));
		Set<Feature> keep;
		if (swarm.has("keep")) {
			keep = EnumSet.noneOf(Feature.class);
			for (JsonNode key : swarm.get("keep")) {
				keep.add(Feature.byKey(key.asText()));
			}
		} else {
			keep = SwarmConfig.DEFAULT_KEEP;
		}
		return new SwarmConfig(
			swarm.path("enabled").asBoolean(false),
			swarm.path("disableProbability").asDouble(SwarmConfig.DEFAULT_DISABLE_PROBABILITY),
			swarm.path("minMultiplier").asDouble(SwarmConfig.DEFAULT_MIN_MULTIPLIER),
			swarm.path("maxMultiplier").asDouble(SwarmConfig.DEFAULT_MAX_MULTIPLIER),
			keep);
	}

	private static HarnessConfig parseHarness(JsonNode harness, Path baseDir) {
		checkKeys(harness, "harness", Set.of("count", "seed", "output", "javaHome", "javacSeconds", "compiler", "ecjJar", "ecjArgs", "ecjSeconds", "vineflowerJar", "vineflowerArgs", "decompileSeconds", "decompileRuns", "fuel", "runSeconds", "timeoutSeconds", "knownIssues", "validators"));
		List<String> vineflowerArgs = HarnessConfig.DEFAULT_VINEFLOWER_ARGS;
		if (harness.has("vineflowerArgs")) {
			vineflowerArgs = new ArrayList<>();
			for (JsonNode arg : harness.get("vineflowerArgs")) {
				vineflowerArgs.add(arg.asText());
			}
		}
		return new HarnessConfig(
			harness.path("count").asInt(HarnessConfig.DEFAULT_COUNT),
			harness.has("seed") ? OptionalLong.of(harness.get("seed").asLong()) : OptionalLong.empty(),
			harness.has("output") ? baseDir.resolve(harness.get("output").asText()) : HarnessConfig.DEFAULT_OUTPUT,
			harness.has("javaHome") ? baseDir.resolve(harness.get("javaHome").asText()) : HarnessConfig.runningJavaHome(),
			harness.path("javacSeconds").asLong(HarnessConfig.DEFAULT_JAVAC_SECONDS),
			harness.has("compiler") ? compiler(harness.get("compiler").asText()) : HarnessConfig.DEFAULT_COMPILER,
			harness.has("ecjJar") ? Optional.of(baseDir.resolve(harness.get("ecjJar").asText())) : Optional.empty(),
			harness.has("ecjArgs") ? texts(harness.get("ecjArgs")) : List.of(),
			harness.path("ecjSeconds").asLong(HarnessConfig.DEFAULT_ECJ_SECONDS),
			harness.has("vineflowerJar") ? Optional.of(baseDir.resolve(harness.get("vineflowerJar").asText())) : Optional.empty(),
			vineflowerArgs,
			harness.path("decompileSeconds").asLong(HarnessConfig.DEFAULT_DECOMPILE_SECONDS),
			harness.path("decompileRuns").asInt(HarnessConfig.DEFAULT_DECOMPILE_RUNS),
			harness.path("fuel").asLong(HarnessConfig.DEFAULT_FUEL),
			harness.path("runSeconds").asLong(HarnessConfig.DEFAULT_RUN_SECONDS),
			harness.path("timeoutSeconds").asLong(HarnessConfig.DEFAULT_TIMEOUT_SECONDS),
			harness.has("knownIssues") ? Optional.of(baseDir.resolve(harness.get("knownIssues").asText())) : Optional.empty(),
			harness.has("validators") ? texts(harness.get("validators")) : HarnessConfig.DEFAULT_VALIDATORS);
	}

	public static HarnessConfig.Compiler compiler(String name) {
		return switch (name) {
			case "javac" -> HarnessConfig.Compiler.JAVAC;
			case "ecj" -> HarnessConfig.Compiler.ECJ;
			default -> throw new IllegalArgumentException("Unknown harness.compiler " + name + ", expected javac or ecj");
		};
	}

	private static List<String> texts(JsonNode array) {
		List<String> out = new ArrayList<>();
		for (JsonNode element : array) {
			out.add(element.asText());
		}
		return out;
	}

	private static double requireNumber(JsonNode node, String key) {
		if (!node.isNumber()) {
			throw new IllegalArgumentException("Expected a number for " + key + ", got " + node);
		}
		return node.asDouble();
	}

	public static void checkKeys(JsonNode node, String section, Set<String> allowed) {
		Set<String> unknown = new HashSet<>();
		node.fieldNames().forEachRemaining(key -> {
			if (!allowed.contains(key)) {
				unknown.add(key);
			}
		});
		if (!unknown.isEmpty()) {
			throw new IllegalArgumentException("Unknown keys in [" + section + "]: " + unknown);
		}
	}

	/**
	 * TOML turns unquoted dotted keys ({@code switch.string = 1}) into nested tables; join them back.
	 */
	private static Map<String, JsonNode> flatten(JsonNode node) {
		Map<String, JsonNode> out = new LinkedHashMap<>();
		flatten(node, "", out);
		return out;
	}

	private static void flatten(JsonNode node, String prefix, Map<String, JsonNode> out) {
		for (Iterator<Map.Entry<String, JsonNode>> it = node.fields(); it.hasNext(); ) {
			var entry = it.next();
			String key = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
			if (entry.getValue().isObject()) {
				flatten(entry.getValue(), key, out);
			} else {
				out.put(key, entry.getValue());
			}
		}
	}
}
