package org.vineflower.javacodegen.types;

import java.util.List;

public record BasicType(String name) implements Type {
	public static final BasicType OBJECT = new BasicType("Object");
	public static final BasicType NUMBER = new BasicType("Number");
	public static final BasicType STRING = new BasicType("String");
	public static final BasicType SYSTEM = new BasicType("System");
	public static final BasicType ARRAYS = new BasicType("Arrays");
	public static final BasicType OBJECTS = new BasicType("Objects");
	public static final BasicType RANDOM = new BasicType("Random");
	public static final BasicType SCANNER = new BasicType("Scanner");
	public static final BasicType AUTO_CLOSEABLE = new BasicType("AutoCloseable");
	public static final BasicType ELEMENT_TYPE = new BasicType("ElementType");

	public static final BasicType THROWABLE = new BasicType("Throwable");
	public static final BasicType EXCEPTION = new BasicType("Exception");
	public static final BasicType RUNTIME_EXCEPTION = new BasicType("RuntimeException");
	/**
	 * Unchecked exceptions that aren't subclasses of each other, so they can share a multi-catch.
	 */
	public static final List<BasicType> UNRELATED_EXCEPTIONS = List.of(
		new BasicType("ArithmeticException"),
		new BasicType("IllegalStateException"),
		new BasicType("IllegalArgumentException"),
		new BasicType("IndexOutOfBoundsException"),
		new BasicType("NullPointerException"),
		new BasicType("ClassCastException"),
		new BasicType("UnsupportedOperationException")
	);

	public boolean isUncheckedException() {
		return this == RUNTIME_EXCEPTION || UNRELATED_EXCEPTIONS.contains(this);
	}

	public boolean isException() {
		return this == THROWABLE || this == EXCEPTION || this.isUncheckedException();
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append(this.name);
	}
}
