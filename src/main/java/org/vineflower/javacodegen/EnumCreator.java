package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

/**
 * Gives enums methods, and their constants bodies that override those.
 */
final class EnumCreator {
	private static final int MAX_METHODS = 2;

	private final Random random;
	private final FeatureSelector selector;
	private final TypeCreator typeCreator;
	private final Creator creator;

	EnumCreator(Random random, FeatureSelector selector, TypeCreator typeCreator, Creator creator) {
		this.random = random;
		this.selector = selector;
		this.typeCreator = typeCreator;
		this.creator = creator;
	}

	/**
	 * Declares the methods without their code. Their parameters can have any type that exists by now.
	 */
	void declareMethods(EnumMethods declaration) {
		while (declaration.methods().size() < MAX_METHODS && this.selector.maybe(Feature.ENUM_METHOD)) {
			List<Type> types = this.creator.createParameterTypes(List.of());
			boolean varargs = this.creator.maybeAddVarargs(types);
			Type returnType = this.random.nextInt(4) == 0 ? null : this.typeCreator.createType();
			// not a name that a method of the class around it has, which it would hide
			String name = "call" + (declaration.methods().size() + 1);
			boolean isAbstract = this.random.nextInt(3) == 0 && this.selector.canChoose(Feature.ENUM_BODY);
			declaration.add(new Members.Method(declaration.type(), name, false, List.of(), this.creator.createParameters(types), varargs, returnType, this.creator.chooseThrown()), isAbstract);
		}
		NestedClass implementation = declaration.implementation();
		List<Members.Method> implemented = implementation == null ? List.of() : implementation.inheritableMethods(implementation.type()).stream()
			// the code in the enum itself has to be all there is to complete
			.filter(method -> !method.name().equals(NestedClass.TO_STRING)).toList();
		boolean needsBodies = declaration.methods().stream().anyMatch(declaration::isAbstract) || implemented.stream().anyMatch(method -> implementation.leavesAbstract(method.name()));
		for (String constant : declaration.type().constants()) {
			if (needsBodies || this.selector.maybe(Feature.ENUM_BODY)) {
				declaration.addConstantBody(constant, Stream.concat(declaration.methods().stream(), implemented.stream())
					.filter(method -> declaration.isAbstract(method) || implementation != null && implementation.leavesAbstract(method.name()) || this.random.nextInt(3) != 0)
					.map(method -> this.creator.createOverride(declaration.type(), method, declaration.type())).toList());
			}
		}
		if (needsBodies) {
			this.selector.record(Feature.ENUM_BODY);
		}
	}

	/**
	 * @param local whether the enum is declared in a block
	 * @return creates the code of each method, which can be done in any order
	 */
	List<Runnable> bodies(EnumMethods declaration, boolean local) {
		List<Runnable> out = new ArrayList<>();
		for (Members.Method method : declaration.methods()) {
			if (!declaration.isAbstract(method)) {
				out.add(() -> this.define(declaration, method, null, local));
			}
		}
		declaration.overrides().values().forEach(overriding -> overriding.forEach(method -> {
			Runnable body = () -> this.define(declaration, method, overriding, local);
			// existing code can call the method of an interface, and the override that code
			out.add(local && declaration.isInterfaceMethod(method.name()) ? () -> this.creator.isolate(body) : body);
		}));
		return out;
	}

	/**
	 * @param constantMethods those in the body of the same constant, null for a method of the enum itself
	 */
	private void define(EnumMethods declaration, Members.Method method, @Nullable List<Members.Method> constantMethods, boolean local) {
		boolean inConstant = constantMethods != null;
		this.creator.inEnum(inConstant ? declaration : null, inConstant ? constantMethods : List.of(), () -> declaration.define(method,
			this.creator.createClassMember(method.returnType() == null && this.random.nextBoolean(), method.returnType(), method.thrown(), this.vars(declaration, method, inConstant, local))));
	}

	private VarsEntry vars(EnumMethods declaration, Members.Method method, boolean inConstant, boolean local) {
		VarsEntry out = this.creator.visibleStaticFields();
		if (!inConstant) {
			// also in an anonymous class
			out.create(new Var(declaration.type().name() + ".this", declaration.type(), FinalType.IMPLICIT_FINAL, Var.Kind.FIELD), true);
		} else if (!local && !declaration.type().privateFields()) {
			// javac says that a final field of a local enum might not have been initialized when the enum is in a switch
			// expression in a loop
			declaration.type().fields().forEach(field -> out.create(new Var(field.name(), field.type(), FinalType.IMPLICIT_FINAL, Var.Kind.FIELD), true));
		}
		method.parameters().forEach(parameter -> out.create(parameter, true));
		return out.freeze();
	}
}
