package ember.core;

import java.security.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Hash code and references, independently of VM constant-pool layout and method order. */
final class GraphFingerprint {
    private static final String EXPECTED =
        "8fb5b2356f3dc67cac4a76beec74799dbf9c761db684c8a84b93b73a68951aac";

    static void verify(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!"java/lang/module/Resolver".equals(node.name)) {
            throw new IllegalArgumentException("Unexpected resolver");
        }
        // The resolver and its lambda bodies together establish the edge set.
        ClassWriter writer = new ClassWriter(0);
        writer.visit(node.version, node.access, node.name, null, node.superName, null);
        node.methods.stream()
            .filter(m -> m.name.equals("makeGraph") || m.name.startsWith("lambda$makeGraph$"))
            .sorted(Comparator.comparing(m -> m.name + m.desc))
            .forEach(m -> m.accept(writer));
        writer.visitEnd();
        String actual;
        try {
            actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(writer.toByteArray()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        if (!EXPECTED.equals(actual)) {
            throw new IllegalArgumentException("Unsupported Java 21 graph fingerprint " + actual);
        }
    }
}
