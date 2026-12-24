package org.vineflower.javacodegen.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigLoaderTest {
	private static final Path EXAMPLE = Path.of("example.toml");

	@Test
	void exampleIsAllDefaults() {
		ConfigLoader.Config config = ConfigLoader.load(EXAMPLE);
		assertEquals(GeneratorConfig.defaults(), config.generator());
		assertEquals(HarnessConfig.defaults(), config.harness());
	}

	@Test
	void exampleDocumentsEveryFeatureDefault() throws IOException {
		String example = Files.readString(EXAMPLE);
		for (Feature feature : Feature.values()) {
			String weight = feature.defaultWeight() == Math.rint(feature.defaultWeight())
				? Long.toString((long) feature.defaultWeight())
				: Double.toString(feature.defaultWeight());
			String line = "# \"" + feature.key() + "\" = " + weight;
			assertTrue(example.lines().anyMatch(l -> l.equals(line) || l.startsWith(line + "  #")), "missing: " + line);
		}
	}

	@Test
	void parsesWeightsRulesLimitsAndSwarm() {
		ConfigLoader.Config config = ConfigLoader.parse("""
			[generator]
			java = 17
			labels = true

			[weights]
			try = 0
			switch.pattern = 3
			"catch.multi" = 2.5

			[rules]
			"finally > switch > throw" = 0
			"lambda > print" = 0.5

			[limits]
			finally.jumpOut = 1

			[swarm]
			enabled = true
			keep = ["return"]

			[harness]
			vineflowerJar = "vf.jar"
			ecjJar = "ecj.jar"
			""", Path.of("/base"));

		GeneratorConfig generator = config.generator();
		assertEquals(17, generator.javaVersion());
		assertTrue(generator.labels());
		assertEquals(Map.of(Feature.TRY, 0.0, Feature.SWITCH_PATTERN, 3.0, Feature.CATCH_MULTI, 2.5), generator.weights());
		assertEquals(List.of(
			new Rule(List.of(Set.of("finally"), Set.of("switch")), Set.of("throw"), 0),
			new Rule(List.of(Set.of("lambda")), Set.of("print"), 0.5)
		), generator.rules());
		assertEquals(List.of(new Limit(Frame.FINALLY, Feature.JUMP_OUT, 1)), generator.limits());
		assertTrue(generator.swarm().enabled());
		assertEquals(java.util.Set.of(Feature.RETURN), generator.swarm().keep());
		assertEquals(Optional.of(Path.of("/base/vf.jar")), config.harness().vineflowerJar());
		assertEquals(Optional.of(Path.of("/base/ecj.jar")), config.harness().ecjJar());
	}

	@Test
	void rejectsUnknownKeys() {
		assertThrows(IllegalArgumentException.class, () -> ConfigLoader.parse("[generator]\nsiez = 3", Path.of(".")));
		assertThrows(IllegalArgumentException.class, () -> ConfigLoader.parse("[weights]\nwhile_ = 3", Path.of(".")));
		assertThrows(IllegalArgumentException.class, () -> ConfigLoader.parse("[rules]\n\"finaly > throw\" = 0", Path.of(".")));
		assertThrows(IllegalArgumentException.class, () -> ConfigLoader.parse("[rules]\n\"switch.enum & finally\" = 0", Path.of(".")).generator());
		ConfigLoader.parse("[rules]\n\"switch.enum & switch.empty\" = 0", Path.of("."));
		assertThrows(IllegalArgumentException.class, () -> ConfigLoader.parse("[limits]\nfinally.jumps = 1", Path.of(".")));
	}

	@Test
	void ruleMatchesAncestorsInOrderWithGaps() {
		Rule rule = Rule.parse("finally > switch > throw", 0);
		assertTrue(rule.matches(Feature.THROW, frames("try", "finally", "if", "switch", "while")));
		assertTrue(!rule.matches(Feature.THROW, frames("switch", "finally")));
		assertTrue(!rule.matches(Feature.THROW, frames("finally")));
		assertTrue(!rule.matches(Feature.RETURN, frames("finally", "switch")));
	}

	@Test
	void ampersandCombinesOptionsOfOneConstruct() {
		Rule rule = Rule.parse("switch.enum & switch.empty", 0);
		// whichever is decided last
		assertTrue(rule.matches(Feature.SWITCH_EMPTY, List.of(Set.of("if"), Set.of("switch.enum"))));
		assertTrue(rule.matches(Feature.SWITCH_ENUM, List.of(Set.of("switch.empty"))));
		// not when the other one belongs to an enclosing construct
		assertTrue(!rule.matches(Feature.SWITCH_EMPTY, List.of(Set.of("switch.enum"), Set.of("switch"), Set.of("switch.int"))));

		Rule nested = Rule.parse("finally > switch.enum & switch.empty", 0);
		assertTrue(nested.matches(Feature.SWITCH_EMPTY, List.of(Set.of("finally"), Set.of("switch.enum"))));
		assertTrue(!nested.matches(Feature.SWITCH_EMPTY, List.of(Set.of("switch.enum"))));
	}

	private static List<Set<String>> frames(String... keys) {
		return java.util.Arrays.stream(keys).map(Set::of).toList();
	}
}
