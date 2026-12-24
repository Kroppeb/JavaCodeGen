package org.vineflower.javacodegen;

import org.junit.jupiter.api.Test;
import org.vineflower.javacodegen.config.GeneratorConfig;
import org.vineflower.javacodegen.config.SwarmConfig;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC5: a seed and config reproduce the exact same source, swarm testing included.
 */
class ReproducibilityTest {
	private static final GeneratorConfig SWARM = GeneratorConfig.defaults()
		.withLabels(true)
		.withSwarm(SwarmConfig.enabledWithDefaults());

	@Test
	void sameSeedSameSource() {
		for (long seed = 0; seed < 50; seed++) {
			assertEquals(
				GeneratedClass.generate("Repro", SWARM, seed).source(),
				GeneratedClass.generate("Repro", SWARM, seed).source());
		}
	}

	@Test
	void swarmChoiceIsRecordedAndVaries() {
		Set<String> descriptions = new HashSet<>();
		for (long seed = 0; seed < 20; seed++) {
			String source = GeneratedClass.generate("Repro", SWARM, seed).source();
			String line = source.lines().filter(l -> l.startsWith("// swarm disabled: ")).findFirst().orElseThrow();
			descriptions.add(line);
		}
		assertTrue(descriptions.size() > 10, "swarm testing barely changes between seeds: " + descriptions);
	}

	@Test
	void noSwarmLineWithoutSwarm() {
		assertFalse(GeneratedClass.generate("Repro", GeneratorConfig.defaults(), 1).source().contains("swarm"));
	}
}
