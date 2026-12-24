package org.vineflower.javacodegen.config;

import java.util.Set;

/**
 * Swarm testing: every seed turns off a random subset of features and scales the rest,
 * so combinations that are rare under one fixed set of weights show up more often.
 *
 * @param disableProbability chance that a feature is turned off for a seed
 * @param minMultiplier      lower bound of the log-uniform weight multiplier of the remaining features
 * @param maxMultiplier      upper bound of that multiplier
 * @param keep               features that are never turned off
 */
public record SwarmConfig(
	boolean enabled,
	double disableProbability,
	double minMultiplier,
	double maxMultiplier,
	Set<Feature> keep
) {
	public static final double DEFAULT_DISABLE_PROBABILITY = 0.5;
	public static final double DEFAULT_MIN_MULTIPLIER = 0.25;
	public static final double DEFAULT_MAX_MULTIPLIER = 4;
	// The building blocks most other features need: without them most seeds would be rejected.
	// Printing is also what makes a run observable for the differential test.
	public static final Set<Feature> DEFAULT_KEEP = Set.of(Feature.RETURN, Feature.THROW, Feature.BREAK, Feature.EXPRESSION_STATEMENT, Feature.PRINT);

	public SwarmConfig {
		if (disableProbability < 0 || disableProbability > 1) {
			throw new IllegalArgumentException("disableProbability must be in [0, 1]");
		}
		if (minMultiplier <= 0 || maxMultiplier < minMultiplier) {
			throw new IllegalArgumentException("Need 0 < minMultiplier <= maxMultiplier");
		}
		keep = Set.copyOf(keep);
	}

	public static SwarmConfig disabled() {
		return new SwarmConfig(false, DEFAULT_DISABLE_PROBABILITY, DEFAULT_MIN_MULTIPLIER, DEFAULT_MAX_MULTIPLIER, DEFAULT_KEEP);
	}

	public static SwarmConfig enabledWithDefaults() {
		return new SwarmConfig(true, DEFAULT_DISABLE_PROBABILITY, DEFAULT_MIN_MULTIPLIER, DEFAULT_MAX_MULTIPLIER, DEFAULT_KEEP);
	}
}
