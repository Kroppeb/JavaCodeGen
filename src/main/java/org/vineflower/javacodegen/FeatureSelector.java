package org.vineflower.javacodegen;

import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.config.GeneratorConfig;
import org.vineflower.javacodegen.config.Limit;
import org.vineflower.javacodegen.config.Rule;
import org.vineflower.javacodegen.config.SwarmConfig;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Set;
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
		return this.enter(frame.key(), frame);
	}

	/**
	 * A chosen feature is a frame while the rest of its construct is generated. The options decided
	 * for that construct ({@link #maybe}) are added to it, so rules can combine them:
	 * {@code "switch.enum & switch.empty"}.
	 */
	public FrameScope enter(Feature feature) {
		return this.enter(feature.key(), null);
	}

	private FrameScope enter(String key, Frame frame) {
		Set<String> keys = new HashSet<>();
		keys.add(key);
		FrameState state = new FrameState(key, frame, keys, new int[this.config.limits().size()]);
		this.stack.add(state);
		return new FrameScope(this, state);
	}

	/**
	 * For each frame, outermost first: its key and the options decided for it.
	 */
	public List<Set<String>> frames() {
		return this.stack.stream().map(FrameState::keys).toList();
	}

	public boolean isInside(Frame frame) {
		return this.stack.stream().anyMatch(state -> state.frame() == frame);
	}

	/**
	 * Whether this feature was chosen for a construct around the one being generated.
	 */
	public boolean isInside(Feature feature) {
		return this.stack.stream().anyMatch(state -> state.key().equals(feature.key()));
	}

	public double weight(Feature feature) {
		double weight = this.weights.get(feature);
		if (weight == 0) {
			return 0;
		}
		// javac takes the arrow of a lambda in a guard for the end of the case label, even in parentheses
		if ((feature == Feature.LAMBDA || feature == Feature.LAMBDA_VALUE) && this.isInside(Frame.GUARD)) {
			return 0;
		}
		List<Set<String>> frames = this.frames();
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
	 * Decides whether to use an optional feature: it competes against a fixed weight of 1. When it's
	 * used, it's added to the innermost frame, which has to be the construct it's an option of.
	 */
	public boolean maybe(Feature feature) {
		assert feature.group() == Feature.Group.MAYBE;
		double weight = this.weight(feature);
		if (weight > 0 && this.random.nextDouble(weight + 1) < weight) {
			this.force(feature);
			return true;
		}
		return false;
	}

	/**
	 * Uses an optional feature without a choice, because the construct needs it.
	 *
	 * @throws GenerationRejected if the weights, rules or limits don't allow it here
	 */
	public void force(Feature feature) {
		this.record(feature);
		// an option of the construct being generated
		if (!this.stack.isEmpty()) {
			this.stack.get(this.stack.size() - 1).keys.add(feature.key());
		}
	}

	/**
	 * Counts a feature that was generated without a choice, e.g. a break that the surrounding loop requires.
	 *
	 * @throws GenerationRejected if the weights, rules or limits don't allow it here
	 */
	public void record(Feature feature) {
		if (this.weight(feature) == 0) {
			// turned off here by a weight, rule or limit, but the surrounding code needs it
			throw new GenerationRejected("Needed " + feature.key() + ", which isn't allowed inside " + this.frames());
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
			throw new IllegalStateException("Frames exited out of order: " + top.key + " instead of " + state.key);
		}
	}

	/**
	 * @param frame null for a chosen feature, which limits don't apply to
	 * @param keys  the key and the options decided for this construct
	 */
	private record FrameState(String key, Frame frame, Set<String> keys, int[] counts) {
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
