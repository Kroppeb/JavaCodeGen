package org.vineflower.javacodegen.harness;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SignaturesTest {
	@Test
	void cannotFindSymbolNamesTheKindOfSymbol() {
		// javac on the command line: the source line and a caret come between the error and the symbol
		String commandLine = """
			/out/decompiled/FuzzedClass_94.java:12: error: cannot find symbol
			            var5 = vvv6x / 0;
			            ^
			  symbol:   variable var5
			  location: class FuzzedClass_94
			/out/decompiled/FuzzedClass_94.java:20: error: cannot find symbol
			            vvv3.close();
			                ^
			  symbol:   method close()
			  location: variable vvv3 of type Object
			""";
		assertEquals(List.of("recompile: cannot find symbol: variable V", "recompile: cannot find symbol: method close()"),
			Signatures.of(Report.Category.RECOMPILE_ERROR, commandLine));

		// in-process javac: the symbol right after the message
		String inProcess = """
			FuzzedClass_94.java:12: error: cannot find symbol
			  symbol:   variable var5
			  location: class FuzzedClass_94
			""";
		assertEquals(List.of("recompile: cannot find symbol: variable V"), Signatures.of(Report.Category.RECOMPILE_ERROR, inProcess));
	}

	@Test
	void bytecodeOffsetsDontMatter() {
		assertEquals(List.of("compiler mismatch: outcome return -> load failure: java.lang.VerifyError: Inconsistent stackmap frames at branch target N"),
			Signatures.of(Report.Category.COMPILER_MISMATCH, "outcome: return -> load failure: java.lang.VerifyError: Inconsistent stackmap frames at branch target 2057\n"));
	}

	@Test
	void namesAndQualifiersDontMatter() {
		assertEquals(Signatures.of(Report.Category.RECOMPILE_ERROR, "A.java:1: error: variable vvv1 is already defined in method test(Random)"),
			Signatures.of(Report.Category.RECOMPILE_ERROR, "B.java:9: error: variable var17 is already defined in method test(java.util.Random)"));
		// in-process javac calls the null type <nulltype>
		assertEquals(Signatures.of(Report.Category.RECOMPILE_ERROR, "A.java:1: error: incompatible types: <null> cannot be converted to int"),
			Signatures.of(Report.Category.RECOMPILE_ERROR, "A.java:1: error: incompatible types: <nulltype> cannot be converted to int"));
		// Vineflower's renames of clashing names
		assertEquals(Signatures.of(Report.Category.RECOMPILE_ERROR, "A.java:1: error: variable vvv1 is already defined in method test(Random)"),
			Signatures.of(Report.Category.RECOMPILE_ERROR, "A.java:1: error: variable vvv9x is already defined in method test(Random)"));
		assertEquals(Signatures.of(Report.Category.RECOMPILE_ERROR, "A.java:1: error: variable vvv1 is already defined in method test(Random)"),
			Signatures.of(Report.Category.RECOMPILE_ERROR, "A.java:1: error: variable var9_1 is already defined in method test(Random)"));
	}

	@Test
	void theEnclosingClassOfARecordDoesntMatter() {
		assertEquals(
			Signatures.of(Report.Category.RECOMPILE_ERROR, "A.java:1: error: incompatible types: Record1 cannot be converted to float"),
			Signatures.of(Report.Category.RECOMPILE_ERROR, "A.java:1: error: incompatible types: FuzzedClass_58.Record1 cannot be converted to float"));
	}
}
