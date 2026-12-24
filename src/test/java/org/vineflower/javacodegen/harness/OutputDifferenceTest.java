package org.vineflower.javacodegen.harness;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OutputDifferenceTest {
	private static void assertKind(String kind, String first, String other) {
		assertEquals(List.of("decompiled differently: " + kind),
			Signatures.of(Report.Category.DECOMPILE_NONDETERMINISTIC, OutputDifference.describe(first, other)));
	}

	@Test
	void tellsKindsApart() {
		assertKind("jumps and labels", "label3: {\n\tif (a) {\n\t\tbreak label3;\n\t}\n}\nfoo();", "if (a) {\n\tbreak;\n}\nfoo();");
		assertKind("names or constants", "int vvv1 = 0;\nfoo(vvv1);", "int vvv1x = 0;\nfoo(vvv1x);");
		assertKind("order", "int a;\nint b;\nfoo();", "int b;\nint a;\nfoo();");
		assertKind("code", "foo();\nbar();", "foo();\nbaz();");
	}

	@Test
	void showsOnlyTheLinesThatDiffer() {
		assertEquals("", OutputDifference.describe("a\nb", "a\nb"));
		assertEquals("differs in: code\n\none run, from line 2:\nx\n\nanother run, from line 2:\ny\nz\n", OutputDifference.describe("a\nx\nb", "a\ny\nz\nb"));
		// a repeated line counts for the start or the end, not both
		assertEquals("differs in: code\n\none run, from line 2:\n\n\nanother run, from line 2:\na\n", OutputDifference.describe("a", "a\na"));
	}
}
