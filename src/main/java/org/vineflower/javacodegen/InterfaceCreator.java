package org.vineflower.javacodegen;

import org.jetbrains.annotations.Nullable;
import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.expression.ConstantValue;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.ClassType;
import org.vineflower.javacodegen.types.EnumType;
import org.vineflower.javacodegen.types.IterableType;
import org.vineflower.javacodegen.types.PrimitiveTypes;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.Supertypes;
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
 * Declares interfaces, and chooses which ones a class, record or enum implements or another interface extends.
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
	 * @param outer        the nested class or interface it's a member of, or null
	 */
	NestedClass declare(@Nullable NestedClass.Surroundings surroundings, @Nullable NestedClass outer) {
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
			List<ClassType> extended = this.chooseInterfaces(null, true, true);
			List<Type> libraryTypes = this.chooseLibraryInterfaces(null, extended, true);
			ClassType type = new ClassType(Creator.nestedName(outer, name), typeParameters, List.copyOf(typeParameters), null, extended, libraryTypes, true);
			NestedClass out = new NestedClass(type, null, extended.stream().map(this.members::declaration).toList(), true, surroundings, outer, false);
			out.setAbstract();
			out.setInitializable();
			constants.forEach(out::addConstant);
			for (Members.Method inherited : out.inheritedMethods(type)) {
				if (this.selector.maybe(Feature.CLASS_OVERRIDE)) {
					this.add(out, this.creator.createOverride(type, inherited, type), this.selector.maybe(Feature.INTERFACE_DEFAULT), false);
				}
			}
			for (Members.Method method : this.createLibraryMethods(type, type)) {
				this.add(out, method, this.selector.maybe(Feature.INTERFACE_DEFAULT), false);
			}
			for (int i = 1; i <= MAX_METHODS && this.selector.maybe(Feature.INTERFACE_METHOD); i++) {
				boolean hasBody = this.selector.maybe(Feature.INTERFACE_DEFAULT);
				List<Type> parameters = hasBody || this.random.nextBoolean() ? this.creator.createParameterTypes(List.of()) : this.createFunctionParameterTypes();
				boolean varargs = this.creator.maybeAddVarargs(parameters);
				Type returnType = this.random.nextInt(4) == 0 ? null : this.types.createType();
				this.add(out, new Members.Method(type, "run" + suffix + i, false, List.of(), this.creator.createParameters(parameters), varargs, returnType, this.creator.chooseThrown()), hasBody,
					this.expressions.javaVersion() >= 9);
			}
			return out;
		} finally {
			this.types.setTypeVariables(surrounding);
		}
	}

	/**
	 * Lets a record or enum implement interfaces. The methods for those don't have their code yet.
	 *
	 * @param typeParameters those of a record
	 * @param canBeAbstract  whether an enum can leave a method to its constants
	 * @param surroundings   for a local type, otherwise null
	 * @return null when it implements none
	 */
	@Nullable NestedClass implement(Type type, Supertypes supertypes, List<TypeVariable> typeParameters, boolean canBeAbstract, @Nullable NestedClass.Surroundings surroundings) {
		List<TypeVariable> surrounding = this.types.typeVariables();
		this.types.setTypeVariables(typeParameters);
		try {
			// an enum already is Comparable
			boolean canCompare = !(type instanceof EnumType);
			List<ClassType> interfaces = this.chooseInterfaces(null, true, canCompare);
			List<Type> libraryTypes = this.chooseLibraryInterfaces(null, interfaces, canCompare);
			// existing code can end up in the ones of a local type, with an instance of it as an Object
			List<String> objectMethods = surroundings != null ? List.of()
				: this.chooseObjectMethods(type instanceof EnumType ? List.of(NestedClass.TO_STRING) : NestedClass.OBJECT_METHODS.stream().sorted().toList());
			if (interfaces.isEmpty() && libraryTypes.isEmpty() && objectMethods.isEmpty()) {
				return null;
			}
			String name = type instanceof RecordType record ? record.name() : ((EnumType) type).name();
			ClassType declared = new ClassType(name, typeParameters, List.copyOf(typeParameters), null, interfaces, libraryTypes, false);
			supertypes.set(declared);
			NestedClass out = new NestedClass(type, declared, interfaces.stream().map(this.members::declaration).toList(), surroundings);
			for (Members.Method inherited : out.inheritedMethods(declared)) {
				boolean needed = out.leavesAbstract(inherited.name());
				if (needed ? !(canBeAbstract && this.random.nextInt(3) == 0) : this.selector.maybe(Feature.CLASS_OVERRIDE)) {
					out.addMethod(this.creator.createOverride(declared, inherited, type), false);
				}
			}
			this.createLibraryMethods(declared, type).forEach(method -> out.addMethod(method, false));
			objectMethods.forEach(method -> out.addMethod(this.createObjectMethod(declared, method), false));
			// also in an anonymous class
			out.addImplicitField(new Var(name + ".this", type, FinalType.IMPLICIT_FINAL, Var.Kind.FIELD));
			if (type instanceof RecordType record) {
				record.components().forEach(component -> out.addImplicitField(new Var(component.name(), component.type(), FinalType.IMPLICIT_FINAL, Var.Kind.FIELD)));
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
	 * The interfaces of the library that a new type implements itself. Not one that a supertype of it already does.
	 *
	 * @param canCompare whether it can be Comparable
	 */
	List<Type> chooseLibraryInterfaces(@Nullable NestedClass superclass, List<ClassType> interfaces, boolean canCompare) {
		List<ClassType> supertypes = Stream.concat(Stream.ofNullable(superclass).map(NestedClass::type), interfaces.stream()).toList();
		List<Type> out = new ArrayList<>();
		if (supertypes.stream().noneMatch(ClassType::isCloseable) && this.selector.maybe(Feature.CLOSEABLE)) {
			out.add(BasicType.AUTO_CLOSEABLE);
		}
		if (canCompare && supertypes.stream().noneMatch(ClassType::isComparable) && this.selector.maybe(Feature.COMPARABLE)) {
			out.add(BasicType.COMPARABLE);
		}
		if (supertypes.stream().noneMatch(type -> type.elementAs(false) != null) && this.selector.canChoose(Feature.GENERIC) && this.selector.maybe(Feature.ITERABLE)) {
			out.add(IterableType.iterable(this.types.createValueTypeArgument()));
		}
		return List.copyOf(out);
	}

	/**
	 * The methods of the interfaces of the library that this type itself implements.
	 *
	 * @param self what an instance has as its type
	 */
	List<Members.Method> createLibraryMethods(ClassType owner, Type self) {
		List<Members.Method> out = new ArrayList<>();
		for (Type type : owner.libraryTypes()) {
			if (type == BasicType.AUTO_CLOSEABLE) {
				// mostly without checked exceptions, unlike the one of AutoCloseable
				out.add(createLibraryMethod(owner, NestedClass.CLOSE, List.of(), null, this.creator.chooseThrown()));
			} else if (type == BasicType.COMPARABLE) {
				out.add(createLibraryMethod(owner, NestedClass.COMPARE_TO, List.of(self), PrimitiveTypes.INT, List.of()));
			} else if (type instanceof IterableType iterable && !iterable.isIterator()) {
				out.add(createLibraryMethod(owner, NestedClass.ITERATOR, List.of(), IterableType.iterator(iterable.element()), List.of()));
			} else if (type instanceof IterableType iterator) {
				out.add(createLibraryMethod(owner, NestedClass.HAS_NEXT, List.of(), PrimitiveTypes.BOOLEAN, List.of()));
				out.add(createLibraryMethod(owner, NestedClass.NEXT, List.of(), iterator.element(), List.of()));
			}
		}
		return out;
	}

	/**
	 * Which of these methods of Object a new type overrides.
	 */
	List<String> chooseObjectMethods(List<String> names) {
		return names.stream().filter(name -> this.selector.maybe(Feature.OBJECT_METHOD)).toList();
	}

	Members.Method createObjectMethod(ClassType owner, String name) {
		return createLibraryMethod(owner, name, name.equals(NestedClass.EQUALS) ? List.of(BasicType.OBJECT) : List.of(),
			name.equals(NestedClass.TO_STRING) ? BasicType.STRING : name.equals(NestedClass.EQUALS) ? PrimitiveTypes.BOOLEAN : PrimitiveTypes.INT, List.of());
	}

	private Members.Method createLibraryMethod(ClassType owner, String name, List<Type> parameters, @Nullable Type returnType, List<Type> thrown) {
		return new Members.Method(owner, name, false, List.of(), this.creator.createParameters(parameters), false, returnType, thrown);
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
		this.creator.isolate(() -> value.add(ConstantExpressions.canBeConstant(type) && this.selector.maybe(Feature.CONSTANT)
			? this.expressions.createConstant(type, VarsEntry.empty()) : this.expressions.createFieldInitializer(type, VarsEntry.empty())));
		return new Members.Field(new Var(name, type, Creator.isConstant(type, value.get(0)) ? FinalType.CONSTANT : FinalType.IMPLICIT_FINAL, Var.Kind.FIELD)
			.withConstantValue(ConstantValue.of(type, value.get(0))), value.get(0));
	}

	private static boolean shareLibraryInterface(ClassType a, ClassType b) {
		return a.isCloseable() && b.isCloseable() || a.isComparable() && b.isComparable() || a.elementAs(false) != null && b.elementAs(false) != null;
	}

	/**
	 * Interfaces that have nothing in common with each other or the superclass, as a class can inherit only one body of a method.
	 *
	 * @param superclass   null for none
	 * @param forInterface whether it's not for a class; javac 21 crashes on an interface, record or enum that has the local interface it's in
	 * @param canCompare   whether they can be Comparable
	 */
	List<ClassType> chooseInterfaces(@Nullable NestedClass superclass, boolean forInterface, boolean canCompare) {
		List<NestedClass> candidates = new ArrayList<>(this.members.classes().stream()
			.filter(declaration -> declaration.isInterface() && (canCompare || !declaration.type().isComparable()) && !this.creator.extendsGenericAround(declaration) && !(forInterface && this.creator.extendsLocalAround(declaration))).toList());
		Collections.shuffle(candidates, this.random);
		Set<NestedClass> inherited = new HashSet<>(superclass == null ? List.of() : superclass.withSupertypes().toList());
		List<ClassType> out = new ArrayList<>();
		for (NestedClass candidate : candidates) {
			boolean implementsTwice = Stream.concat(Stream.ofNullable(superclass).map(NestedClass::type), out.stream()).anyMatch(other -> shareLibraryInterface(other, candidate.type()));
			if (out.size() < MAX_SUPERINTERFACES && !implementsTwice && candidate.withSupertypes().noneMatch(inherited::contains) && this.selector.maybe(Feature.INTERFACE_IMPLEMENTED)) {
				candidate.withSupertypes().forEach(inherited::add);
				out.add(this.types.withTypeArguments(candidate.type()));
			}
		}
		return out;
	}
}
