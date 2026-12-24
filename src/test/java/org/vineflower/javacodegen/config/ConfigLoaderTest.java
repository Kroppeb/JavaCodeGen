package org.vineflower.javacodegen.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
			""", Path.of("/base"));

		GeneratorConfig generator = config.generator();
		assertEquals(17, generator.javaVersion());
		assertTrue(generator.labels());
		assertEquals(Map.of(Feature.TRY, 0.0, Feature.SWITCH_PATTERN, 3.0, Feature.CATCH_MULTI, 2.5), generator.weights());
		assertEquals(List.of(
			new Rule(List.of(Frame.FINALLY, Frame.SWITCH), Feature.THROW, 0),
			new Rule(List.of(Frame.LAMBDA), Feature.PRINT, 0.5)
		), generator.rules());
		assertEquals(List.of(new Limit(Frame.FINALLY, Feature.JUMP_OUT, 1)), generator.limits());
		assertTrue(generator.swarm().enabled());
		assertEquals(java.util.Set.of(Feature.RETURN), generator.swarm().keep());
		assertEquals(Optional.of(Path.of("/base/vf.jar")), config.harness().vineflowerJar());
	}

	@Test
	void rejectsUnknownKeys() {
		assertThrows(IllegalArgumentException.class, () -> ConfigLoader.parse("[generator]\nsiez = 3", Path.of(".")));
		assertThrows(IllegalArgumentException.class, () -> ConfigLoader.parse("[weights]\nwhile_ = 3", Path.of(".")));
		assertThrows(IllegalArgumentException.class, () -> ConfigLoader.parse("[rules]\n\"finaly > throw\" = 0", Path.of(".")));
		assertThrows(IllegalArgumentException.class, () -> ConfigLoader.parse("[limits]\nfinally.jumps = 1", Path.of(".")));
	}

	@Test
	void ruleMatchesAncestorsInOrderWithGaps() {
		Rule rule = Rule.parse("finally > switch > throw", 0);
		assertTrue(rule.matches(Feature.THROW, List.of(Frame.TRY, Frame.FINALLY, Frame.IF, Frame.SWITCH, Frame.WHILE)));
		assertTrue(!rule.matches(Feature.THROW, List.of(Frame.SWITCH, Frame.FINALLY)));
		assertTrue(!rule.matches(Feature.THROW, List.of(Frame.FINALLY)));
		assertTrue(!rule.matches(Feature.RETURN, List.of(Frame.FINALLY, Frame.SWITCH)));
	}
}
