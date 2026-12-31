package org.vineflower.javacodegen;

import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.statement.ExpressionStatement;
import org.vineflower.javacodegen.statement.LocalTypeStatement;
import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.types.RecordType;
import org.vineflower.javacodegen.types.SealedType;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Declares classes, interfaces, records and enums in a block. They get their code right away, while only what comes before them can
 * be called, so there's no recursion.
 */
final class LocalTypeCreator {
	// of types in the code of another one
	private static final int MAX_NESTING = 2;
	// in the whole generated class
	private static final int MAX_LOCAL_TYPES = 6;

	private final Random random;
	private final FeatureSelector selector;
	private final Members members;
	private final TypeCreator types;
	private final ExpressionCreator expressions;
	private final Creator creator;
	private final EnumCreator enums;
	private final InterfaceCreator interfaces;
	private int nesting = 0;
	private int count = 0;

	LocalTypeCreator(Random random, FeatureSelector selector, Members members, TypeCreator types, ExpressionCreator expressions, EnumCreator enums, InterfaceCreator interfaces, Creator creator) {
		this.random = random;
		this.selector = selector;
		this.members = members;
		this.types = types;
		this.expressions = expressions;
		this.enums = enums;
		this.interfaces = interfaces;
		this.creator = creator;
	}

	/**
	 * @param vars what exists there
	 * @return the declarations, which the members have as well from now on
	 */
	List<Statement> maybeDeclare(VarsEntry vars) {
		List<Statement> out = new ArrayList<>();
		// in a guard, javac 21 says that the components of a record might not have a value
		if (this.nesting < MAX_NESTING && !this.creator.inConstructorCall() && !this.selector.isInside(Frame.GUARD)) {
			if (this.mayDeclare(Feature.LOCAL_ENUM)) {
				out.add(this.declare(this::declareEnum, vars));
			}
			if (this.mayDeclare(Feature.LOCAL_RECORD)) {
				out.add(this.declare(this::declareRecord, vars));
			}
			if (this.mayDeclare(Feature.LOCAL_INTERFACE)) {
				out.add(this.declare(this::declareInterface, vars));
			}
			if (this.mayDeclare(Feature.LOCAL_CLASS)) {
				out.add(this.declare(() -> this.declareClass(vars), vars));
			}
		}
		return out;
	}

	/**
	 * Creates instances of the classes of a block that nothing in it creates, at its end. Vineflower only knows what a
	 * local class captures when it is created.
	 *
	 * @param first the index of the first one that the block can have declared
	 */
	List<Statement> createUnused(int first, VarsEntry vars) {
		List<Statement> out = new ArrayList<>();
		List<NestedClass> classes = this.members.classes();
		for (NestedClass declaration : List.copyOf(classes.subList(Math.min(first, classes.size()), classes.size()))) {
			if (declaration.isLocal() && !declaration.isInterface() && !declaration.isCreated() && this.selector.maybe(Feature.LOCAL_CLASS_CREATED)) {
				Expression instance = this.expressions.createInstance(this.types.withTypeArguments(declaration.type()), vars);
				if (instance != null) {
					out.add(new ExpressionStatement(vars, instance));
				}
			}
		}
		return out;
	}

	private boolean mayDeclare(Feature feature) {
		return this.count < MAX_LOCAL_TYPES && this.selector.maybe(feature);
	}

	private Statement declare(Supplier<LocalTypeStatement.Declaration> declaration, VarsEntry vars) {
		this.count++;
		this.nesting++;
		try {
			return new LocalTypeStatement(declaration.get(), vars);
		} finally {
			this.nesting--;
		}
	}

	private LocalTypeStatement.Declaration declareEnum() {
		List<Members.Enum> out = new ArrayList<>();
		// an exception in it would make every later use of the enum fail
		this.expressions.inLocalType(VarsEntry.empty(), () -> this.creator.inStaticType(() -> this.creator.isolate(() -> out.add(this.creator.createEnum(null)))));
		this.members.add(out.get(0));
		EnumMethods methods = out.get(0).methods();
		this.creator.inStaticType(() -> {
			this.creator.implementInterfaces(methods, this.staticSurroundings());
			this.enums.declareMethods(methods);
		});
		List<Runnable> bodies = this.enums.bodies(methods, true);
		if (methods.implementation() != null) {
			bodies.addAll(this.staticMethodBodies(methods.implementation()));
		}
		Collections.shuffle(bodies, this.random);
		this.expressions.inLocalType(VarsEntry.empty(), () -> bodies.forEach(Runnable::run));
		return (builder, indentation) -> out.get(0).javaLike(null, builder, indentation);
	}

	private LocalTypeStatement.Declaration declareRecord() {
		// it can't implement the sealed interface
		SealedType sealed = this.members.sealed();
		this.members.setSealed(null);
		List<RecordType> types = new ArrayList<>();
		this.creator.inStaticType(() -> types.add(this.creator.createRecord(false)));
		this.members.setSealed(sealed);
		RecordType type = types.get(0);
		List<Members.RecordBody> bodies = new ArrayList<>();
		Runnable constructor = () -> bodies.add(this.creator.createRecordBody(type));
		// the methods of an interface that already exists can create the record
		boolean callable = this.members.classes().stream().anyMatch(NestedClass::isInterface);
		this.expressions.inLocalType(VarsEntry.empty(), () -> this.creator.inStaticType(callable ? () -> this.creator.isolate(constructor) : constructor));
		this.members.add(type);
		List<NestedClass> implementation = new ArrayList<>();
		this.creator.inStaticType(() -> Stream.ofNullable(this.creator.implementInterfaces(type, this.staticSurroundings())).forEach(implementation::add));
		this.expressions.inLocalType(VarsEntry.empty(), () -> implementation.forEach(declaration -> this.staticMethodBodies(declaration).forEach(Runnable::run)));
		return (builder, indentation) -> {
			StringBuilder body = new StringBuilder();
			bodies.get(0).javaLike(type, body, indentation + "\t");
			implementation.forEach(declaration -> declaration.methodsJavaLike(body, indentation + "\t"));
			type.declarationJavaLike(null, body.toString(), builder, indentation);
		};
	}

	private LocalTypeStatement.Declaration declareInterface() {
		List<NestedClass> out = new ArrayList<>();
		this.expressions.inLocalType(VarsEntry.empty(), () -> this.creator.inStaticType(() ->
			out.add(this.interfaces.declare(this.staticSurroundings()))));
		NestedClass declaration = out.get(0);
		this.members.add(declaration);
		List<Runnable> bodies = this.staticMethodBodies(declaration);
		Collections.shuffle(bodies, this.random);
		this.expressions.inLocalType(VarsEntry.empty(), () -> bodies.forEach(Runnable::run));
		return (builder, indentation) -> declaration.javaLike("", builder, indentation);
	}

	private NestedClass.Surroundings staticSurroundings() {
		return this.creator.surroundings(this.creator.visibleStaticFields().freeze());
	}

	/**
	 * Of a type that has no instance of what's around it.
	 */
	private List<Runnable> staticMethodBodies(NestedClass declaration) {
		return new ArrayList<>(this.methodBodies(declaration).stream()
			.<Runnable>map(body -> () -> this.creator.inStaticType(() -> this.creator.inClass(declaration, body))).toList());
	}

	private List<Runnable> methodBodies(NestedClass declaration) {
		List<Runnable> out = new ArrayList<>();
		for (Members.Method method : declaration.methods()) {
			if (!declaration.isAbstract(method)) {
				Runnable body = () -> this.creator.createClassMethod(declaration, method);
				// existing code can call the method it overrides, and the override that code
				out.add(declaration.inheritsMethod(method.name()) ? () -> this.creator.isolate(body) : body);
			}
		}
		return out;
	}

	private LocalTypeStatement.Declaration declareClass(VarsEntry vars) {
		VarsEntry outer = ExpressionCreator.capturable(vars).freeze();
		NestedClass out = this.creator.declareClass(this.creator.surroundings(outer));
		this.members.add(out);
		List<Runnable> bodies = this.methodBodies(out);
		bodies.add(() -> this.creator.createInitialization(out));
		Collections.shuffle(bodies, this.random);
		this.expressions.inLocalType(outer, () -> bodies.forEach(body -> this.creator.inClass(out, body)));
		return (builder, indentation) -> out.javaLike("", builder, indentation);
	}
}
