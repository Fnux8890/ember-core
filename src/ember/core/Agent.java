package ember.core;

import java.lang.instrument.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.UnaryOperator;

/**
 * Two independent, opt-in experiments. The agent's ASM libraries are confined to
 * a temporary loader. Transformed classes reference only existing runtime types.
 */
public final class Agent implements ClassFileTransformer {
    private static final String GRAPH = "java/lang/module/Resolver";
    private static final String LISTENERS = "net/neoforged/bus/EventListenerFactory";
    private static final String BUS_CLASS =
        "807424c87435f908d9a75b9fe52b43ab2e2925e97affb7b4e4057c8808485ed0";
    private final Instrumentation instrumentation;
    private final String target;
    private final Class<?> redefined;
    private boolean applied;

    private Agent(Instrumentation instrumentation, String target, Class<?> redefined) {
        this.instrumentation = instrumentation;
        this.target = target;
        this.redefined = redefined;
    }

    private static void log(String message) {
        System.err.println("[Ember Core] " + message);
    }

    public static void premain(String args, Instrumentation inst) {
        if (Runtime.version().feature() != 21) {
            log("Inactive. Java 21 required.");
            return;
        }
        var flags = new HashSet<>(Arrays.asList((args == null ? "" : args).split(",", -1)));
        if (!Set.of("resolver", "dispatch").containsAll(flags)) {
            log("Inactive. Specify resolver, dispatch or resolver,dispatch.");
            return;
        }
        if (flags.contains("resolver")) {
            try {
                var type = Class.forName(GRAPH.replace('/', '.'), false, null);
                if (!inst.isRetransformClassesSupported() || !inst.isModifiableClass(type)) {
                    throw new UnsupportedOperationException("JVM does not allow retransformation");
                }
                var graph = new Agent(inst, GRAPH, type);
                inst.addTransformer(graph, true);
                try {
                    inst.retransformClasses(type);
                } finally {
                    inst.removeTransformer(graph);
                }
                if (graph.applied) log("Resolver active");
            } catch (Exception | LinkageError ex) {
                log("Stock resolver retained. " + ex);
            }
        }
        if (flags.contains("dispatch")) {
            inst.addTransformer(new Agent(inst, LISTENERS, null));
        }
    }

    private static String hash(byte[] input) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
    }

    private static URL library(Path dir, String file, String hash) throws Exception {
        Path path = dir.resolve("lib").resolve(file);
        if (!hash.equals(hash(Files.readAllBytes(path)))) {
            throw new SecurityException("Unexpected dependency " + file);
        }
        return path.toUri().toURL();
    }

    @Override public byte[] transform(ClassLoader loader, String name, Class<?> old,
                                      ProtectionDomain domain, byte[] input) {
        if (!target.equals(name) || old != redefined) return null;
        boolean graph = target.equals(GRAPH);
        if (graph != (loader == null)) return null;
        try {
            if (!graph && !BUS_CLASS.equals(hash(input))) {
                throw new IllegalArgumentException("Unsupported listener factory");
            }
            URL self = Agent.class.getProtectionDomain().getCodeSource().getLocation();
            Path base = Path.of(self.toURI()).getParent();
            URL[] urls = {
                self,
                library(base, "asm-9.8.jar",
                    "876eab6a83daecad5ca67eb9fcabb063c97b5aeb8cf1fca7a989ecde17522051"),
                library(base, "asm-tree-9.8.jar",
                    "14b7880cb7c85eed101e2710432fc3ffb83275532a6a894dc4c4095d49ad59f1")
            };
            try (var isolated = new URLClassLoader(urls, null)) {
                String patch = graph ? "GraphPatch" : "ListenerPatch";
                @SuppressWarnings("unchecked")
                var operation = (UnaryOperator<byte[]>) isolated.loadClass("ember.core." + patch)
                    .getConstructor().newInstance();
                byte[] result = operation.apply(input);
                applied = true;
                if (!graph) log("Verified listener factory transformed");
                return result;
            }
        } catch (Exception | LinkageError ex) {
            log("Skipping " + target + ". " + ex);
            return null;
        } finally {
            if (!graph) instrumentation.removeTransformer(this);
        }
    }
}
