package org.vineflower.javacodegen;

import org.junit.jupiter.api.Test;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.GeneratorConfig;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class SwitchLabelsTest {
	@Test
	void switchesOnCharDontRunOutOfLabels() {
		// char labels are only 'a' to 'z'; at this weight a few of these seeds ask for more
		GeneratorConfig config = GeneratorConfig.defaults()
			.withWeight(Feature.SWITCH, 10)
			.withWeight(Feature.SWITCH_STRING, 0)
			.withWeight(Feature.SWITCH_ENUM, 0)
			.withWeight(Feature.SWITCH_PATTERN, 0);

		assertTimeoutPreemptively(Duration.ofSeconds(180), () -> {
			for (int seed = 0; seed < 2000; seed++) {
				GeneratedClass.generate("Labels_" + seed, config, seed);
			}
		});
	}
}
