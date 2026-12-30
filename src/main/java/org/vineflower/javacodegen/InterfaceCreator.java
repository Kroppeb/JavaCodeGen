package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.Type;
import org.vineflower.javacodegen.types.TypeVariable;
import org.vineflower.javacodegen.vars.FinalType;
import org.vineflower.javacodegen.vars.Var;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Declares interfaces, and chooses which ones a class implements or another interface extends.
 */
final class InterfaceCreator {
	private static final String NAME = "Interface";
	private static final int MAX_METHODS = 3;
	private static final int MAX_CONSTANTS = 2;
	private static final int MAX_SUPERINTERFACES = 2;

	private final Random random;
	private final FeatureSelector selector;
	private final Members members;
	private final TypeCreator types;
	private final ExpressionCreator expressions;
	private final Creator creator;

	InterfaceCreator(Random random, FeatureSelector selector, Members members, TypeCreator types, ExpressionCreator expressions, Creator creator) {
		this.random = random;
		this.selector = selector;
		this.members = members;
		this.types = types;
		this.expressions = expressions;
		this.creator = creator;
	}

	/**
	 * An interface whose default methods don't have their code yet. Only in a static context.
	 *
	 * @param surroundings for a local interface, otherwise null
	 */
	NestedClass declare(@Nullable NestedClass.Surroundings surroundings) {
		String name = this.members.nextTypeName(NAME);
		// each interface has names of its own, so a class can implement any two of them
		String suffix = name.substring(NAME.length()) + "_";
		List<Members.Field> constants = new ArrayList<>();
		while (constants.size() < MAX_CONSTANTS && this.selector.maybe(Feature.INTERFACE_CONSTANT)) {
			constants.add(this.createConstant("VALUE" + suffix + (constants.size() + 1)));
		}
		List<TypeVariable> typeParameters = this.creator.createTypeParameters(Feature.INTERFACE_GENERIC);
		List<TypeVariable> surrounding = this.types.typeVariables();
		this.types.setTypeVariables(typeParameters);
		try {
			List<ClassType> extended = this.chooseInterfaces(null, true);
			boolean closeable = this.chooseCloseable(null, extended);
			ClassType type = new ClassType(name, typeParameters, List.copyOf(typeParameters), null, extended, closeable ? List.of(BasicType.AUTO_CLOSEABLE) : List.of(), true);
			NestedClass out = new NestedClass(type, null, extended.stream().map(this.members::declaration).toList(), true, surroundings);
			out.setAbstract();
			out.setInitializable();
			constants.forEach(out::addConstant);
			for (Members.Method inherited : out.inheritedMethods(type)) {
				if (this.selector.maybe(Feature.CLASS_OVERRIDE)) {
					this.add(out, this.creator.createOverride(type, inherited), this.selector.maybe(Feature.INTERFACE_DEFAULT), false);
				}
			}
			if (closeable) {
				this.add(out, createClose(type), this.selector.maybe(Feature.INTERFACE_DEFAULT), false);
			}
			for (int i = 1; i <= MAX_METHODS && this.selector.maybe(Feature.INTERFACE_METHOD); i++) {
				boolean hasBody = this.selector.maybe(Feature.INTERFACE_DEFAULT);
				List<Type> parameters = hasBody || this.random.nextBoolean() ? this.creator.createParameterTypes(List.of()) : this.createFunctionParameterTypes();
				boolean varargs = this.creator.maybeAddVarargs(parameters);
				Type returnType = this.random.nextInt(4) == 0 ? null : this.types.createType();
				this.add(out, new Members.Method(type, "run" + suffix + i, false, List.of(), this.creator.createParameters(parameters), varargs, returnType), hasBody,
					this.expressions.javaVersion() >= 9);
			}
			return out;
		} finally {
			this.types.setTypeVariables(surrounding);
		}
	}

	private void add(NestedClass declaration, Members.Method method, boolean hasBody, boolean canBePrivate) {
		declaration.addMethod(method, hasBody && canBePrivate && this.selector.maybe(Feature.CLASS_PRIVATE));
		if (!hasBody) {
			declaration.setAbstract(method);
		}
	}

	/**
	 * Whether a new class or interface also is AutoCloseable. When one of its supertypes is, it inherits that.
	 */
	boolean chooseCloseable(@Nullable NestedClass superclass, List<ClassType> interfaces) {
		return !(superclass != null && superclass.type().isCloseable()) && interfaces.stream().noneMatch(ClassType::isCloseable) && this.selector.maybe(Feature.CLOSEABLE);
	}

	/**
	 * Without any checked exceptions, unlike the one of AutoCloseable.
	 */
	static Members.Method createClose(ClassType owner) {
		return new Members.Method(owner, NestedClass.CLOSE, false, List.of(), List.of(), false, null);
	}

	/**
	 * Few and without a Random, so that a method reference can fit.
	 */
	private List<Type> createFunctionParameterTypes() {
		return new ArrayList<>(Stream.generate(this.types::createType).limit(this.random.nextInt(3)).toList());
	}

	private Members.Field createConstant(String name) {
		Type type = this.types.createComponentType();
		List<Expression> value = new ArrayList<>();
		// an exception in it would make every later use of the constants fail
		this.creator.isolate(() -> value.add(this.expressions.createFieldInitializer(type, VarsEntry.empty())));
		return new Members.Field(new Var(name, type, Creator.isConstant(type, value.get(0)) ? FinalType.CONSTANT : FinalType.IMPLICIT_FINAL, Var.Kind.FIELD), value.get(0));
	}

	/**
	 * Interfaces that have nothing in common with each other or the superclass, as a class can inherit only one body of a method.
	 *
	 * @param superclass   null for none
	 * @param forInterface whether an interface extends them; javac 21 crashes on one that extends the local interface it's in
	 */
	List<ClassType> chooseInterfaces(@Nullable NestedClass superclass, boolean forInterface) {
		List<NestedClass> candidates = new ArrayList<>(this.members.classes().stream()
			.filter(declaration -> declaration.isInterface() && !this.creator.extendsGenericAround(declaration) && !(forInterface && this.creator.extendsLocalAround(declaration))).toList());
		Collections.shuffle(candidates, this.random);
		Set<NestedClass> inherited = new HashSet<>(superclass == null ? List.of() : superclass.withSupertypes().toList());
		List<ClassType> out = new ArrayList<>();
		for (NestedClass candidate : candidates) {
			boolean closesTwice = candidate.type().isCloseable()
				&& (superclass != null && superclass.type().isCloseable() || out.stream().anyMatch(ClassType::isCloseable));
			if (out.size() < MAX_SUPERINTERFACES && !closesTwice && candidate.withSupertypes().noneMatch(inherited::contains) && this.selector.maybe(Feature.INTERFACE_IMPLEMENTED)) {
				candidate.withSupertypes().forEach(inherited::add);
				out.add(this.types.withTypeArguments(candidate.type()));
			}
		}
		return out;
	}
}
