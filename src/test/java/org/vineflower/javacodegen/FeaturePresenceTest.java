package org.vineflower.javacodegen;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BindingPatternTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.GeneratorConfig;

import javax.lang.model.element.Modifier;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC10: each expression feature shows up in the source when it is weighted up, and that source compiles.
 */
class FeaturePresenceTest {
	private static final int SEEDS = 60;

	static Stream<Arguments> features() {
		return Stream.of(
			Arguments.of(Feature.DO_WHILE, has(Tree.Kind.DO_WHILE_LOOP)),
			Arguments.of(Feature.ASSERT, has(Tree.Kind.ASSERT)),
			Arguments.of(Feature.VAR, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.VARIABLE).stream()
				.anyMatch(p -> p.getParentPath().getLeaf().getKind() == Tree.Kind.BLOCK && ((VariableTree) p.getLeaf()).getType() == null)),
			Arguments.of(Feature.FINAL, (Predicate<CompilationUnitTree>) FeaturePresenceTest::initializesFinalLater),
			// a local, as its scope is a block, that hides a field
			Arguments.of(Feature.NAME_REUSED, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.VARIABLE).stream()
				.anyMatch(p -> p.getParentPath().getLeaf().getKind() == Tree.Kind.BLOCK && ((VariableTree) p.getLeaf()).getName().toString().startsWith("field"))),
			Arguments.of(Feature.FIELD_QUALIFIED, has(Tree.Kind.MEMBER_SELECT, "this\\.field\\d")),
			Arguments.of(Feature.INSTANCEOF_SCOPE, (Predicate<CompilationUnitTree>) FeaturePresenceTest::usesBindingInStatement),
			Arguments.of(Feature.ARRAY_INITIALIZER, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.NEW_ARRAY).stream()
				.anyMatch(p -> ((NewArrayTree) p.getLeaf()).getInitializers() != null)),
			Arguments.of(Feature.CLASS, has(Tree.Kind.NEW_CLASS, "new Class\\d.*")),
			Arguments.of(Feature.CLASS_EXTENDS, nestedClass(type -> type.getExtendsClause() != null)),
			Arguments.of(Feature.CLASS_OVERRIDE, (Predicate<CompilationUnitTree>) FeaturePresenceTest::hasOverride),
			Arguments.of(Feature.CLASS_ABSTRACT, nestedClass(type -> type.getMembers().stream()
				.anyMatch(member -> member instanceof MethodTree method && method.getModifiers().getFlags().contains(Modifier.ABSTRACT)))),
			Arguments.of(Feature.CLASS_INNER, nestedClass(type -> !type.getModifiers().getFlags().contains(Modifier.STATIC))),
			// used by the code, rather than only declared
			Arguments.of(Feature.COMPARABLE, has(Tree.Kind.METHOD_INVOCATION, "(?s)((vvv|field)\\d+|this)\\.compareTo\\(.*")),
			Arguments.of(Feature.FOREACH_ITERABLE, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.ENHANCED_FOR_LOOP).stream()
				.anyMatch(p -> ((EnhancedForLoopTree) p.getLeaf()).getExpression().toString().matches("(?s)(.*\\.)?new (Class|Interface|Record).*"))),
			Arguments.of(Feature.ITERABLE, nestedClass(type -> type.getImplementsClause().toString().contains("Iterable<"))),
			Arguments.of(Feature.ITERATOR, has(Tree.Kind.METHOD_INVOCATION, "(vvv|field)\\d+\\.next\\(\\)")),
			Arguments.of(Feature.FOR_ITERATOR, has(Tree.Kind.FOR_LOOP, "(?s)for \\(.*Iterator<.*\\.hasNext\\(\\).*")),
			Arguments.of(Feature.CLASS_NESTED, has(Tree.Kind.NEW_CLASS, "(?s)new (Class|Interface)\\d\\.Class\\d.*")),
			Arguments.of(Feature.CLASS_FIELD, has(Tree.Kind.MEMBER_SELECT, "(vvv|field)\\d+\\.field\\d")),
			Arguments.of(Feature.CLASS_CONSTRUCTOR, has(Tree.Kind.METHOD_INVOCATION, "this\\(.*")),
			Arguments.of(Feature.CLASS_METHOD, has(Tree.Kind.METHOD_INVOCATION, "(?s)(vvv|field)\\d+\\.method\\d.*")),
			Arguments.of(Feature.CLASS_PRIVATE, nestedClass(type -> type.getMembers().stream()
				.anyMatch(member -> member instanceof MethodTree method && method.getModifiers().getFlags().contains(Modifier.PRIVATE)))),
			Arguments.of(Feature.CLASS_STATIC, has(Tree.Kind.MEMBER_SELECT, "Class\\d\\.(<.*>)?static\\d")),
			Arguments.of(Feature.CLASS_STATIC_BLOCK, nestedClass(type -> type.getMembers().stream()
				.anyMatch(member -> member instanceof BlockTree block && block.isStatic()))),
			Arguments.of(Feature.CLASS_GENERIC, nestedClass(type -> !type.getTypeParameters().isEmpty())),
			Arguments.of(Feature.LOCAL_CLASS, isLocal(Tree.Kind.CLASS)),
			Arguments.of(Feature.LOCAL_CLASS_CREATED, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.CLASS).stream()
				.anyMatch(p -> p.getParentPath().getLeaf() instanceof BlockTree block && block.getStatements().stream()
					.anyMatch(statement -> statement.toString().startsWith("new " + ((ClassTree) p.getLeaf()).getSimpleName())))),
			Arguments.of(Feature.LOCAL_RECORD, isLocal(Tree.Kind.RECORD)),
			Arguments.of(Feature.LOCAL_ENUM, isLocal(Tree.Kind.ENUM)),
			Arguments.of(Feature.LOCAL_INTERFACE, isLocal(Tree.Kind.INTERFACE)),
			Arguments.of(Feature.INTERFACE, isImplementedByLambda()),
			// used by the code, rather than only declared
			Arguments.of(Feature.INTERFACE_METHOD, has(Tree.Kind.METHOD_INVOCATION, "(?s).*\\brun\\d_\\d\\(.*")),
			Arguments.of(Feature.INTERFACE_DEFAULT, has(Tree.Kind.MEMBER_SELECT, "Interface\\d\\.super\\.run\\d_\\d")),
			Arguments.of(Feature.INTERFACE_CONSTANT, has(Tree.Kind.MEMBER_SELECT, "Interface\\d\\.VALUE\\d_\\d")),
			Arguments.of(Feature.INTERFACE_STATIC, has(Tree.Kind.MEMBER_SELECT, "Interface\\d\\.(<.*>)?method\\d")),
			Arguments.of(Feature.INTERFACE_GENERIC, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.INTERFACE).stream()
				.anyMatch(p -> !((ClassTree) p.getLeaf()).getTypeParameters().isEmpty())),
			Arguments.of(Feature.INTERFACE_IMPLEMENTED, nestedClass(type -> !type.getImplementsClause().isEmpty())),
			Arguments.of(Feature.INTERFACE_IMPLEMENTED, implementsInterface(Tree.Kind.RECORD)),
			Arguments.of(Feature.INTERFACE_IMPLEMENTED, implementsInterface(Tree.Kind.ENUM)),
			// used by the code, rather than only declared
			Arguments.of(Feature.CONSTANT, has(Tree.Kind.VARIABLE, "(?s)(\\w+ )?static final \\w+ (field|static)\\d+ = .*(field|static)\\d+.*")),
			Arguments.of(Feature.SWITCH_CONSTANT, has(Tree.Kind.CASE, "(?s)case \\(*field\\d+.*")),
			Arguments.of(Feature.FIELD, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.IDENTIFIER).stream()
				.anyMatch(p -> p.getLeaf().toString().startsWith("field"))),
			Arguments.of(Feature.METHOD_VARARGS, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.METHOD).stream()
				.anyMatch(p -> p.getLeaf().toString().contains("... vvv"))),
			Arguments.of(Feature.CALL, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.METHOD_INVOCATION).stream()
				.anyMatch(p -> ((MethodInvocationTree) p.getLeaf()).getMethodSelect().toString().startsWith("method"))),
			Arguments.of(Feature.RECURSION, has(Tree.Kind.IF, "(?s)if \\(depth <=? [01]\\).*")),
			Arguments.of(Feature.RECURSION_CALL, has(Tree.Kind.METHOD_INVOCATION, "(?s).*(method|static)\\d\\(([^()]*, )?depth [-/] [12].*")),
			Arguments.of(Feature.INLINE_ASSIGN, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.ASSIGNMENT).stream()
				.anyMatch(p -> p.getParentPath().getLeaf().getKind() != Tree.Kind.EXPRESSION_STATEMENT)),
			// used by the code, rather than only declared
			Arguments.of(Feature.ENUM, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.MEMBER_SELECT).stream()
				.anyMatch(p -> p.getLeaf().toString().matches("Enum\\d\\.[A-E]"))),
			Arguments.of(Feature.ENUM_METHOD, has(Tree.Kind.METHOD_INVOCATION, "(?s).*\\bcall\\d\\(.*")),
			Arguments.of(Feature.ENUM_BODY, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.NEW_CLASS).stream()
				.anyMatch(p -> ((NewClassTree) p.getLeaf()).getClassBody() != null && p.getParentPath().getLeaf().getKind() == Tree.Kind.VARIABLE
					&& p.getParentPath().getParentPath().getLeaf().getKind() == Tree.Kind.ENUM)),
			Arguments.of(Feature.ENUM_FIELD, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.MEMBER_SELECT).stream()
				.anyMatch(p -> p.getLeaf().toString().matches("((vvv|field)\\d+|Enum\\d\\.[A-E])\\.value\\d"))),
			Arguments.of(Feature.SWITCH_EXPRESSION_EXHAUSTIVE, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.SWITCH_EXPRESSION).stream()
				.anyMatch(p -> ((SwitchExpressionTree) p.getLeaf()).getCases().stream().noneMatch(c -> c.toString().startsWith("default")))),
			Arguments.of(Feature.RECORD, has(Tree.Kind.RECORD)),
			Arguments.of(Feature.SEALED, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.SWITCH).stream()
				.anyMatch(p -> SourceTrees.find(unit, Tree.Kind.VARIABLE).stream().map(v -> (VariableTree) v.getLeaf())
					.anyMatch(v -> "Sealed1".equals(String.valueOf(v.getType())) && ((SwitchTree) p.getLeaf()).getExpression().toString().equals("(" + v.getName() + ")")))),
			Arguments.of(Feature.SEALED_METHOD, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.METHOD_INVOCATION).stream()
				.anyMatch(p -> ((MethodInvocationTree) p.getLeaf()).getMethodSelect().toString().endsWith(".value"))),
			Arguments.of(Feature.SEALED_GENERIC, has(Tree.Kind.SWITCH_EXPRESSION, "(?s)switch \\(\\(Sealed2<.*")),
			Arguments.of(Feature.RECORD_PATTERN, has(Tree.Kind.DECONSTRUCTION_PATTERN)),
			Arguments.of(Feature.OBJECT_METHOD, nestedClass(type -> type.getMembers().stream().anyMatch(member -> member.toString().contains("boolean equals(Object ")))),
			// of an instance, rather than of a primitive
			Arguments.of(Feature.OBJECT_TEXT, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.VARIABLE).stream().map(p -> (VariableTree) p.getLeaf())
				.anyMatch(v -> String.valueOf(v.getType()).matches("(Class|Record|Enum)\\d.*") && unit.toString().contains("String.valueOf(" + v.getName() + ")"))),
			Arguments.of(Feature.NUMBER, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.VARIABLE).stream()
				.map(p -> (VariableTree) p.getLeaf())
				.anyMatch(v -> v.getInitializer() != null && "Number".equals(String.valueOf(v.getType())))),
			Arguments.of(Feature.SYNC_VALUE, has(Tree.Kind.SYNCHRONIZED, "(?s)synchronized \\((vvv|field)\\d.*")),
			Arguments.of(Feature.LITERAL_SPECIAL, has(Tree.Kind.MEMBER_SELECT, "(Float|Double)\\.NaN")),
			Arguments.of(Feature.TEXT_BLOCK, (Predicate<CompilationUnitTree>) FeaturePresenceTest::hasTextBlock),
			Arguments.of(Feature.STRING_CALL, has(Tree.Kind.METHOD_INVOCATION, "(?s).*\\.charAt\\([^()]*\\)")),
			Arguments.of(Feature.STRING_BUILDER, has(Tree.Kind.NEW_CLASS, "(?s)new StringBuilder.*")),
			Arguments.of(Feature.ARRAY_DIMENSIONS, has(Tree.Kind.NEW_ARRAY, "(?s)new \\w+\\[[^\\]]+\\]\\[\\d.*")),
			Arguments.of(Feature.ARRAY_LENGTH, has(Tree.Kind.MEMBER_SELECT, "(?s).*\\.length")),
			Arguments.of(Feature.ARRAY_CLONE, has(Tree.Kind.METHOD_INVOCATION, "(?s).*\\.clone\\(\\)")),
			Arguments.of(Feature.CLASS_LITERAL, has(Tree.Kind.MEMBER_SELECT, "(?s).*\\.class")),
			Arguments.of(Feature.LIBRARY_CALL, has(Tree.Kind.METHOD_INVOCATION, "(?s)Math\\.(max|min)\\(.*")),
			Arguments.of(Feature.STREAM, has(Tree.Kind.METHOD_INVOCATION, "(?s).*\\.<\\w+>map(ToObj)?\\(.*")),
			Arguments.of(Feature.TERNARY, has(Tree.Kind.CONDITIONAL_EXPRESSION)),
			Arguments.of(Feature.CAST, has(Tree.Kind.TYPE_CAST)),
			Arguments.of(Feature.CAST_INTERSECTION, has(Tree.Kind.INTERSECTION_TYPE)),
			Arguments.of(Feature.INSTANCEOF, has(Tree.Kind.INSTANCE_OF)),
			Arguments.of(Feature.INSTANCEOF_PATTERN, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.INSTANCE_OF).stream()
				.anyMatch(p -> ((InstanceOfTree) p.getLeaf()).getPattern() != null)),
			Arguments.of(Feature.SWITCH_EXPRESSION, has(Tree.Kind.SWITCH_EXPRESSION)),
			Arguments.of(Feature.SWITCH_EXPRESSION_BLOCK, has(Tree.Kind.YIELD)),
			Arguments.of(Feature.LAMBDA, (Predicate<CompilationUnitTree>) FeaturePresenceTest::hasCapturingLambda),
			// used by the code, rather than only declared
			Arguments.of(Feature.FUNCTIONAL, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.METHOD_INVOCATION).stream()
				.anyMatch(p -> ((MethodInvocationTree) p.getLeaf()).getMethodSelect().toString().matches("(vvv|field)\\d+\\.(run|test|getAs\\w+|applyAs\\w+)"))),
			Arguments.of(Feature.LAMBDA_VALUE, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.LAMBDA_EXPRESSION).stream()
				.anyMatch(p -> p.getParentPath().getLeaf().getKind() == Tree.Kind.VARIABLE)),
			Arguments.of(Feature.METHOD_REFERENCE, has(Tree.Kind.MEMBER_REFERENCE)),
			Arguments.of(Feature.ANONYMOUS, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.NEW_CLASS).stream()
				.anyMatch(p -> isAnonymous(p) && p.getParentPath().getLeaf().getKind() == Tree.Kind.VARIABLE)),
			// that uses what it inherits
			Arguments.of(Feature.ANONYMOUS_SUBCLASS, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.NEW_CLASS).stream()
				.anyMatch(p -> isAnonymous(p) && p.getLeaf().toString().matches("(?s)new Class\\d.*super\\.method\\d.*"))),
			Arguments.of(Feature.ANONYMOUS_CALL, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.NEW_CLASS).stream()
				.anyMatch(p -> isAnonymous(p) && p.getParentPath().getParentPath().getLeaf().getKind() == Tree.Kind.MEMBER_SELECT)),
			Arguments.of(Feature.ANONYMOUS_FIELD, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.NEW_CLASS).stream()
				.anyMatch(p -> isAnonymous(p) && ((NewClassTree) p.getLeaf()).getClassBody().getMembers().stream().anyMatch(VariableTree.class::isInstance))),
			// used by the code, rather than only declared
			Arguments.of(Feature.ANONYMOUS_METHOD, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.METHOD_INVOCATION).stream()
				.anyMatch(p -> ((MethodInvocationTree) p.getLeaf()).getMethodSelect().toString().startsWith("own"))),
			Arguments.of(Feature.GENERIC, has(Tree.Kind.PARAMETERIZED_TYPE)),
			Arguments.of(Feature.METHOD_GENERIC, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.METHOD).stream()
				.anyMatch(p -> !((MethodTree) p.getLeaf()).getTypeParameters().isEmpty())),
			Arguments.of(Feature.METHOD_OVERLOAD, (Predicate<CompilationUnitTree>) unit -> {
				List<String> names = SourceTrees.find(unit, Tree.Kind.METHOD).stream().map(p -> ((MethodTree) p.getLeaf()).getName().toString())
					.filter(name -> name.startsWith("method")).toList();
				return Set.copyOf(names).size() < names.size();
			}),
			Arguments.of(Feature.RECORD_GENERIC, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.RECORD).stream()
				.anyMatch(p -> !((ClassTree) p.getLeaf()).getTypeParameters().isEmpty())),
			Arguments.of(Feature.RECORD_CONSTRUCTOR, recordWith(method -> method.getReturnType() == null)),
			Arguments.of(Feature.RECORD_ACCESSOR, recordWith(method -> method.getName().toString().startsWith("part"))),
			Arguments.of(Feature.RECORD_METHOD, recordWith(method -> method.getModifiers().getFlags().contains(Modifier.STATIC))),
			Arguments.of(Feature.GENERIC_BOUND, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.TYPE_PARAMETER).stream()
				.anyMatch(p -> !((TypeParameterTree) p.getLeaf()).getBounds().isEmpty())),
			Arguments.of(Feature.GENERIC_WILDCARD, (Predicate<CompilationUnitTree>) unit -> Stream.of(Tree.Kind.EXTENDS_WILDCARD, Tree.Kind.SUPER_WILDCARD)
				.anyMatch(kind -> !SourceTrees.find(unit, kind).isEmpty())),
			Arguments.of(Feature.CALL_INFERRED, (Predicate<CompilationUnitTree>) FeaturePresenceTest::hasInferredCall),
			Arguments.of(Feature.LIST_CALL, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.METHOD_INVOCATION).stream()
				.anyMatch(p -> ((MethodInvocationTree) p.getLeaf()).getMethodSelect().toString().matches("(vvv|field)\\d+\\.(add|set|remove|forEach|removeIf)"))),
			Arguments.of(Feature.FOREACH_LIST, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.ENHANCED_FOR_LOOP).stream()
				.anyMatch(p -> ((EnhancedForLoopTree) p.getLeaf()).getExpression().toString().startsWith("new ArrayList<"))),
			Arguments.of(Feature.MAP, has(Tree.Kind.VARIABLE, "(?s)Map<.*")),
			Arguments.of(Feature.MAP_CALL, has(Tree.Kind.METHOD_INVOCATION, "(?s)(vvv|field)\\d+\\.(merge|computeIfAbsent|getOrDefault)\\(.*")),
			Arguments.of(Feature.FOREACH_MAP, has(Tree.Kind.ENHANCED_FOR_LOOP, "(?s)for \\(.*\\.entrySet\\(\\)\\) .*")),
			Arguments.of(Feature.OPTIONAL, has(Tree.Kind.VARIABLE, "(?s)Optional<.*")),
			Arguments.of(Feature.OPTIONAL_CALL, has(Tree.Kind.METHOD_INVOCATION, "(?s)(vvv|field)\\d+\\.<.*>(map|flatMap)\\(.*")),
			Arguments.of(Feature.RUN_LAMBDA, has(Tree.Kind.LAMBDA_EXPRESSION)),
			Arguments.of(Feature.EXCEPTION, has(Tree.Kind.MEMBER_SELECT, "vvv\\d+\\.getMessage")),
			Arguments.of(Feature.EXCEPTION_USED, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.CATCH).stream()
				.anyMatch(p -> ((CatchTree) p.getLeaf()).getParameter().getType().toString().startsWith("Class"))),
			Arguments.of(Feature.EXCEPTION_CHECKED, has(Tree.Kind.THROW, "(?s)throw new (CloneNotSupported|Interrupted|ClassNotFound)Exception.*")),
			Arguments.of(Feature.METHOD_THROWS, (Predicate<CompilationUnitTree>) FeaturePresenceTest::catchesDeclared),
			Arguments.of(Feature.THROW_VARIABLE, has(Tree.Kind.THROW, "(?s)throw vvv\\d+;.*")),
			Arguments.of(Feature.CLOSEABLE, isResource(resource -> resource instanceof VariableTree variable && variable.getType() != null
				&& variable.getType().toString().matches("(?s)(Class|Interface)\\d.*"))),
			Arguments.of(Feature.TRY_RESOURCE_EXTRA, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.TRY).stream()
				.anyMatch(p -> ((TryTree) p.getLeaf()).getResources().size() == 3)),
			Arguments.of(Feature.TRY_RESOURCE_VARIABLE, isResource(resource -> !(resource instanceof VariableTree))),
			Arguments.of(Feature.CATCH_MULTI, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.CATCH).stream()
				.anyMatch(p -> ((CatchTree) p.getLeaf()).getParameter().getType().getKind() == Tree.Kind.UNION_TYPE)),
			Arguments.of(Feature.CATCH_EXTRA, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.TRY).stream()
				.anyMatch(p -> ((TryTree) p.getLeaf()).getCatches().size() >= 3)),
			Arguments.of(Feature.CATCH_THROWABLE, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.CATCH).stream()
				.anyMatch(p -> ((CatchTree) p.getLeaf()).getParameter().getType().toString().equals("Throwable"))),
			Arguments.of(Feature.BOXED, (Predicate<CompilationUnitTree>) unit -> SourceTrees.find(unit, Tree.Kind.VARIABLE).stream()
				.anyMatch(p -> p.getParentPath().getLeaf().getKind() == Tree.Kind.BLOCK
					&& "Integer".equals(String.valueOf(((VariableTree) p.getLeaf()).getType()))))
		);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("features")
	void isGenerated(Feature feature, Predicate<CompilationUnitTree> present) {
		GeneratorConfig config = boosted(feature);
		// features that depend on a parent feature need the parent too
		if (feature == Feature.INSTANCEOF_PATTERN) {
			config = config.withWeight(Feature.INSTANCEOF, 3);
		} else if (feature == Feature.INSTANCEOF_SCOPE) {
			config = config.withWeight(Feature.INSTANCEOF, 5).withWeight(Feature.INSTANCEOF_PATTERN, 20);
		} else if (feature == Feature.SWITCH_EXPRESSION_BLOCK) {
			config = config.withWeight(Feature.SWITCH_EXPRESSION, 2);
		} else if (feature == Feature.SEALED) {
			config = config.withWeight(Feature.SWITCH, 5).withWeight(Feature.SWITCH_PATTERN, 5);
		} else if (feature == Feature.CONSTANT) {
			config = config.withWeight(Feature.FIELD, 8);
		} else if (feature == Feature.SWITCH_CONSTANT) {
			config = config.withWeight(Feature.CONSTANT, 2).withWeight(Feature.FIELD, 5).withWeight(Feature.SWITCH, 5);
		} else if (feature == Feature.OBJECT_METHOD || feature == Feature.OBJECT_TEXT) {
			config = config.withWeight(Feature.CLASS, 5).withWeight(Feature.RECORD, 5).withWeight(Feature.ENUM, 5).withWeight(Feature.OBJECT_METHOD, 3);
		} else if (feature == Feature.COMPARABLE) {
			config = config.withWeight(Feature.CLASS, 20).withWeight(Feature.CALL, 5);
		} else if (List.of(Feature.ITERABLE, Feature.ITERATOR, Feature.FOR_ITERATOR, Feature.FOREACH_ITERABLE).contains(feature)) {
			config = config.withWeight(Feature.GENERIC, 1).withWeight(Feature.CLASS, 5).withWeight(Feature.ITERABLE, 2).withWeight(Feature.FOREACH, 5).withWeight(Feature.FOR, 5);
		} else if (feature == Feature.SEALED_GENERIC) {
			config = config.withWeight(Feature.GENERIC, 1).withWeight(Feature.SWITCH_EXPRESSION, 2);
		} else if (feature == Feature.SEALED_METHOD) {
			config = config.withWeight(Feature.SEALED, 5);
		} else if (feature == Feature.ENUM_FIELD || feature == Feature.ENUM_METHOD || feature == Feature.ENUM_BODY) {
			config = config.withWeight(Feature.ENUM, 5);
		} else if (feature == Feature.LOCAL_CLASS_CREATED) {
			config = config.withWeight(Feature.LOCAL_CLASS, 0.5);
		} else if (feature == Feature.SWITCH_EXPRESSION_EXHAUSTIVE) {
			config = config.withWeight(Feature.ENUM, 5).withWeight(Feature.SWITCH_EXPRESSION, 2);
		} else if (feature == Feature.RECORD_PATTERN) {
			config = config.withWeight(Feature.RECORD, 5).withWeight(Feature.INSTANCEOF, 2);
		} else if (feature == Feature.METHOD_VARARGS) {
			config = config.withWeight(Feature.METHOD, 5);
		} else if (feature == Feature.LAMBDA_VALUE || feature == Feature.METHOD_REFERENCE) {
			config = config.withWeight(Feature.FUNCTIONAL, 1);
		} else if (feature == Feature.ANONYMOUS) {
			config = config.withWeight(Feature.FUNCTIONAL, 1);
		} else if (feature == Feature.ANONYMOUS_SUBCLASS) {
			config = config.withWeight(Feature.CLASS, 20).withWeight(Feature.CLASS_METHOD, 5).withWeight(Feature.CALL, 5);
		} else if (feature == Feature.ANONYMOUS_FIELD || feature == Feature.ANONYMOUS_METHOD) {
			config = config.withWeight(Feature.ANONYMOUS_CALL, 2).withWeight(Feature.CALL, 5);
		} else if (feature.key().startsWith("class.")) {
			config = config.withWeight(Feature.CLASS, 5);
			if (feature == Feature.CLASS_OVERRIDE || feature == Feature.CLASS_ABSTRACT) {
				config = config.withWeight(Feature.CLASS_EXTENDS, 10).withWeight(Feature.CLASS_METHOD, 3);
			}
		} else if (feature.key().startsWith("interface")) {
			config = config.withWeight(Feature.INTERFACE, 20).withWeight(Feature.CALL, 5);
			if (feature == Feature.INTERFACE) {
				config = config.withWeight(Feature.LAMBDA_VALUE, 20);
			} else if (feature == Feature.INTERFACE_DEFAULT) {
				config = config.withWeight(Feature.INTERFACE_IMPLEMENTED, 20).withWeight(Feature.INTERFACE_METHOD, 20).withWeight(Feature.CLASS, 20).withWeight(Feature.CLASS_METHOD, 20);
			} else if (feature == Feature.INTERFACE_IMPLEMENTED) {
				config = config.withWeight(Feature.RECORD, 5).withWeight(Feature.ENUM, 5);
			}
		} else if (feature == Feature.METHOD_GENERIC || feature == Feature.METHOD_OVERLOAD) {
			config = config.withWeight(Feature.METHOD, 5);
		} else if (feature == Feature.GENERIC_BOUND) {
			config = config.withWeight(Feature.METHOD, 5).withWeight(Feature.METHOD_GENERIC, 20);
		} else if (feature == Feature.GENERIC_WILDCARD) {
			config = config.withWeight(Feature.GENERIC, 1);
		} else if (feature == Feature.RECORD_GENERIC || feature == Feature.RECORD_CONSTRUCTOR || feature == Feature.RECORD_ACCESSOR || feature == Feature.RECORD_METHOD) {
			config = config.withWeight(Feature.RECORD, 5);
		} else if (feature == Feature.CALL_INFERRED) {
			config = config.withWeight(Feature.METHOD, 5).withWeight(Feature.METHOD_GENERIC, 20).withWeight(Feature.CALL, 10);
		} else if (feature == Feature.LIST_CALL) {
			config = config.withWeight(Feature.GENERIC, 1);
		} else if (feature == Feature.MAP_CALL || feature == Feature.FOREACH_MAP) {
			config = config.withWeight(Feature.GENERIC, 1).withWeight(Feature.MAP, 1).withWeight(Feature.FOREACH, 10);
		} else if (feature == Feature.OPTIONAL_CALL) {
			config = config.withWeight(Feature.GENERIC, 1).withWeight(Feature.OPTIONAL, 1);
		} else if (feature == Feature.RECURSION || feature == Feature.RECURSION_CALL) {
			config = config.withWeight(Feature.METHOD, 5).withWeight(Feature.RECURSION, 1);
		} else if (feature == Feature.FOREACH_LIST) {
			config = config.withWeight(Feature.FOREACH, 10);
		} else if (feature == Feature.EXCEPTION_USED) {
			config = config.withWeight(Feature.EXCEPTION, 20).withWeight(Feature.CLASS, 20).withWeight(Feature.CATCH_EXTRA, 3);
		} else if (feature == Feature.CLOSEABLE || feature == Feature.EXCEPTION) {
			config = config.withWeight(Feature.CLASS, 20).withWeight(Feature.TRY_RESOURCE, 5).withWeight(Feature.EXCEPTION_USED, 5).withWeight(Feature.CATCH_EXTRA, 3);
		} else if (feature == Feature.METHOD_THROWS) {
			config = config.withWeight(Feature.METHOD, 5).withWeight(Feature.CALL, 10).withWeight(Feature.TRY, 5).withWeight(Feature.CATCH_EXTRA, 3);
		} else if (feature == Feature.TRY_RESOURCE_EXTRA || feature == Feature.TRY_RESOURCE_VARIABLE) {
			config = config.withWeight(Feature.TRY_RESOURCE, 5);
		} else if (feature == Feature.SYNC_VALUE) {
			config = config.withWeight(Feature.SYNC, 10);
		} else if (feature == Feature.CATCH_MULTI) {
			config = config.withWeight(Feature.CATCH_EXTRA, 3);
		}

		List<GeneratedClass> classes = generateCompiling(feature, config);

		long withFeature = classes.stream().map(SourceTrees::parse).filter(present).count();
		assertTrue(withFeature >= SEEDS / 4, feature + " only in " + withFeature + " of " + SEEDS + " classes");
	}

	@Test
	void everyCompoundOperatorIsGenerated() {
		Set<Tree.Kind> compound = EnumSet.of(
			Tree.Kind.PLUS_ASSIGNMENT, Tree.Kind.MINUS_ASSIGNMENT, Tree.Kind.MULTIPLY_ASSIGNMENT, Tree.Kind.DIVIDE_ASSIGNMENT,
			Tree.Kind.REMAINDER_ASSIGNMENT, Tree.Kind.AND_ASSIGNMENT, Tree.Kind.OR_ASSIGNMENT, Tree.Kind.XOR_ASSIGNMENT,
			Tree.Kind.LEFT_SHIFT_ASSIGNMENT, Tree.Kind.RIGHT_SHIFT_ASSIGNMENT, Tree.Kind.UNSIGNED_RIGHT_SHIFT_ASSIGNMENT);
		Set<Tree.Kind> seen = EnumSet.noneOf(Tree.Kind.class);
		for (GeneratedClass generated : generateCompiling(Feature.COMPOUND_ASSIGN, boosted(Feature.COMPOUND_ASSIGN))) {
			SourceTrees.find(SourceTrees.parse(generated), tree -> compound.contains(tree.getKind()))
				.forEach(path -> seen.add(path.getLeaf().getKind()));
		}
		assertEquals(compound, seen);
	}

	private static Predicate<CompilationUnitTree> has(Tree.Kind kind, String text) {
		return unit -> SourceTrees.find(unit, kind).stream().anyMatch(p -> p.getLeaf().toString().matches(text));
	}

	private static Predicate<CompilationUnitTree> isLocal(Tree.Kind kind) {
		return unit -> SourceTrees.find(unit, kind).stream().anyMatch(p -> p.getParentPath().getLeaf().getKind() == Tree.Kind.BLOCK);
	}

	private static Predicate<CompilationUnitTree> isImplementedByLambda() {
		return unit -> SourceTrees.find(unit, Tree.Kind.TYPE_CAST).stream()
			.anyMatch(p -> p.getLeaf().toString().matches("(?s)\\(Interface\\d(<.*>)?\\)\\(?\\(.*\\) ?->.*"));
	}

	private static Predicate<CompilationUnitTree> implementsInterface(Tree.Kind kind) {
		return unit -> SourceTrees.find(unit, kind).stream()
			.anyMatch(p -> ((ClassTree) p.getLeaf()).getImplementsClause().stream().anyMatch(type -> type.toString().startsWith("Interface")));
	}

	private static Predicate<CompilationUnitTree> isResource(Predicate<Tree> filter) {
		return unit -> SourceTrees.find(unit, Tree.Kind.TRY).stream().anyMatch(p -> ((TryTree) p.getLeaf()).getResources().stream().anyMatch(filter));
	}

	private static Predicate<CompilationUnitTree> nestedClass(Predicate<ClassTree> filter) {
		return unit -> SourceTrees.find(unit, Tree.Kind.CLASS).stream().map(p -> (ClassTree) p.getLeaf())
			.anyMatch(type -> type.getSimpleName().toString().startsWith("Class") && filter.test(type));
	}

	private static Predicate<CompilationUnitTree> recordWith(Predicate<MethodTree> filter) {
		return unit -> SourceTrees.find(unit, Tree.Kind.RECORD).stream()
			.flatMap(p -> ((ClassTree) p.getLeaf()).getMembers().stream())
			.anyMatch(member -> member instanceof MethodTree method && filter.test(method));
	}

	private static boolean isAnonymous(TreePath path) {
		return ((NewClassTree) path.getLeaf()).getClassBody() != null;
	}

	private static GeneratorConfig boosted(Feature feature) {
		return GeneratorConfig.defaults()
			.withWeight(feature, feature.group() == Feature.Group.MAYBE ? 20 : feature.defaultWeight() * 20);
	}

	private static List<GeneratedClass> generateCompiling(Feature feature, GeneratorConfig config) {
		List<GeneratedClass> classes = new ArrayList<>();
		for (int i = 0; i < SEEDS; i++) {
			classes.add(GeneratedClass.generate("Feature_" + feature.name() + "_" + i, config, i));
		}
		assertEquals(Map.of(), InMemoryJavac.compile(classes, config.javaVersion(), null));
		return classes;
	}

	private static Predicate<CompilationUnitTree> has(Tree.Kind kind) {
		return unit -> !SourceTrees.find(unit, kind).isEmpty();
	}

	private static boolean hasOverride(CompilationUnitTree unit) {
		Map<String, ClassTree> classes = SourceTrees.find(unit, Tree.Kind.CLASS).stream()
			// local classes of different methods can have the same name
			.filter(p -> p.getParentPath().getLeaf().getKind() == Tree.Kind.CLASS).map(p -> (ClassTree) p.getLeaf())
			.collect(Collectors.toMap(type -> type.getSimpleName().toString(), type -> type));
		return classes.values().stream().filter(type -> type.getExtendsClause() != null).anyMatch(type -> {
			// null for an exception of the library
			ClassTree superclass = classes.get(type.getExtendsClause().toString().replaceAll("<.*", ""));
			Set<String> inherited = superclass == null ? Set.of() : methodNames(superclass);
			return methodNames(type).stream().anyMatch(inherited::contains);
		});
	}

	/**
	 * A catch clause for a checked exception of the library that some method declares.
	 */
	private static boolean catchesDeclared(CompilationUnitTree unit) {
		Set<String> declared = SourceTrees.find(unit, Tree.Kind.METHOD).stream()
			.flatMap(p -> ((MethodTree) p.getLeaf()).getThrows().stream()).map(Tree::toString).filter(type -> !type.equals("Exception")).collect(Collectors.toSet());
		return SourceTrees.find(unit, Tree.Kind.CATCH).stream().anyMatch(p -> declared.contains(((CatchTree) p.getLeaf()).getParameter().getType().toString()));
	}

	private static Set<String> methodNames(ClassTree type) {
		return type.getMembers().stream().filter(MethodTree.class::isInstance).map(member -> ((MethodTree) member).getName().toString())
			.filter(name -> name.startsWith("method")).collect(Collectors.toSet());
	}

	private static boolean hasTextBlock(CompilationUnitTree unit) {
		try {
			return unit.getSourceFile().getCharContent(true).toString().contains("\"\"\"\n");
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static boolean hasInferredCall(CompilationUnitTree unit) {
		Set<String> generic = SourceTrees.find(unit, Tree.Kind.METHOD).stream()
			.map(p -> (MethodTree) p.getLeaf())
			.filter(method -> !method.getTypeParameters().isEmpty())
			.map(method -> method.getName().toString())
			.collect(Collectors.toSet());
		return SourceTrees.find(unit, Tree.Kind.METHOD_INVOCATION).stream()
			.map(p -> (MethodInvocationTree) p.getLeaf())
			.anyMatch(call -> call.getTypeArguments().isEmpty() && generic.contains(call.getMethodSelect().toString()));
	}

	private static boolean initializesFinalLater(CompilationUnitTree unit) {
		Set<String> blank = SourceTrees.find(unit, Tree.Kind.VARIABLE).stream()
			.map(p -> (VariableTree) p.getLeaf())
			.filter(v -> v.getInitializer() == null && v.getModifiers().getFlags().contains(Modifier.FINAL))
			.map(v -> v.getName().toString())
			.collect(Collectors.toSet());
		return SourceTrees.find(unit, Tree.Kind.ASSIGNMENT).stream()
			.anyMatch(p -> blank.contains(((AssignmentTree) p.getLeaf()).getVariable().toString()));
	}

	/**
	 * A pattern variable that is used in another statement than the one that has the pattern in its condition.
	 */
	private static boolean usesBindingInStatement(CompilationUnitTree unit) {
		Set<String> bindings = SourceTrees.find(unit, Tree.Kind.BINDING_PATTERN).stream()
			.map(p -> ((BindingPatternTree) p.getLeaf()).getVariable().getName().toString())
			.collect(Collectors.toSet());
		return SourceTrees.find(unit, Tree.Kind.EXPRESSION_STATEMENT).stream()
			.filter(p -> SourceTrees.findInside(unit, p.getLeaf(), Tree.Kind.BINDING_PATTERN).isEmpty())
			.flatMap(p -> SourceTrees.findInside(unit, p.getLeaf(), Tree.Kind.IDENTIFIER).stream())
			.anyMatch(identifier -> bindings.contains(identifier.toString()));
	}

	/**
	 * A lambda that uses a local declared outside of it. Names are unique, so no attribution is needed.
	 */
	private static boolean hasCapturingLambda(CompilationUnitTree unit) {
		for (TreePath path : SourceTrees.find(unit, Tree.Kind.LAMBDA_EXPRESSION)) {
			LambdaExpressionTree lambda = (LambdaExpressionTree) path.getLeaf();
			Set<String> declaredInside = new HashSet<>();
			SourceTrees.findInside(unit, lambda, Tree.Kind.VARIABLE)
				.forEach(v -> declaredInside.add(((VariableTree) v).getName().toString()));
			for (Tree identifier : SourceTrees.findInside(unit, lambda.getBody(), Tree.Kind.IDENTIFIER)) {
				String name = ((IdentifierTree) identifier).getName().toString();
				if (name.startsWith("vvv") && !declaredInside.contains(name)) {
					return true;
				}
			}
		}
		return false;
	}
}
