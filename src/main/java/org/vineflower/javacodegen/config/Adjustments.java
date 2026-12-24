package org.vineflower.javacodegen.config;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Weights, rules and limits, as a config file or a known issue's disable section sets them.
 */
public record Adjustments(Map<Feature, Double> weights, List<Rule> rules, List<Limit> limits) {
	public Adjustments {
		weights = Map.copyOf(weights);
		rules = List.copyOf(rules);
		limits = List.copyOf(limits);
	}

	/**
	 * Applies these on top of {@code config}: weights replace, rules and limits add up.
	 */
	public GeneratorConfig applyTo(GeneratorConfig config) {
		Map<Feature, Double> weights = new EnumMap<>(Feature.class);
		weights.putAll(config.weights());
		weights.putAll(this.weights);
		List<Rule> rules = new ArrayList<>(config.rules());
		rules.addAll(this.rules);
		List<Limit> limits = new ArrayList<>(config.limits());
		limits.addAll(this.limits);
		return new GeneratorConfig(config.size(), config.javaVersion(), config.labels(), config.infiniteLoops(), weights, rules, limits, config.swarm());
	}
}
