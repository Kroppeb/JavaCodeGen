package org.vineflower.javacodegen.harness;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.LabeledStatementTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SynchronizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.UnionTypeTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.tree.YieldTree;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;

import javax.lang.model.element.Element;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Shrinks a class while a check keeps failing. It edits whole syntax tree nodes, so it never leaves
 * stray braces, and every candidate is compiled by the check.
 */
final class Reducer {
	private static final Set<Tree.Kind> REPLACEABLE = Set.of(
		Tree.Kind.METHOD_INVOCATION, Tree.Kind.CONDITIONAL_EXPRESSION, Tree.Kind.TYPE_CAST, Tree.Kind.PARENTHESIZED,
		Tree.Kind.SWITCH_EXPRESSION, Tree.Kind.ARRAY_ACCESS, Tree.Kind.INSTANCE_OF, Tree.Kind.IDENTIFIER,
		Tree.Kind.MEMBER_SELECT, Tree.Kind.NEW_CLASS, Tree.Kind.NEW_ARRAY, Tree.Kind.LAMBDA_EXPRESSION, Tree.Kind.MEMBER_REFERENCE,
		Tree.Kind.PLUS, Tree.Kind.MINUS, Tree.Kind.MULTIPLY, Tree.Kind.DIVIDE, Tree.Kind.REMAINDER,
		Tree.Kind.LEFT_SHIFT, Tree.Kind.RIGHT_SHIFT, Tree.Kind.UNSIGNED_RIGHT_SHIFT,
		Tree.Kind.AND, Tree.Kind.OR, Tree.Kind.XOR, Tree.Kind.CONDITIONAL_AND, Tree.Kind.CONDITIONAL_OR,
		Tree.Kind.LESS_THAN, Tree.Kind.LESS_THAN_EQUAL, Tree.Kind.GREATER_THAN, Tree.Kind.GREATER_THAN_EQUAL,
		Tree.Kind.EQUAL_TO, Tree.Kind.NOT_EQUAL_TO, Tree.Kind.UNARY_MINUS, Tree.Kind.BITWISE_COMPLEMENT,
		Tree.Kind.LOGICAL_COMPLEMENT, Tree.Kind.POSTFIX_INCREMENT, Tree.Kind.POSTFIX_DECREMENT,
		Tree.Kind.PREFIX_INCREMENT, Tree.Kind.PREFIX_DECREMENT);

	private Reducer() {
	}

	private record Edit(int start, int end, String replacement) {
		String apply(String source) {
			return source.substring(0, this.start) + this.replacement + source.substring(this.end);
		}

		int removed() {
			return this.end - this.start - this.replacement.length();
		}
	}

	private enum Pass {
		DELETE_STATEMENTS,
		UNWRAP,
		SIMPLIFY_EXPRESSIONS,
	}

	/**
	 * @param stillFails whether a candidate still shows the failure; it has to compile the candidate itself
	 */
	static String reduce(String className, String source, int release, Predicate<String> stillFails, Consumer<String> log) {
		String current = source;
		boolean progress = true;
		while (progress) {
			progress = false;
			for (Pass pass : Pass.values()) {
				List<Edit> edits = edits(pass, className, current, release);
				int i = 0;
				while (i < edits.size()) {
					String candidate = edits.get(i).apply(current);
					if (stillFails.test(candidate)) {
						current = candidate;
						progress = true;
						log.accept(pass + ": " + current.lines().count() + " lines");
						// positions changed; the edits before i already failed, so continue around i
						edits = edits(pass, className, current, release);
					} else {
						i++;
					}
				}
			}
		}
		return current;
	}

	private static List<Edit> edits(Pass pass, String className, String source, int release) {
		InProcessJavac.Parsed parsed = InProcessJavac.analyze(className, source, release);
		if (parsed == null) {
			return List.of();
		}
		SourcePositions positions = parsed.trees().getSourcePositions();
		List<Edit> edits = new ArrayList<>();
		new TreePathScanner<Void, Void>() {
			@Override
			public Void scan(Tree tree, Void unused) {
				if (tree != null && this.getCurrentPath() != null) {
					TreePath path = new TreePath(this.getCurrentPath(), tree);
					switch (pass) {
						case DELETE_STATEMENTS -> this.deletions(path);
						case UNWRAP -> this.unwraps(tree);
						case SIMPLIFY_EXPRESSIONS -> this.simplifications(path);
					}
				}
				return super.scan(tree, unused);
			}

			private void deletions(TreePath path) {
				Tree parent = path.getParentPath().getLeaf();
				if (path.getLeaf() instanceof StatementTree && (parent instanceof BlockTree || parent instanceof CaseTree)) {
					this.replace(path.getLeaf(), "");
				}
				if (parent instanceof ClassTree && (path.getLeaf() instanceof MethodTree || path.getLeaf() instanceof VariableTree || path.getLeaf() instanceof ClassTree)) {
					// a method, field or nested type
					this.replace(path.getLeaf(), "");
				}
				if (path.getLeaf() instanceof BlockTree block) {
					this.declaratorDeletions(block.getStatements());
				} else if (path.getLeaf() instanceof CaseTree caseTree && caseTree.getStatements() != null) {
					this.declaratorDeletions(caseTree.getStatements());
				}
			}

			/**
			 * {@code int a, b, c;} is three variables that all start at {@code int}, each ending after
			 * its own comma; drop the later ones one at a time.
			 */
			private void declaratorDeletions(List<? extends StatementTree> statements) {
				for (int i = 1; i < statements.size(); i++) {
					StatementTree previous = statements.get(i - 1);
					StatementTree current = statements.get(i);
					if (previous instanceof VariableTree first && current instanceof VariableTree && this.start(previous) == this.start(current)
						&& (i == 1 || this.start(statements.get(i - 2)) != this.start(previous))) {
						// the first declarator of a group: keep its type for the others
						edits.add(new Edit(this.start(first), this.end(first), this.text(first.getType())));
					}
					if (previous instanceof VariableTree && current instanceof VariableTree && this.start(previous) == this.start(current)) {
						boolean last = i + 1 == statements.size() || this.start(statements.get(i + 1)) != this.start(current);
						if (last) {
							// keep the semicolon, drop the comma before it
							edits.add(new Edit(this.end(previous) - 1, this.end(current) - 1, ""));
						} else {
							edits.add(new Edit(this.end(previous), this.end(current), ""));
						}
					}
				}
			}

			private void unwraps(Tree tree) {
				switch (tree) {
					case IfTree ifTree -> {
						this.replace(ifTree, this.text(ifTree.getThenStatement()));
						if (ifTree.getElseStatement() != null) {
							this.replace(ifTree, this.text(ifTree.getElseStatement()));
							// drop just the else
							edits.add(new Edit(this.end(ifTree.getThenStatement()), this.end(ifTree.getElseStatement()), ""));
						}
					}
					case BlockTree block when this.parentIsStatementList(block) -> {
						// { a; b; } inside a block or case: a; b;
						edits.add(new Edit(this.start(block), this.end(block), source.substring(this.start(block) + 1, this.end(block) - 1)));
					}
					case WhileLoopTree loop -> this.replace(loop, this.text(loop.getStatement()));
					case DoWhileLoopTree loop -> this.replace(loop, this.text(loop.getStatement()));
					case ForLoopTree loop -> this.replace(loop, this.text(loop.getStatement()));
					case EnhancedForLoopTree loop -> this.replace(loop, this.text(loop.getStatement()));
					case SynchronizedTree sync -> this.replace(sync, this.text(sync.getBlock()));
					case LabeledStatementTree labeled -> this.replace(labeled, this.text(labeled.getStatement()));
					case TryTree tryTree -> {
						this.replace(tryTree, this.text(tryTree.getBlock()));
						if (tryTree.getFinallyBlock() != null) {
							this.replace(tryTree, this.text(tryTree.getFinallyBlock()));
						}
						if (!tryTree.getResources().isEmpty()) {
							// a plain try
							edits.add(new Edit(this.start(tryTree) + "try".length(), this.start(tryTree.getBlock()), " "));
						}
						for (CatchTree catchTree : tryTree.getCatches()) {
							this.replace(catchTree, "");
							this.replace(tryTree, this.text(catchTree.getBlock()));
							if (catchTree.getParameter().getType() instanceof UnionTypeTree union) {
								for (Tree alternative : union.getTypeAlternatives()) {
									String others = union.getTypeAlternatives().stream()
										.filter(a -> a != alternative)
										.map(this::text)
										.collect(Collectors.joining(" | "));
									this.replace(union, others);
								}
							}
						}
						if (tryTree.getFinallyBlock() != null) {
							Tree before = tryTree.getCatches().isEmpty() ? tryTree.getBlock() : tryTree.getCatches().get(tryTree.getCatches().size() - 1);
							edits.add(new Edit(this.end(before), this.end(tryTree.getFinallyBlock()), ""));
						}
					}
					case CaseTree caseTree -> {
						this.replace(caseTree, "");
						if (caseTree.getBody() instanceof BlockTree block) {
							this.hoist(block);
						}
					}
					case LambdaExpressionTree lambda when lambda.getBody() instanceof BlockTree block -> this.hoist(block);
					default -> {
					}
				}
			}

			/**
			 * Replaces the statement around a lambda or switch expression by the statements of its body,
			 * without the result at the end.
			 */
			private void hoist(BlockTree body) {
				List<? extends StatementTree> statements = body.getStatements();
				if (!statements.isEmpty() && (statements.get(statements.size() - 1) instanceof ReturnTree || statements.get(statements.size() - 1) instanceof YieldTree)) {
					statements = statements.subList(0, statements.size() - 1);
				}
				TreePath path = this.getCurrentPath();
				while (path != null && !(path.getLeaf() instanceof StatementTree
					&& (path.getParentPath().getLeaf() instanceof BlockTree || path.getParentPath().getLeaf() instanceof CaseTree))) {
					path = path.getParentPath();
				}
				if (path != null && !statements.isEmpty()) {
					this.replace(path.getLeaf(), source.substring(this.start(statements.get(0)), this.end(statements.get(statements.size() - 1))));
				}
			}

			private void simplifications(TreePath path) {
				Tree tree = path.getLeaf();
				Tree parent = path.getParentPath().getLeaf();
				if (!REPLACEABLE.contains(tree.getKind()) || parent instanceof ExpressionStatementTree || parent instanceof CaseTree) {
					return;
				}
				boolean target = parent instanceof AssignmentTree assignment && assignment.getVariable() == tree
					|| parent instanceof CompoundAssignmentTree compound && compound.getVariable() == tree
					|| parent instanceof UnaryTree unary && isIncrement(unary);
				if (target) {
					return;
				}
				if (tree instanceof IdentifierTree || tree instanceof MemberSelectTree) {
					Element element = parsed.trees().getElement(path);
					// only variables: a type name like String in String.valueOf has a type too
					if (element == null || !element.getKind().isVariable()) {
						return;
					}
				}
				String literal = literal(parsed.trees().getTypeMirror(path));
				if (literal != null) {
					this.replace(tree, literal);
				}
				// or one of its parts, when that has a fitting type
				switch (tree) {
					case ConditionalExpressionTree conditional -> {
						this.replace(tree, this.text(conditional.getTrueExpression()));
						this.replace(tree, this.text(conditional.getFalseExpression()));
					}
					case BinaryTree binary -> {
						this.replace(tree, this.text(binary.getLeftOperand()));
						this.replace(tree, this.text(binary.getRightOperand()));
					}
					case SwitchExpressionTree switchTree -> {
						for (CaseTree caseTree : switchTree.getCases()) {
							if (caseTree.getBody() instanceof ExpressionTree arm) {
								this.replace(tree, this.text(arm));
							}
						}
					}
					case UnaryTree unary when !isIncrement(unary) -> this.replace(tree, this.text(unary.getExpression()));
					case ParenthesizedTree parenthesized -> this.replace(tree, this.text(parenthesized.getExpression()));
					case TypeCastTree cast -> this.replace(tree, this.text(cast.getExpression()));
					default -> {
					}
				}
			}

			private boolean parentIsStatementList(BlockTree block) {
				Tree parent = this.getCurrentPath() == null ? null : this.getCurrentPath().getLeaf();
				return parent instanceof BlockTree || parent instanceof CaseTree;
			}

			private void replace(Tree tree, String replacement) {
				edits.add(new Edit(this.start(tree), this.end(tree), replacement));
			}

			private String text(Tree tree) {
				return source.substring(this.start(tree), this.end(tree));
			}

			private int start(Tree tree) {
				return (int) positions.getStartPosition(parsed.unit(), tree);
			}

			private int end(Tree tree) {
				return (int) positions.getEndPosition(parsed.unit(), tree);
			}
		}.scan(parsed.unit(), null);

		// biggest first, they remove the most per check
		edits.removeIf(edit -> edit.start < 0 || edit.end <= edit.start || edit.removed() <= 0);
		edits.sort(Comparator.comparingInt(Edit::removed).reversed());
		return edits;
	}

	private static boolean isIncrement(UnaryTree unary) {
		return switch (unary.getKind()) {
			case POSTFIX_INCREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, PREFIX_DECREMENT -> true;
			default -> false;
		};
	}

	private static String literal(TypeMirror type) {
		if (type == null) {
			return null;
		}
		if (type.getKind() == TypeKind.DECLARED && type.toString().equals("java.lang.String")) {
			return "\"\"";
		}
		return switch (type.getKind()) {
			case BOOLEAN -> "false";
			case BYTE -> "(byte) 0";
			case SHORT -> "(short) 0";
			case CHAR -> "'a'";
			case INT -> "0";
			case LONG -> "0L";
			case FLOAT -> "0F";
			case DOUBLE -> "0.0";
			case DECLARED, ARRAY, TYPEVAR -> "null";
			default -> null;
		};
	}
}
