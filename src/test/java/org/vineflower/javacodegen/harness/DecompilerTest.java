package org.vineflower.javacodegen.harness;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecompilerTest {
	/**
	 * Stands in for Vineflower: like it, writes nothing until every class is done.
	 */
	public static final class FakeVineflower {
		public static void main(String[] args) throws Exception {
			List<String> names;
			try (Stream<Path> files = Files.list(Path.of(args[0]))) {
				names = files.map(f -> f.getFileName().toString()).toList();
			}
			if (names.contains("Hangs.class") || names.contains("Left.class") && names.contains("Right.class")) {
				System.out.println("java.lang.OutOfMemoryError: Java heap space");
				Thread.sleep(Long.MAX_VALUE);
			}
			for (String name : names) {
				Files.writeString(Path.of(args[1]).resolve(name.replace(".class", ".java")), "");
			}
		}
	}

	@TempDir
	Path dir;

	private Decompiler.Result decompile(String... names) throws IOException {
		Path compiled = Files.createDirectories(this.dir.resolve("compiled"));
		Files.createDirectories(this.dir.resolve("decompiled"));
		for (String name : names) {
			Files.writeString(compiled.resolve(name + ".class"), "");
		}
		List<String> command = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
			"-cp", System.getProperty("java.class.path"), FakeVineflower.class.getName());
		List<String> topLevel = Stream.of(names).filter(name -> !name.contains("$")).toList();
		return new Decompiler(command, 3, this.dir.resolve("work")).decompile(compiled, topLevel, this.dir.resolve("decompiled"));
	}

	private Set<String> decompiled() throws IOException {
		try (Stream<Path> files = Files.list(this.dir.resolve("decompiled"))) {
			return Set.copyOf(files.map(f -> f.getFileName().toString()).toList());
		}
	}

	@Test
	void findsTheClassThatHangs() throws IOException {
		Decompiler.Result result = this.decompile("A", "B", "B$1", "Hangs", "C");
		assertEquals(Set.of("Hangs"), result.hung().keySet());
		assertEquals(Set.of("A.java", "B.java", "B$1.java", "C.java"), this.decompiled());
		assertEquals(List.of("Vineflower ran out of memory, see vineflower.log"), result.notes());
	}

	@Test
	void notesATimeoutThatNoSingleClassCauses() throws IOException {
		Decompiler.Result result = this.decompile("Left", "Right");
		assertEquals(Set.of(), result.hung().keySet());
		assertEquals(Set.of("Left.java", "Right.java"), this.decompiled());
		assertTrue(result.notes().contains("Vineflower timed out on Left to Right together, but not on smaller groups of them"), result.notes().toString());
	}
}
