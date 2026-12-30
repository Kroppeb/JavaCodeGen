package org.vineflower.javacodegen;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Parses generated source with javac, to check structural properties independently of the generator.
 */
final class SourceTrees {
	private static final JavaCompiler COMPILER = ToolProvider.getSystemJavaCompiler();
	/**
	 * A class in an expression is always an anonymous one.
	 */
	private static final Set<Tree.Kind> FUNCTIONS = Set.of(Tree.Kind.LAMBDA_EXPRESSION, Tree.Kind.CLASS);

	private SourceTrees() {
	}

	static CompilationUnitTree parse(GeneratedClass generated) {
		JavacTask task = (JavacTask) COMPILER.getTask(null, null, null, List.of("-proc:none"), null, List.of(InMemoryJavac.source(generated)));
		try {
			return task.parse().iterator().next();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Every node of the given kinds, with its path from the root.
	 */
	static List<TreePath> find(CompilationUnitTree unit, Predicate<Tree> filter) {
		List<TreePath> out = new ArrayList<>();
		new TreePathScanner<Void, Void>() {
			@Override
			public Void scan(Tree tree, Void unused) {
				if (tree != null && filter.test(tree)) {
					out.add(new TreePath(this.getCurrentPath(), tree));
				}
				return super.scan(tree, unused);
			}
		}.scan(unit, null);
		return out;
	}

	static List<TreePath> find(CompilationUnitTree unit, Tree.Kind... kinds) {
		List<Tree.Kind> list = List.of(kinds);
		return find(unit, tree -> list.contains(tree.getKind()));
	}

	/**
	 * Every node of the given kinds inside {@code root}, including {@code root} itself.
	 */
	static List<Tree> findInside(CompilationUnitTree unit, Tree root, Tree.Kind... kinds) {
		return findInside(unit, root, false, kinds);
	}

	/**
	 * @param skipFunctions don't look inside lambda and anonymous class bodies, which javac compiles to separate methods
	 */
	static List<Tree> findInside(CompilationUnitTree unit, Tree root, boolean skipFunctions, Tree.Kind... kinds) {
		List<Tree.Kind> list = List.of(kinds);
		List<Tree> out = new ArrayList<>();
		new TreePathScanner<Void, Void>() {
			@Override
			public Void scan(Tree tree, Void unused) {
				if (tree == null || skipFunctions && FUNCTIONS.contains(tree.getKind())) {
					return null;
				}
				if (list.contains(tree.getKind())) {
					out.add(tree);
				}
				return super.scan(tree, unused);
			}
		}.scan(new TreePath(new TreePath(unit), root), null);
		return out;
	}
}
