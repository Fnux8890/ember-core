# Ember Core

Ember Core is an experimental Java 21 startup agent for large modular applications. It offers two independent optimizations, both disabled until you request them. One reduces repeated graph traversal during module resolution. The other targets listener registration in NeoForge bus 8.0.5.

This is a research build. Its tests compare observable behavior in isolated JVMs. They do not measure launch-to-menu time, prove compatibility with a specific pack, or establish a target speedup.

## Build and test

Use Python 3.9 or newer and a full JDK 21. Put `java`, `javac` and `jar` on your PATH or point `JAVA_HOME` at the JDK.

```sh
python build.py test
```

The first build obtains ASM 9.8 and ASM Tree 9.8 from Maven Central and checks their SHA-256 digests. To work offline, set `EMBER_ASM_DIR` to a directory containing `asm-9.8.jar` and `asm-tree-9.8.jar`. A local Maven repository's `org/ow2/asm` directory works too. Existing copies in `build/lib` take precedence and must pass the same checks.

To build without running tests, use `python build.py build`. The output is `build/ember-core.jar` **and the adjacent `build/lib` directory**. Keep them together. The agent loads those libraries through an isolated class loader.

The default tests need no game files. To exercise the listener change, supply your own local, unmodified NeoForge bus 8.0.5 JAR.

```sh
python build.py test --bus /path/to/bus-8.0.5.jar
```

Optional `--java /path/to/java` selects another Java 21 runtime for the tests. The build still uses the configured JDK. Optional `--count 256` sets the number of automatic modules and, when requested, generated event handlers. Use small counts on constrained hosts.

## Try one optimization

Use a disposable test instance. Add **one** argument before the main class in that instance's JVM options.

| JVM argument | Effect |
|---|---|
| `-javaagent:/path/to/ember-core.jar=resolver` | Optimize automatic module graph expansion |
| `-javaagent:/path/to/ember-core.jar=dispatch` | Optimize listener wrapper registration |
| `-javaagent:/path/to/ember-core.jar=resolver,dispatch` | Enable both experiments |

Use the actual JAR path. Quote the entire argument in shells when it contains spaces. On Windows, forward slashes work in Java paths. The agent does not edit the installed JDK or bus JAR. Both changes remain in the selected process once applied. To revert, remove the argument and restart the process.

Check standard error for `[Ember Core] Resolver active` or `[Ember Core] Verified listener factory transformed`. The latter appears only when the target class loads. Confirm the application starts and its listeners behave normally. An unknown option disables the whole agent. A failed target check or missing dependency leaves that target unmodified. JVM startup can still fail if the agent JAR itself is missing, invalid or incompatible with the JVM.

## What changes

### Resolver

The resolver walks the read edges for each module until it reaches a fixed point. On the supported Java 21 implementation, every local automatic module contributes the same set of automatic modules except itself. Suppose a read set already contains automatic module A. Processing A adds every other automatic module. Processing another local automatic module in that same row and pass cannot add anything new.

Ember Core processes the first such module normally. It skips only redundant expansions in that row and pass. Explicit modules and modules from other configurations keep their usual processing. The JVM still performs graph validation. The change applies to subsequent module resolutions, so it cannot accelerate the JVM's own initial boot layer.

The agent checks a normalized SHA-256 fingerprint of `Resolver.makeGraph` and its lambda bodies, plus the instruction layout used by the patch. It ignores debug data, stack-map frames, method order and constant-pool layout. This is a conservative compatibility check, not a proof of all surrounding implementation assumptions. A new vendor build or JDK update may cause the agent to skip the optimization. Unsupported runtimes should be reviewed before accepting new fingerprints.

### Dispatch

NeoForge bus 8.0.5 constructs wrappers for event listeners. Its private factory cache can rebuild a complete map snapshot between successive insertions. The prototype replaces that one cache with a concurrent map. It calls the original wrapper generator outside locks, then uses `putIfAbsent` to publish a winner. Concurrent misses can still create duplicate candidates.

The patch checks the exact target class digest before changing the private field and accessor. It leaves callback bodies, dispatch ordering and the shared `LockHelper` implementation alone. Another tool that reflects on the private field or transforms the same class may be incompatible. The agent observes the first matching class definition only.

## Coverage and limits

- The default suite compares 28 stock and optimized outcomes, including automatic modules, mixed dependency graphs with two parent configurations, and failures for split packages, missing dependencies and cycles. It checks read-set digests or exception classes and requires a real activation marker.
- Guard tests mutate the graph code and a helper in memory and require rejection. They also cover missing agent libraries and an unknown option.
- The optional bus tests use the real 8.0.5 artifact on the class path. They cover static and instance handlers, nested handler creation, invocation errors, failed creation retries and a six-thread first-miss race. They do not exercise a live game loader.
- The tests print operation timings for diagnostics. A single timing can be dominated by class loading or compilation. Run alternating stock and modified launches under matching conditions and compare the median and spread of the actual startup boundary before adopting either change.

No modpack, game binaries or runtime class files are included in this repository. For implementation context, see the [Java 21 instrumentation API](https://docs.oracle.com/en/java/javase/21/docs/api/java.instrument/java/lang/instrument/Instrumentation.html), [OpenJDK module resolver](https://github.com/openjdk/jdk21u/blob/master/src/java.base/share/classes/java/lang/module/Resolver.java), [ASM](https://asm.ow2.io/) and [NeoForge bus](https://github.com/neoforged/Bus).

## Compare launches

Follow the [paired benchmark protocol](benchmarks/README.md) to compare launch times, check responsiveness and track work deferred to first use. The Python summary tool uses only the standard library.

## Ember projects

**Ember Core** · [Ember Lazy](https://github.com/Fnux8890/ember-lazy) · [Ember Native](https://github.com/Fnux8890/ember-native) · [Ember Monitor](https://github.com/Fnux8890/ember-monitor)

These independent experiments are under development. The [MIT license](LICENSE) covers this project's original code. Minecraft and third-party projects remain the property of their respective owners.
