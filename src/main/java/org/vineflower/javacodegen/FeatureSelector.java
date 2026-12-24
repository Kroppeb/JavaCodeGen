package org.vineflower.javacodegen;

import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.config.GeneratorConfig;
import org.vineflower.javacodegen.config.Limit;
import org.vineflower.javacodegen.config.Rule;
import org.vineflower.javacodegen.config.SwarmConfig;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;

/**
 * Makes every configurable choice of one generated method: applies the (swarm-adjusted) weights,
 * the rules matching the current frame stack, and the limits.
 */
public final class FeatureSelector {
	private final GeneratorConfig config;
	private final RandomGenerator random;
	private final Map<Feature, Double> weights;
	private final String swarmDescription;
	private final List<FrameState> stack = new ArrayList<>();

	public FeatureSelector(GeneratorConfig config, long seed, RandomGenerator random) {
		this.config = config;
		this.random = random;
		this.weights = config.baseWeights();

		SwarmConfig swarm = config.swarm();
		if (swarm.enabled()) {
			// Separate stream, so turning swarm testing on doesn't change anything else about a seed.
			SplittableRandom swarmRandom = new SplittableRandom(seed ^ 0x5741524d5741524dL);
			StringBuilder disabled = new StringBuilder();
			double logMin = Math.log(swarm.minMultiplier());
			double logMax = Math.log(swarm.maxMultiplier());
			for (Feature feature : Feature.values()) {
				boolean disable = swarmRandom.nextDouble() < swarm.disableProbability();
				double multiplier = Math.exp(logMin + (logMax - logMin) * swarmRandom.nextDouble());
				if (disable && !swarm.keep().contains(feature)) {
					this.weights.put(feature, 0.0);
					if (this.config.baseWeight(feature) > 0) {
						disabled.append(disabled.isEmpty() ? "" : ", ").append(feature.key());
					}
				} else {
					this.weights.compute(feature, (k, w) -> w * multiplier);
				}
			}
			this.swarmDescription = "swarm disabled: " + (disabled.isEmpty() ? "nothing" : disabled);
		} else {
			this.swarmDescription = null;
		}
	}

	public GeneratorConfig config() {
		return this.config;
	}

	/**
	 * @return a one-line description of what swarm testing changed, or null when it is off
	 */
	public String swarmDescription() {
		return this.swarmDescription;
	}

	public FrameScope enter(Frame frame) {
		FrameState state = new FrameState(frame, new int[this.config.limits().size()]);
		this.stack.add(state);
		return new FrameScope(this, state);
	}

	public List<Frame> frames() {
		return this.stack.stream().map(FrameState::frame).toList();
	}

	public boolean isInside(Frame frame) {
		return this.stack.stream().anyMatch(s -> s.frame == frame);
	}

	public double weight(Feature feature) {
		double weight = this.weights.get(feature);
		if (weight == 0) {
			return 0;
		}
		List<Frame> frames = this.frames();
		for (Rule rule : this.config.rules()) {
			if (rule.matches(feature, frames)) {
				weight *= rule.multiplier();
			}
		}
		if (weight != 0 && this.wouldExceedLimit(feature)) {
			return 0;
		}
		return weight;
	}

	/**
	 * Picks one of the options with a positive weight, each weight multiplied by its scale, and records it.
	 *
	 * @throws GenerationRejected if no option has a positive weight
	 */
	public Feature choose(Map<Feature, Double> optionScales) {
		Map<Feature, Double> effective = new EnumMap<>(Feature.class);
		double total = 0;
		for (var entry : optionScales.entrySet()) {
			double w = this.weight(entry.getKey()) * entry.getValue();
			if (w > 0) {
				effective.put(entry.getKey(), w);
				total += w;
			}
		}
		if (total == 0) {
			throw new GenerationRejected("No allowed option among " + optionScales.keySet() + " inside " + this.frames());
		}
		double pick = this.random.nextDouble(total);
		Feature chosen = null;
		for (var entry : effective.entrySet()) {
			chosen = entry.getKey();
			pick -= entry.getValue();
			if (pick < 0) {
				break;
			}
		}
		this.record(chosen);
		return chosen;
	}

	public Feature choose(Feature... options) {
		Map<Feature, Double> scales = new EnumMap<>(Feature.class);
		for (Feature option : options) {
			scales.put(option, 1.0);
		}
		return this.choose(scales);
	}

	public boolean canChoose(Feature... options) {
		for (Feature option : options) {
			if (this.weight(option) > 0) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Decides whether to use an optional feature: it competes against a fixed weight of 1.
	 */
	public boolean maybe(Feature feature) {
		assert feature.group() == Feature.Group.MAYBE;
		double weight = this.weight(feature);
		if (weight > 0 && this.random.nextDouble(weight + 1) < weight) {
			this.record(feature);
			return true;
		}
		return false;
	}

	/**
	 * Counts a feature that was generated without a choice, e.g. a break that the surrounding loop requires.
	 *
	 * @throws GenerationRejected if that exceeds a limit
	 */
	public void record(Feature feature) {
		if (this.wouldExceedLimit(feature)) {
			throw new GenerationRejected("Limit exceeded by " + feature.key() + " inside " + this.frames());
		}
		List<Limit> limits = this.config.limits();
		for (int i = 0; i < limits.size(); i++) {
			Limit limit = limits.get(i);
			if (limit.counts(feature)) {
				for (FrameState state : this.stack) {
					if (state.frame == limit.frame()) {
						state.counts[i]++;
					}
				}
			}
		}
	}

	private boolean wouldExceedLimit(Feature feature) {
		List<Limit> limits = this.config.limits();
		for (int i = 0; i < limits.size(); i++) {
			Limit limit = limits.get(i);
			if (limit.counts(feature)) {
				for (FrameState state : this.stack) {
					if (state.frame == limit.frame() && state.counts[i] + 1 > limit.max()) {
						return true;
					}
				}
			}
		}
		return false;
	}

	private void exit(FrameState state) {
		FrameState top = this.stack.remove(this.stack.size() - 1);
		if (top != state) {
			throw new IllegalStateException("Frames exited out of order: " + top.frame + " instead of " + state.frame);
		}
	}

	private record FrameState(Frame frame, int[] counts) {
	}

	public static final class FrameScope implements AutoCloseable {
		private final FeatureSelector selector;
		private final FrameState state;

		private FrameScope(FeatureSelector selector, FrameState state) {
			this.selector = selector;
			this.state = state;
		}

		@Override
		public void close() {
			this.selector.exit(this.state);
		}
	}
}
