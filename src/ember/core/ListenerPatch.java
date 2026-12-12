package ember.core;

import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;
import java.util.function.UnaryOperator;

/** Preserve the built-in handle generator. Publish a candidate after construction. */
public final class ListenerPatch implements UnaryOperator<byte[]> {
    static final String OWNER="net/neoforged/bus/EventListenerFactory", KEY="eventListenerFactories",
        OLD="Lnet/neoforged/bus/LockHelper;", MAP="java/util/concurrent/ConcurrentHashMap", DESC="L"+MAP+";",
        FACTORY="(Ljava/lang/reflect/Method;)Ljava/lang/invoke/MethodHandle;";
    public byte[] apply(byte[] src){
        ClassReader cr=new ClassReader(src);
        ClassNode cn=new ClassNode();
        cr.accept(cn,0);
        if(!OWNER.equals(cn.name))throw new IllegalArgumentException();
        int field=0, init=0, method=0;
        for(var f:cn.fields)if(f.name.equals(KEY)&&f.desc.equals(OLD)){
            f.desc=DESC; f.signature=null; field++;
        }
        for(var m:cn.methods) {
            if(m.name.equals("<clinit>")){
                for(var i:m.instructions.toArray()) {
                    if(i instanceof FieldInsnNode set && i.getOpcode()==PUTSTATIC && set.name.equals(KEY)
                            && set.owner.equals(OWNER)&&set.desc.equals(OLD)
                            && i.getPrevious() instanceof MethodInsnNode call && call.name.equals("withHashMap")) {
                        InsnList ctor=new InsnList();
                        ctor.add(new TypeInsnNode(NEW,MAP));ctor.add(new InsnNode(DUP));
                        ctor.add(new MethodInsnNode(INVOKESPECIAL,MAP,"<init>","()V",false));
                        m.instructions.insertBefore(call,ctor);m.instructions.remove(call);set.desc=DESC;
                        m.maxStack=Math.max(2,m.maxStack);
                        init++;
                    }
                }
            } else if(m.name.equals("getEventListenerFactory") && m.desc.equals(FACTORY)){
                method++;
                m.instructions.clear(); m.tryCatchBlocks.clear();
                if(m.localVariables!=null)m.localVariables.clear();
                var hit=new Label(); var publish=new Label();
                m.visitCode();
                m.visitFieldInsn(GETSTATIC,OWNER,KEY,DESC);
                m.visitVarInsn(ALOAD,0);
                m.visitMethodInsn(INVOKEVIRTUAL,MAP,"get","(Ljava/lang/Object;)Ljava/lang/Object;",false);
                m.visitVarInsn(ASTORE,1);
                m.visitVarInsn(ALOAD,1);
                m.visitJumpInsn(IFNONNULL,hit);
                // Construct outside the map's internal locks, matching the original cache.
                m.visitVarInsn(ALOAD,0);
                m.visitMethodInsn(INVOKESTATIC,OWNER,"createWrapper0",FACTORY,false);
                m.visitVarInsn(ASTORE,2);
                m.visitFieldInsn(GETSTATIC,OWNER,KEY,DESC);
                m.visitVarInsn(ALOAD,0); m.visitVarInsn(ALOAD,2);
                m.visitMethodInsn(INVOKEVIRTUAL,MAP,"putIfAbsent","(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",false);
                m.visitVarInsn(ASTORE,1);
                m.visitVarInsn(ALOAD,1);
                m.visitJumpInsn(IFNULL,publish);
                m.visitLabel(hit);
                m.visitFrame(F_APPEND,1,new Object[]{"java/lang/Object"},0,null);
                m.visitVarInsn(ALOAD,1);
                m.visitTypeInsn(CHECKCAST,"java/lang/invoke/MethodHandle");
                m.visitInsn(ARETURN);
                m.visitLabel(publish);
                m.visitFrame(F_APPEND,1,new Object[]{"java/lang/invoke/MethodHandle"},0,null);
                m.visitVarInsn(ALOAD,2);m.visitInsn(ARETURN);
                m.visitMaxs(3,3);m.visitEnd();
            }
        }
        if(field!=1||init!=1||method!=1)throw new IllegalArgumentException("unexpected factory structure");
        ClassWriter writer=new ClassWriter(cr,0);
        cn.accept(writer);
        return writer.toByteArray();
    }
}
