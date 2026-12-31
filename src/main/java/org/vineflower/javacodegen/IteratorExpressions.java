package org.vineflower.javacodegen;

import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.InstanceMethodInvocationExpression;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.IterableType;
import org.vineflower.javacodegen.types.ListType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Creates iterators and finds the values that a for-each can iterate over, also those of generated classes.
 */
final class IteratorExpressions {
	private final ExpressionCreator expressions;
	private final ClassExpressions classes;
	private final TypeCreator types;
	private final Creator creator;

	IteratorExpressions(ExpressionCreator expressions, ClassExpressions classes, TypeCreator types, Creator creator) {
		this.expressions = expressions;
		this.classes = classes;
		this.types = types;
		this.creator = creator;
	}

	/**
	 * Every way to create this iterator, always at least one.
	 */
	List<Supplier<Expression>> iterators(IterableType type, VarsEntry vars, int depth) {
		List<Supplier<Expression>> out = new ArrayList<>();
		ListType list = new ListType(type.element());
		out.add(() -> iterator(this.expressions.createUntyped(list, vars, depth - 1), type.element()));
		List<Var> lists = ExpressionCreator.readable(vars, list::equals);
		if (!lists.isEmpty()) {
			out.add(() -> iterator(this.expressions.read(this.expressions.pick(lists)), type.element()));
		}
		for (Var iterable : ExpressionCreator.readable(vars, t -> t instanceof ClassType && this.canIterate(t, true) && type.element().equals(elementOf(t, true)))) {
			out.add(() -> this.expressions.read(iterable));
		}
		if (depth > 0) {
			this.instances(type, vars, depth).forEach(out::add);
		}
		return out;
	}

	static Expression iterator(Expression iterable, Type element) {
		return new InstanceMethodInvocationExpression(iterable, NestedClass.ITERATOR, List.of(), IterableType.iterator(element));
	}

	static Expression next(Expression iterator) {
		return new InstanceMethodInvocationExpression(iterator, NestedClass.NEXT, List.of(), ((IterableType) iterator.type()).element());
	}

	static Expression hasNext(Expression iterator) {
		return new InstanceMethodInvocationExpression(iterator, NestedClass.HAS_NEXT, List.of(), PrimitiveTypes.BOOLEAN);
	}

	/**
	 * Instances of the generated classes that are this iterator.
	 */
	private List<Supplier<Expression>> instances(IterableType type, VarsEntry vars, int depth) {
		List<Supplier<Expression>> out = new ArrayList<>();
		for (ClassType created : this.classes.creatable()) {
			Type element = elementOf(created, true);
			Map<TypeVariable, Type> values = new HashMap<>();
			if (element == null || !this.canIterate(created, true) || !this.classes.matches(created, element, type.element(), values)) {
				continue;
			}
			ClassType instance = (ClassType) TypeVariable.substitute(created, values);
			List<MethodInstance> constructors = this.classes.constructors(instance, vars);
			if (!constructors.isEmpty()) {
				out.add(() -> this.classes.create(instance, constructors, vars, depth, false));
			}
		}
		return out;
	}

	/**
	 * A value of a generated type for a for-each, and what its elements have as their type.
	 */
	record Iterated(Supplier<Expression> value, Type element) {
	}

	List<Iterated> iterables(VarsEntry vars) {
		List<Iterated> out = new ArrayList<>();
		for (Var var : ExpressionCreator.readable(vars, type -> this.canIterate(type, false))) {
			out.add(new Iterated(() -> this.expressions.read(var), elementOf(var.type(), false)));
		}
		for (ClassType declared : this.classes.creatable()) {
			ClassType type = this.types.withTypeArguments(declared);
			if (this.canIterate(type, false) && !this.classes.constructors(type, vars).isEmpty()) {
				out.add(new Iterated(() -> this.expressions.createInstance(type, vars), elementOf(type, false)));
			}
		}
		for (RecordType declared : this.creator.records()) {
			RecordType type = this.types.withTypeArguments(declared);
			if (this.canIterate(type, false)) {
				out.add(new Iterated(() -> this.expressions.createRecordInstance(type, vars), elementOf(type, false)));
			}
		}
		return out;
	}

	/**
	 * Whether code here can use every method that a loop over this type calls.
	 */
	private boolean canIterate(Type type, boolean iterator) {
		return !this.creator.isIsolated() && elementOf(type, iterator) != null
			&& this.creator.canCallAll(ClassType.of(type), iterator ? List.of(NestedClass.HAS_NEXT, NestedClass.NEXT) : List.of(NestedClass.ITERATOR));
	}

	private static Type elementOf(Type type, boolean iterator) {
		return ClassType.of(type) instanceof ClassType declared ? declared.elementAs(iterator) : null;
	}
}
