package org.vineflower.javacodegen.harness;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vineflower.javacodegen.config.HarnessConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KnownIssueTest {
	@Test
	void compilerLimitsWhereAnIssueApplies(@TempDir Path dir) throws IOException {
		write(dir.resolve("any"), "signatures = ['x']\n");
		write(dir.resolve("ecj-only"), "compiler = 'ecj'\nsignatures = ['y']\n");

		assertEquals(List.of("any"), names(KnownIssue.loadAll(dir, HarnessConfig.Compiler.JAVAC)));
		assertEquals(List.of("any", "ecj-only"), names(KnownIssue.loadAll(dir, HarnessConfig.Compiler.ECJ)));
	}

	private static void write(Path folder, String toml) throws IOException {
		Files.createDirectories(folder);
		Files.writeString(folder.resolve(KnownIssue.FILE), toml);
	}

	private static List<String> names(List<KnownIssue> issues) {
		return issues.stream().map(KnownIssue::name).toList();
	}
}
