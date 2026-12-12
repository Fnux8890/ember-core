import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.function.UnaryOperator;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;

/** Does the patch reject changed or missing methods even on a known Java build? */
public final class GuardTests {
    public static void main(String[] args) throws Exception {
        byte[] runtime;
        try (var stream = Object.class.getResourceAsStream("/java/lang/module/Resolver.class")) {
            runtime = stream.readAllBytes();
        }
        var urls = new URL[]{Path.of(args[0]).toUri().toURL()};
        try (var loader = new URLClassLoader(urls)) {
            @SuppressWarnings("unchecked")
            var patch = (UnaryOperator<byte[]>) loader.loadClass("ember.core.GraphPatch")
                .getConstructor().newInstance();
            patch.apply(runtime);
            for (String prefix : new String[]{"makeGraph", "lambda$makeGraph$"}) {
                var node = new ClassNode();
                new ClassReader(runtime).accept(node, 0);
                var method = node.methods.stream().filter(m -> m.name.startsWith(prefix))
                    .findFirst().orElseThrow();
                method.instructions.insert(new InsnNode(Opcodes.NOP));
                var writer = new ClassWriter(0);
                node.accept(writer);
                try {
                    patch.apply(writer.toByteArray());
                    throw new AssertionError("Unexpected patch on modified " + prefix);
                } catch (IllegalArgumentException expected) {
                    if (!expected.getMessage().contains("fingerprint")) throw expected;
                }
            }
        }
        System.out.println("PASS changed resolver and lambda fallback");
    }
}
