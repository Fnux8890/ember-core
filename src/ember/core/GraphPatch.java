package ember.core;

import java.util.function.UnaryOperator;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Skip redundant expansion of local automatic modules in the graph closure loop. */
public final class GraphPatch implements UnaryOperator<byte[]> {
    private static final String MODULE = "java/lang/module/ResolvedModule";
    private static final String SIGNATURE = "(Ljava/lang/module/Configuration;)Ljava/util/Map;";

    @Override public byte[] apply(byte[] input) {
        GraphFingerprint.verify(input);
        ClassReader reader = new ClassReader(input);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_FRAMES);
        int[] found = {0};
        reader.accept(new ClassVisitor(ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String desc,
                                                        String signature, String[] exceptions) {
                MethodVisitor output = super.visitMethod(access, name, desc, signature, exceptions);
                if (!name.equals("makeGraph") || !desc.equals(SIGNATURE)) return output;
                return new MethodNode(ASM9, access, name, desc, signature, exceptions) {
                    @Override public void visitEnd() {
                        optimize(this);
                        found[0]++;
                        accept(output);
                    }
                };
            }
        }, 0);
        if (found[0] != 1) throw new IllegalArgumentException("Expected one makeGraph method");
        return writer.toByteArray();
    }

    private static boolean storeAfterCast(AbstractInsnNode insn, int slot, String type) {
        return insn instanceof VarInsnNode store && store.getOpcode() == ASTORE && store.var == slot
            && store.getPrevious() instanceof TypeInsnNode cast && cast.getOpcode() == CHECKCAST
            && type.equals(cast.desc);
    }

    private static void optimize(MethodNode method) {
        // Slots in the verified layout: configuration 1, read set 9, current target 11.
        VarInsnNode row = null;
        VarInsnNode item = null;
        LabelNode next = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (storeAfterCast(insn, 9, "java/util/Set")) {
                if (row != null) throw new IllegalArgumentException("Ambiguous read set");
                row = (VarInsnNode) insn;
            }
            if (row != null && storeAfterCast(insn, 11, MODULE)) {
                if (item != null) throw new IllegalArgumentException("Ambiguous module target");
                item = (VarInsnNode) insn;
            }
            if (item != null && next == null && insn instanceof JumpInsnNode jump
                    && jump.getOpcode() == IFNULL) {
                next = jump.label;
            }
        }
        if (row == null || item == null || next == null) {
            throw new IllegalArgumentException("Unexpected closure loop");
        }

        // Reset on every source row, including later fixed-point passes.
        int seen = method.maxLocals++;
        InsnList reset = new InsnList();
        reset.add(new InsnNode(ICONST_0));
        reset.add(new VarInsnNode(ISTORE, seen));
        method.instructions.insert(row, reset);

        // A first local automatic module A contributes all automatic modules except
        // itself. A is already in this row. Another such module adds nothing new.
        InsnList skip = new InsnList();
        LabelNode normal = new LabelNode();
        skip.add(new VarInsnNode(ALOAD, 11));
        skip.add(new MethodInsnNode(INVOKEVIRTUAL, MODULE, "configuration",
                                    "()Ljava/lang/module/Configuration;", false));
        skip.add(new VarInsnNode(ALOAD, 1));
        skip.add(new JumpInsnNode(IF_ACMPNE, normal));
        skip.add(new VarInsnNode(ALOAD, 11));
        skip.add(new MethodInsnNode(INVOKEVIRTUAL, MODULE, "descriptor",
                                    "()Ljava/lang/module/ModuleDescriptor;", false));
        skip.add(new MethodInsnNode(INVOKEVIRTUAL, "java/lang/module/ModuleDescriptor",
                                    "isAutomatic", "()Z", false));
        skip.add(new JumpInsnNode(IFEQ, normal));
        skip.add(new VarInsnNode(ILOAD, seen));
        skip.add(new JumpInsnNode(IFNE, next));
        skip.add(new InsnNode(ICONST_1));
        skip.add(new VarInsnNode(ISTORE, seen));
        skip.add(normal);
        method.instructions.insert(item, skip);
    }
}
