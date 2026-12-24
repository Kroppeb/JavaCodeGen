package org.vineflower.javacodegen.config;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * @param size          expected amount of statements per scope at the root, shrinks with nesting
 * @param javaVersion   features newer than this aren't generated; also the javac {@code --release}
 * @param labels        allow labeled statements and labeled breaks/continues
 * @param infiniteLoops allow {@code while (true)} loops that are only left through a break
 * @param weights       overrides of {@link Feature#defaultWeight()}
 */
public record GeneratorConfig(
	double size,
	int javaVersion,
	boolean labels,
	boolean infiniteLoops,
	Map<Feature, Double> weights,
	List<Rule> rules,
	List<Limit> limits,
	SwarmConfig swarm
) {
	public static final double DEFAULT_SIZE = 8;
	public static final int DEFAULT_JAVA_VERSION = 21;

	public GeneratorConfig {
		weights = Map.copyOf(weights);
		rules = List.copyOf(rules);
		limits = List.copyOf(limits);
	}

	public static GeneratorConfig defaults() {
		return new GeneratorConfig(DEFAULT_SIZE, DEFAULT_JAVA_VERSION, false, true, Map.of(), List.of(), List.of(), SwarmConfig.disabled());
	}

	/**
	 * The configured weight, before rules, limits and swarm testing; 0 if the java version is too low.
	 */
	public double baseWeight(Feature feature) {
		if (feature.minJavaVersion() > this.javaVersion) {
			return 0;
		}
		if (feature == Feature.LABEL && !this.labels) {
			return 0;
		}
		return this.weights.getOrDefault(feature, feature.defaultWeight());
	}

	public Map<Feature, Double> baseWeights() {
		Map<Feature, Double> out = new EnumMap<>(Feature.class);
		for (Feature feature : Feature.values()) {
			out.put(feature, this.baseWeight(feature));
		}
		return out;
	}

	public GeneratorConfig withWeight(Feature feature, double weight) {
		Map<Feature, Double> weights = new EnumMap<>(Feature.class);
		weights.putAll(this.weights);
		weights.put(feature, weight);
		return new GeneratorConfig(this.size, this.javaVersion, this.labels, this.infiniteLoops, weights, this.rules, this.limits, this.swarm);
	}

	public GeneratorConfig withJavaVersion(int javaVersion) {
		return new GeneratorConfig(this.size, javaVersion, this.labels, this.infiniteLoops, this.weights, this.rules, this.limits, this.swarm);
	}

	public GeneratorConfig withLabels(boolean labels) {
		return new GeneratorConfig(this.size, this.javaVersion, labels, this.infiniteLoops, this.weights, this.rules, this.limits, this.swarm);
	}

	public GeneratorConfig withSize(double size) {
		return new GeneratorConfig(size, this.javaVersion, this.labels, this.infiniteLoops, this.weights, this.rules, this.limits, this.swarm);
	}

	public GeneratorConfig withRules(List<Rule> rules) {
		return new GeneratorConfig(this.size, this.javaVersion, this.labels, this.infiniteLoops, this.weights, rules, this.limits, this.swarm);
	}

	public GeneratorConfig withLimits(List<Limit> limits) {
		return new GeneratorConfig(this.size, this.javaVersion, this.labels, this.infiniteLoops, this.weights, this.rules, limits, this.swarm);
	}

	public GeneratorConfig withSwarm(SwarmConfig swarm) {
		return new GeneratorConfig(this.size, this.javaVersion, this.labels, this.infiniteLoops, this.weights, this.rules, this.limits, swarm);
	}
}
