# Fuzzing ecj

With `harness.compiler = "ecj"`, every generated class is compiled by both ecj, the Eclipse compiler, and
javac, and the two are run to check that they do the same thing. This doesn't need Vineflower.

## Running

You need a JDK 21, and a newer one to generate newer features: with `java = 25`, a JDK 25.

`ecj.toml`:

```toml
[generator]
java = 25

[harness]
compiler = "ecj"
count = 1000
# ecjJar = "ecj.jar"
# ecjArgs = ["-preserveAllLocals"]
```

```sh
./gradlew run -PrunJavaHome=/path/to/jdk-25 --args="ecj.toml"   # -PrunJavaHome only for java above 21
```

- `ecjJar` replaces the bundled ecj release. To find new bugs, use a
  [snapshot](https://repo.eclipse.org/content/repositories/eclipse-snapshots/org/eclipse/jdt/ecj/): many of
  the bugs in the release are already fixed. It can also be a directory of classes, for a build of your own.
- By default ecj leaves out unused locals. Run both with and without `-preserveAllLocals`: they find
  different bugs.

## Findings

The report is in `output/report.txt`, and each finding in `output/failures/<category>/<class>.txt`.

| Category | Meaning |
|---|---|
| `ecj_crash` | ecj threw an exception, or didn't finish within `harness.ecjSeconds` |
| `compiler_mismatch` | the class behaves differently compiled by ecj, or doesn't verify; compare with the language specification, as javac can be the one that's wrong |
| `ecj_load_failure` | ecj's class doesn't load or verify; only for classes that can't be compared, because javac crashed or its class doesn't load either |
| `javac_crash`, `run_error` | javac crashed, or its class doesn't verify |
| `generator_compile_error` | a compiler rejected the class; a bug in JavaCodeGen, or in the compiler if only one of them does |

Shrink a finding of the first three categories before looking into it:

```sh
./gradlew reduce -PrunJavaHome=/path/to/jdk-25 --args="ecj.toml FuzzedClass_264"
```

The result is in `output/reduced/<class>/<signature>/`.

## Known bugs

These come up in most runs, as of December 2026:

- An `ArrayIndexOutOfBoundsException` in `ExceptionLabel.placeEnd` is
  [#3258](https://github.com/eclipse-jdt/eclipse.jdt.core/issues/3258).
- A wrong result that goes away with `-preserveAllLocals` is most likely
  [#4030](https://github.com/eclipse-jdt/eclipse.jdt.core/issues/4030): ecj drops an unused local together
  with code that has side effects or throws.

Search the [other issues](https://github.com/eclipse-jdt/eclipse.jdt.core/issues) before filing one, and
check that the bug is still in the latest snapshot.
