# JavaCodeGen

Generates random, valid Java methods to fuzz [Vineflower](https://github.com/Vineflower/vineflower).
Each generated class is compiled, decompiled, recompiled, and then the original and the recompiled
class are run side by side to check they still do the same thing.

## Running

```sh
cp example.toml fuzz.toml   # set harness.vineflowerJar at least
./gradlew run --args="fuzz.toml"
```

The report is printed and written to `output/report.txt`. Every finding has a file in
`output/failures/<category>/<class>.txt`; the classes themselves are in `output/fuzzed`,
`output/compiled`, `output/decompiled` and `output/recompiled`. A run is reproducible from the
global seed it prints, and a single class from the seed in its header.

| Category | Meaning |
|---|---|
| `generator_compile_error`, `generator_nondeterministic` | bug in JavaCodeGen |
| `javac_crash`, `run_error` | javac crashed, or produced a class that doesn't verify |
| `gave_up` | Vineflower couldn't decompile a method |
| `validator` | decompiled source contains a label or stack variable where it shouldn't, or `int x = true` |
| `recompile_error` | decompiled source doesn't compile |
| `mismatch` | the recompiled class prints, throws or calls something else than the original |
| `hang` | the recompiled class doesn't terminate where the original did |

## Configuration

`example.toml` lists every setting with its default. The generator part:

- `[weights]` sets how often each feature is generated; 0 turns it off, e.g. to stop generating a
  construct that is known to be broken.
- `[rules]` scale a weight inside certain constructs: `"finally > switch > throw" = 0` means no
  `throw` in a `switch` inside a `finally` block.
- `[limits]` cap a count per construct: `"finally.jumpOut" = 1` allows at most one
  break/continue/return/throw per `finally` block.
- `generator.java` sets the language level: newer features aren't generated, and javac compiles with
  `--release`.
- `[swarm]` turns a random subset of features off for every class, which makes rare combinations
  more common.

## Known issues

`harness.knownIssues` points to a directory with a folder per known Vineflower bug, each with an
`issue.toml`:

```toml
title = "A ternary with a constant condition is folded into a constant"
signatures = ["^recompile: unreachable statement$"]   # regexes for the signatures in the report

[disable.weights]   # or disable.rules, disable.limits; what stops generating it
"ternary.constant" = 0
```

The harness applies every `[disable]` section, and lists findings that still match a signature
separately from the new ones.

`./gradlew reduce --args="<config> <class> [<part of the signature>]"` shrinks a class of the last
run while it keeps its signature; the result is in `output/reduced/<class>/<signature>/`.

## How it works

The generated method is `void test(Random rnd)`. All of its input comes from `rnd`, so a run is
deterministic. The classes run with a Java agent (`agent/`) that counts loop iterations and method
calls. A class that runs out of this fuel counts as not terminating, so a decompiler that turns a
loop into an infinite one can't hang the run.
