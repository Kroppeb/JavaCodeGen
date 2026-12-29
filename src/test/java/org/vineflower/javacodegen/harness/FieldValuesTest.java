package org.vineflower.javacodegen.harness;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FieldValuesTest {
	private static final class Holder {
		String text;
	}

	@Test
	void longStringsAreShortenedButStillCompared() throws ReflectiveOperationException {
		String start = "x".repeat(100_000);
		List<String> first = describe(start + "a");
		assertTrue(first.toString().length() < 200, first.toString());
		assertNotEquals(first, describe(start + "b"));
	}

	private static List<String> describe(String text) throws ReflectiveOperationException {
		Holder holder = new Holder();
		holder.text = text;
		return FieldValues.of(Holder.class, holder);
	}
}
