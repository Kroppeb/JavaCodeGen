package org.vineflower.javacodegen.harness;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Describes the fields of a class after a run, so that a lost or wrong write to one is noticed even when it is never printed.
 */
final class FieldValues {
	private static final int MAX_DEPTH = 6;
	private static final int MAX_TEXT = 1000;

	// instances of the nested classes, which can refer to each other
	private final Set<Object> described = Collections.newSetFromMap(new IdentityHashMap<>());

	private FieldValues() {
	}

	/**
	 * @param instance null when the constructor didn't finish, which leaves only the static fields
	 */
	static List<String> of(Class<?> type, Object instance) throws ReflectiveOperationException {
		FieldValues values = new FieldValues();
		List<String> out = new ArrayList<>();
		for (Field field : sortedFields(type)) {
			boolean isStatic = Modifier.isStatic(field.getModifiers());
			if (isStatic || instance != null) {
				out.add(field.getName() + " = " + values.describe(field.get(isStatic ? null : instance), MAX_DEPTH));
			}
		}
		List<Class<?>> nested = Arrays.stream(type.getDeclaredClasses()).filter(declared -> !declared.isInterface()).sorted(Comparator.comparing(Class::getSimpleName)).toList();
		for (Class<?> declared : nested) {
			for (Field field : sortedFields(declared)) {
				if (Modifier.isStatic(field.getModifiers()) && !field.isEnumConstant()) {
					out.add(declared.getSimpleName() + "." + field.getName() + " = " + values.describeStatic(field));
				}
			}
		}
		return out;
	}

	private String describeStatic(Field field) throws ReflectiveOperationException {
		Object value;
		try {
			value = field.get(null);
		} catch (ExceptionInInitializerError | NoClassDefFoundError e) {
			return "not initialized";
		}
		return this.describe(value, MAX_DEPTH);
	}

	private static List<Field> sortedFields(Class<?> type) {
		List<Field> fields = Arrays.stream(type.getDeclaredFields())
			.filter(field -> !field.isSynthetic())
			.sorted(Comparator.comparing(Field::getName))
			.toList();
		fields.forEach(field -> field.setAccessible(true));
		return fields;
	}

	/**
	 * Only the class name for objects whose text can contain an identity hash code.
	 */
	private String describe(Object value, int depth) throws ReflectiveOperationException {
		if (value == null) {
			return "null";
		}
		Class<?> type = value.getClass();
		if (value instanceof String text && text.length() > MAX_TEXT) {
			// s += s in a loop gets close to the maximum length, which leaves no room for a description around it
			return "String of length " + text.length() + " with hash " + text.hashCode();
		}
		if (value instanceof Number || value instanceof Boolean || value instanceof Character || value instanceof String) {
			// the type matters in an Object field: 1 and 1L
			return type.getSimpleName() + " " + value;
		}
		if (value instanceof Enum<?> constant) {
			// a constant with a body has a class of its own
			return constant.getDeclaringClass().getSimpleName() + " " + constant.name();
		}
		if (type.isArray() && depth > 0) {
			List<String> elements = new ArrayList<>();
			for (int i = 0; i < Array.getLength(value); i++) {
				elements.add(this.describe(Array.get(value, i), depth - 1));
			}
			return type.getSimpleName() + " " + elements;
		}
		if (value instanceof List<?> list && depth > 0) {
			List<String> elements = new ArrayList<>();
			for (Object element : list) {
				elements.add(this.describe(element, depth - 1));
			}
			return type.getSimpleName() + " " + elements;
		}
		if (value instanceof Map<?, ?> map && depth > 0) {
			List<String> entries = new ArrayList<>();
			for (Map.Entry<?, ?> entry : map.entrySet()) {
				entries.add(this.describe(entry.getKey(), depth - 1) + " = " + this.describe(entry.getValue(), depth - 1));
			}
			return type.getSimpleName() + " " + entries;
		}
		if (value instanceof Optional<?> optional && depth > 0) {
			return type.getSimpleName() + " " + this.describe(optional.orElse(null), depth - 1);
		}
		boolean subclass = type.isAnonymousClass() && type.getClassLoader() instanceof URLClassLoader && type.getSuperclass().getClassLoader() == type.getClassLoader();
		boolean nested = subclass || (type.isMemberClass() || type.isLocalClass()) && type.getClassLoader() instanceof URLClassLoader && !type.isRecord();
		if ((type.isRecord() || nested && this.described.add(value)) && depth > 0) {
			List<String> components = new ArrayList<>();
			for (Field field : sortedFields(type)) {
				if (!Modifier.isStatic(field.getModifiers())) {
					components.add(field.getName() + " = " + this.describe(field.get(value), depth - 1));
				}
			}
			if (nested) {
				if (value instanceof Throwable exception) {
					components.add("message = " + this.describe(exception.getMessage(), depth - 1));
				}
				// the fields of the JDK's exceptions can't be read
				for (Class<?> supertype = type.getSuperclass(); supertype.getClassLoader() == type.getClassLoader(); supertype = supertype.getSuperclass()) {
					for (Field field : sortedFields(supertype)) {
						components.add(supertype.getSimpleName() + "." + field.getName() + " = " + this.describe(field.get(value), depth - 1));
					}
				}
			}
			return (subclass ? nameOfAnonymous(type) : type.getSimpleName()) + " " + components;
		}
		if (subclass) {
			return nameOfAnonymous(type);
		}
		// a lambda, method reference or anonymous class has a generated class name
		return type.isHidden() || type.isAnonymousClass() ? "function" : type.isLocalClass() ? type.getSimpleName() : type.getName();
	}

	private static String nameOfAnonymous(Class<?> type) {
		return "anonymous " + type.getSuperclass().getSimpleName();
	}
}
