package org.vineflower.javacodegen.harness;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vineflower.javacodegen.config.HarnessConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC9: a file that doesn't compile doesn't stop the others from compiling.
 */
class JavacTest {
	@Test
	void brokenFilesAreLeftOut(@TempDir Path dir) throws IOException {
		Path sources = Files.createDirectories(dir.resolve("src"));
		Path good = Files.writeString(sources.resolve("Good.java"), "class Good { int x = 1; }");
		Path broken = Files.writeString(sources.resolve("Broken.java"), "class Broken { int x = \"no\"; }");
		Path alsoBroken = Files.writeString(sources.resolve("AlsoBroken.java"), "class AlsoBroken { void f() { return 1; } }");
		Path alsoGood = Files.writeString(sources.resolve("AlsoGood.java"), "class AlsoGood { }");

		Path out = dir.resolve("out");
		Map<Path, Javac.Failure> failed = new Javac(HarnessConfig.runningJavaHome(), 21, HarnessConfig.DEFAULT_JAVAC_SECONDS, dir)
			.compile(List.of(good, broken, alsoBroken, alsoGood), out);

		assertEquals(List.of(broken.toAbsolutePath(), alsoBroken.toAbsolutePath()), List.copyOf(failed.keySet()));
		assertTrue(failed.get(broken.toAbsolutePath()).output().contains("incompatible types"), failed.toString());
		assertTrue(Files.exists(out.resolve("Good.class")));
		assertTrue(Files.exists(out.resolve("AlsoGood.class")));
	}
}
