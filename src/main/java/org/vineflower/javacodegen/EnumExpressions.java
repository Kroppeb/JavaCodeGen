package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.InstanceMethodInvocationExpression;
import org.vineflower.javacodegen.expression.MethodCallExpression;
import org.vineflower.javacodegen.expression.MethodReferenceExpression;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.FunctionalType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Uses the methods of the enums.
 */
final class EnumExpressions {
	private final ExpressionCreator expressions;
	private final Creator creator;

	EnumExpressions(ExpressionCreator expressions, Creator creator) {
		this.expressions = expressions;
		this.creator = creator;
	}

	/**
	 * Calls on constants, on these variables and in the body of a constant on itself.
	 *
	 * @param filter for the return type, null for void
	 */
	List<Supplier<Expression>> calls(VarsEntry vars, Predicate<@Nullable Type> filter, int depth) {
		List<Supplier<Expression>> out = new ArrayList<>();
		if (this.creator.isIsolated()) {
			return out;
		}
		Predicate<Members.Method> usable = method -> filter.test(method.returnType()) && this.expressions.canCall(method, vars);
		for (EnumMethods declaration : this.creator.enumMethods()) {
			List<Var> instances = instances(vars, declaration.type());
			declaration.callable().stream().filter(usable).forEach(method -> {
				out.add(() -> this.call(this.expressions.createEnumConstant(declaration.type()), method, vars, depth));
				instances.forEach(instance -> out.add(() -> this.call(this.expressions.read(instance), method, vars, depth)));
			});
			NestedClass implementation = declaration.implementation();
			if (implementation != null) {
				implementation.callableOn(implementation.type()).stream().filter(usable)
					.forEach(method -> out.add(() -> this.call(this.expressions.createEnumConstant(declaration.type()), method, vars, depth)));
			}
		}
		EnumMethods own = this.creator.constantBodyOf();
		if (own != null) {
			NestedClass implementation = own.implementation();
			// every class around the code has a toString of its own
			Stream.concat(own.callable().stream(), implementation == null ? Stream.of() : implementation.callableOn(implementation.type()).stream()).map(this.creator::asOverridden).filter(usable)
				.filter(method -> !NestedClass.OBJECT_METHODS.contains(method.name()) && !this.creator.isHiddenInConstantBody(method.name())).forEach(method -> out.add(() ->
				new MethodCallExpression("this", false, List.of(), method.name(), this.arguments(method, vars, depth), method.returnType(), false)));
			if (this.creator.isDirectlyInConstantBody()) {
				Stream.concat(own.callableBySuper().stream(), implementation == null ? Stream.of() : implementation.callableBySuper(implementation.type()).stream()).filter(usable).forEach(method -> out.add(() ->
					new MethodCallExpression("super", true, List.of(), method.name(), this.arguments(method, vars, depth), method.returnType(), false)));
			}
		}
		return out;
	}

	private static List<Var> instances(VarsEntry vars, EnumType type) {
		return ExpressionCreator.readable(vars, type::equals);
	}

	private Expression call(Expression receiver, Members.Method method, VarsEntry vars, int depth) {
		return new InstanceMethodInvocationExpression(receiver, method.name(), this.arguments(method, vars, depth), method.returnType());
	}

	private List<Expression> arguments(Members.Method method, VarsEntry vars, int depth) {
		return this.expressions.createArguments(List.of(method), MethodInstance.of(method, Map.of(), null), vars, depth);
	}

	List<Supplier<Expression>> references(FunctionalType type, VarsEntry vars) {
		List<Supplier<Expression>> out = new ArrayList<>();
		if (this.creator.isIsolated()) {
			return out;
		}
		for (EnumMethods declaration : this.creator.enumMethods()) {
			List<Var> instances = instances(vars, declaration.type());
			for (Members.Method method : declaration.callable()) {
				if (MethodReferences.fits(type, method)) {
					out.add(() -> new MethodReferenceExpression(type, this.expressions.createEnumConstant(declaration.type()), null, method.name()));
					instances.forEach(instance -> out.add(() -> new MethodReferenceExpression(type, this.expressions.read(instance), null, method.name())));
				}
				if (MethodReferences.fitsUnbound(type, declaration.type(), method)) {
					out.add(() -> new MethodReferenceExpression(type, null, declaration.type().name(), method.name()));
				}
			}
		}
		if (this.creator.isDirectlyInConstantBody()) {
			for (Members.Method method : this.creator.constantBodyOf().callableBySuper()) {
				if (MethodReferences.fits(type, method)) {
					out.add(() -> new MethodReferenceExpression(type, null, "super", method.name()));
				}
			}
		}
		return out;
	}
}
