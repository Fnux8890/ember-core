package ember.core;

import java.util.function.UnaryOperator;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Change only the listener wrapper cache in the fingerprinted bus class. */
public final class ListenerPatch implements UnaryOperator<byte[]> {
    private static final String OWNER = "net/neoforged/bus/EventListenerFactory";
    private static final String KEY = "eventListenerFactories";
    private static final String OLD = "Lnet/neoforged/bus/LockHelper;";
    private static final String MAP = "java/util/concurrent/ConcurrentHashMap";
    private static final String DESC = "L" + MAP + ";";
    private static final String FACTORY = "(Ljava/lang/reflect/Method;)Ljava/lang/invoke/MethodHandle;";

    @Override public byte[] apply(byte[] input) {
        ClassReader reader = new ClassReader(input);
        ClassNode node = new ClassNode();
        reader.accept(node, 0);
        if (!OWNER.equals(node.name)) throw new IllegalArgumentException("Unexpected listener class");
        int fields = 0, initializers = 0, accessors = 0;
        for (FieldNode field : node.fields) {
            if (field.name.equals(KEY) && field.desc.equals(OLD)) {
                field.desc = DESC;
                field.signature = null;
                fields++;
            }
        }
        for (MethodNode method : node.methods) {
            if (method.name.equals("<clinit>")) {
                initializers += initializeMap(method);
            } else if (method.name.equals("getEventListenerFactory") && method.desc.equals(FACTORY)) {
                replaceLookup(method);
                accessors++;
            }
        }
        if (fields != 1 || initializers != 1 || accessors != 1) {
            throw new IllegalArgumentException("Unexpected factory structure");
        }
        ClassWriter writer = new ClassWriter(reader, 0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static int initializeMap(MethodNode method) {
        int count = 0;
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn instanceof FieldInsnNode set && insn.getOpcode() == PUTSTATIC
                    && set.name.equals(KEY) && set.owner.equals(OWNER) && set.desc.equals(OLD)
                    && insn.getPrevious() instanceof MethodInsnNode call && call.name.equals("withHashMap")) {
                InsnList ctor = new InsnList();
                ctor.add(new TypeInsnNode(NEW, MAP));
                ctor.add(new InsnNode(DUP));
                ctor.add(new MethodInsnNode(INVOKESPECIAL, MAP, "<init>", "()V", false));
                method.instructions.insertBefore(call, ctor);
                method.instructions.remove(call);
                set.desc = DESC;
                method.maxStack = Math.max(2, method.maxStack);
                count++;
            }
        }
        return count;
    }

    private static void replaceLookup(MethodNode m) {
        m.instructions.clear();
        m.tryCatchBlocks.clear();
        if (m.localVariables != null) m.localVariables.clear();
        Label hit = new Label(), publish = new Label();
        m.visitCode();
        m.visitFieldInsn(GETSTATIC, OWNER, KEY, DESC);
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKEVIRTUAL, MAP, "get", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        m.visitVarInsn(ASTORE, 1);
        m.visitVarInsn(ALOAD, 1);
        m.visitJumpInsn(IFNONNULL, hit);

        // Generate the candidate outside map locks. Another thread can publish first.
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKESTATIC, OWNER, "createWrapper0", FACTORY, false);
        m.visitVarInsn(ASTORE, 2);
        m.visitFieldInsn(GETSTATIC, OWNER, KEY, DESC);
        m.visitVarInsn(ALOAD, 0);
        m.visitVarInsn(ALOAD, 2);
        m.visitMethodInsn(INVOKEVIRTUAL, MAP, "putIfAbsent",
                          "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false);
        m.visitVarInsn(ASTORE, 1);
        m.visitVarInsn(ALOAD, 1);
        m.visitJumpInsn(IFNULL, publish);
        m.visitLabel(hit);
        m.visitFrame(F_APPEND, 1, new Object[]{"java/lang/Object"}, 0, null);
        m.visitVarInsn(ALOAD, 1);
        m.visitTypeInsn(CHECKCAST, "java/lang/invoke/MethodHandle");
        m.visitInsn(ARETURN);
        m.visitLabel(publish);
        m.visitFrame(F_APPEND, 1, new Object[]{"java/lang/invoke/MethodHandle"}, 0, null);
        m.visitVarInsn(ALOAD, 2);
        m.visitInsn(ARETURN);
        m.visitMaxs(3, 3);
        m.visitEnd();
    }
}
