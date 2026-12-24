package org.vineflower.javacodegen;

import org.junit.jupiter.api.Test;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.GeneratorConfig;
import org.vineflower.javacodegen.config.Rule;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeatureSelectorTest {
	@Test
	void ruleCombinesChoicesOfOneConstruct() {
		GeneratorConfig config = GeneratorConfig.defaults().withRules(List.of(Rule.parse("switch.enum & switch.empty", 0)));
		FeatureSelector selector = new FeatureSelector(config, 0, new Random(0));

		try (var ignored = selector.enter(Feature.SWITCH_ENUM)) {
			assertEquals(0, selector.weight(Feature.SWITCH_EMPTY));
		}
		try (var ignored = selector.enter(Feature.SWITCH_INT)) {
			assertTrue(selector.weight(Feature.SWITCH_EMPTY) > 0);
		}
		// only while the enum switch is being generated
		assertTrue(selector.weight(Feature.SWITCH_EMPTY) > 0);
		// not for a switch nested in its cases
		try (var ignored = selector.enter(Feature.SWITCH_ENUM);
			 var ignored2 = selector.enter(org.vineflower.javacodegen.config.Frame.SWITCH);
			 var ignored3 = selector.enter(Feature.SWITCH_INT)) {
			assertTrue(selector.weight(Feature.SWITCH_EMPTY) > 0);
		}
	}
}
