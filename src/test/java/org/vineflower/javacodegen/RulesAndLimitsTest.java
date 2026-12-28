package org.vineflower.javacodegen;

import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.DefaultCaseLabelTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.util.TreePath;
import org.junit.jupiter.api.Test;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.GeneratorConfig;
import org.vineflower.javacodegen.config.Limit;
import org.vineflower.javacodegen.config.Rule;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC3: context rules and count limits hold in the generated source.
 */
class RulesAndLimitsTest {
	private static final int SEEDS = 300;
	private static final Tree.Kind[] JUMPS = {Tree.Kind.BREAK, Tree.Kind.CONTINUE, Tree.Kind.RETURN, Tree.Kind.THROW};

	@Test
	void ruleRemovesThrowsInsideFinally() {
		GeneratorConfig config = GeneratorConfig.defaults().withRules(List.of(Rule.parse("finally > throw", 0)));

		assertEquals(0, countFinallyBlocksWith(config, 1, Tree.Kind.THROW));
		// without the rule the same seeds do have them, so the check above isn't vacuous
		assertTrue(countFinallyBlocksWith(GeneratorConfig.defaults(), 1, Tree.Kind.THROW) > 0);
		assertTrue(countFinallyBlocks(config) > 50, "too few finally blocks to say anything");
	}

	@Test
	void ruleOnlyAppliesInsideItsAncestors() {
		// throws in switches outside of finally blocks are still generated
		GeneratorConfig config = GeneratorConfig.defaults().withRules(List.of(Rule.parse("finally > switch > throw", 0)));
		int throwsInSwitch = 0;
		for (GeneratedClass generated : generate(config)) {
			CompilationUnitTree unit = SourceTrees.parse(generated);
			for (TreePath path : SourceTrees.find(unit, Tree.Kind.THROW)) {
				boolean inSwitch = false;
				boolean inSwitchInFinally = false;
				Tree child = null;
				for (TreePath p = path; p != null; p = p.getParentPath()) {
					// the switch frame only covers the case bodies, not the selector or guards
					if (p.getLeaf() instanceof CaseTree switchCase && p.getParentPath().getLeaf().getKind() == Tree.Kind.SWITCH
						&& child != switchCase.getGuard()) {
						inSwitch = true;
					}
					if (inSwitch && isFinallyBlock(p)) {
						inSwitchInFinally = true;
					}
					child = p.getLeaf();
				}
				assertTrue(!inSwitchInFinally, generated.source());
				if (inSwitch) {
					throwsInSwitch++;
				}
			}
		}
		assertTrue(throwsInSwitch > 0);
	}

	@Test
	void ruleAppliesInsideExpressionFrames() {
		GeneratorConfig config = GeneratorConfig.defaults().withRules(List.of(Rule.parse("print > ternary", 0)));
		assertEquals(0, ternariesInPrints(config));
		assertTrue(ternariesInPrints(GeneratorConfig.defaults()) > 0);
	}

	private static int ternariesInPrints(GeneratorConfig config) {
		int count = 0;
		for (GeneratedClass generated : generate(config)) {
			CompilationUnitTree unit = SourceTrees.parse(generated);
			for (TreePath path : SourceTrees.find(unit, Tree.Kind.METHOD_INVOCATION)) {
				MethodInvocationTree call = (MethodInvocationTree) path.getLeaf();
				if (call.getMethodSelect().toString().equals("System.out.println")) {
					count += SourceTrees.findInside(unit, call, true, Tree.Kind.CONDITIONAL_EXPRESSION).size();
				}
			}
		}
		return count;
	}

	@Test
	void ampersandRuleRemovesPatternSwitchesWithOnlyDefault() {
		GeneratorConfig patternsOnly = GeneratorConfig.defaults()
			.withWeight(Feature.SWITCH, 10)
			.withWeight(Feature.SWITCH_STRING, 0)
			.withWeight(Feature.SWITCH_INT, 0)
			.withWeight(Feature.SWITCH_ENUM, 0);
		GeneratorConfig ruled = patternsOnly.withRules(List.of(Rule.parse("switch.pattern & switch.defaultOnly", 0)));

		assertEquals(0, defaultOnlySwitches(ruled));
		assertTrue(defaultOnlySwitches(patternsOnly) > 0);
	}

	private static int defaultOnlySwitches(GeneratorConfig config) {
		int count = 0;
		for (GeneratedClass generated : generate(config)) {
			for (TreePath path : SourceTrees.find(SourceTrees.parse(generated), Tree.Kind.SWITCH)) {
				List<? extends CaseTree> cases = ((SwitchTree) path.getLeaf()).getCases();
				if (cases.size() == 1 && cases.get(0).getLabels().stream().allMatch(l -> l instanceof DefaultCaseLabelTree)) {
					count++;
				}
			}
		}
		return count;
	}

	@Test
	void ruleRemovesIncrementsInsideTernaries() {
		// switch expressions bring for loops into ternaries, whose updates aren't chosen
		GeneratorConfig base = GeneratorConfig.defaults().withWeight(Feature.SWITCH_EXPRESSION, 0);
		GeneratorConfig config = base.withRules(List.of(Rule.parse("ternary > increment", 0), Rule.parse("ternary > inlineIncrement", 0)));
		assertEquals(0, incrementsInTernaries(config));
		// the increment expression feature alone leaves the ones on variable reads
		assertTrue(incrementsInTernaries(base.withRules(List.of(Rule.parse("ternary > increment", 0)))) > 0);
	}

	private static int incrementsInTernaries(GeneratorConfig config) {
		int count = 0;
		for (GeneratedClass generated : generate(config)) {
			CompilationUnitTree unit = SourceTrees.parse(generated);
			for (TreePath path : SourceTrees.find(unit, Tree.Kind.CONDITIONAL_EXPRESSION)) {
				count += SourceTrees.findInside(unit, path.getLeaf(), true, Tree.Kind.PREFIX_INCREMENT, Tree.Kind.PREFIX_DECREMENT,
					Tree.Kind.POSTFIX_INCREMENT, Tree.Kind.POSTFIX_DECREMENT).size();
			}
		}
		return count;
	}

	@Test
	void forInitializersAreVarDefFrames() {
		GeneratorConfig config = GeneratorConfig.defaults().withRules(List.of(Rule.parse("varDef > instanceof & instanceof.pattern", 0)));
		assertEquals(0, patternsInForInitializers(config));
		assertTrue(patternsInForInitializers(GeneratorConfig.defaults()) > 0);
	}

	private static int patternsInForInitializers(GeneratorConfig config) {
		int count = 0;
		for (GeneratedClass generated : generate(config)) {
			CompilationUnitTree unit = SourceTrees.parse(generated);
			for (TreePath path : SourceTrees.find(unit, Tree.Kind.FOR_LOOP)) {
				for (StatementTree init : ((ForLoopTree) path.getLeaf()).getInitializer()) {
					for (Tree found : SourceTrees.findInside(unit, init, true, Tree.Kind.INSTANCE_OF)) {
						if (((InstanceOfTree) found).getPattern() != null) {
							count++;
						}
					}
				}
			}
		}
		return count;
	}

	@Test
	void limitCapsJumpsPerFinallyBlock() {
		GeneratorConfig limited = GeneratorConfig.defaults().withLimits(List.of(Limit.parse("finally.jumpOut", 1)));

		assertEquals(List.of(), finallyBlocksWith(limited, 2, JUMPS));
		assertTrue(countFinallyBlocksWith(GeneratorConfig.defaults(), 2, JUMPS) > 0);
		assertTrue(countFinallyBlocksWith(limited, 1, JUMPS) > 0, "the limit shouldn't remove all jumps");
	}

	private static List<GeneratedClass> generate(GeneratorConfig config) {
		List<GeneratedClass> out = new ArrayList<>();
		for (int i = 0; i < SEEDS; i++) {
			out.add(GeneratedClass.generate("Limits_" + i, config, i));
		}
		return out;
	}

	private static boolean isFinallyBlock(TreePath path) {
		return path.getParentPath() != null
			&& path.getParentPath().getLeaf() instanceof TryTree tryTree
			&& tryTree.getFinallyBlock() == path.getLeaf();
	}

	private static List<BlockTree> finallyBlocks(CompilationUnitTree unit) {
		return SourceTrees.find(unit, Tree.Kind.TRY).stream()
			.map(path -> ((TryTree) path.getLeaf()).getFinallyBlock())
			.filter(block -> block != null)
			.toList();
	}

	private static int countFinallyBlocks(GeneratorConfig config) {
		return generate(config).stream().mapToInt(g -> finallyBlocks(SourceTrees.parse(g)).size()).sum();
	}

	/**
	 * @return how many finally blocks contain at least {@code min} nodes of the given kinds
	 */
	private static int countFinallyBlocksWith(GeneratorConfig config, int min, Tree.Kind... kinds) {
		return finallyBlocksWith(config, min, kinds).size();
	}

	/**
	 * @return the source of the finally blocks that contain at least {@code min} nodes of the given kinds
	 */
	private static List<String> finallyBlocksWith(GeneratorConfig config, int min, Tree.Kind... kinds) {
		List<String> out = new ArrayList<>();
		for (GeneratedClass generated : generate(config)) {
			CompilationUnitTree unit = SourceTrees.parse(generated);
			for (BlockTree block : finallyBlocks(unit)) {
				// the result of a lambda ends in a return that isn't a generated jump
				if (SourceTrees.findInside(unit, block, true, kinds).size() >= min) {
					out.add(generated.name() + ": " + block);
				}
			}
		}
		return out;
	}
}
