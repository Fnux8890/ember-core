package net.neoforged.bus;
import java.lang.reflect.Method;
import java.lang.invoke.MethodHandles;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventListener;
import org.objectweb.asm.*;
import static org.objectweb.asm.Opcodes.*;

/** Uses the actual factory from the unmodified bus artifact on the test class path. */
public final class FactoryStudy {
    static final AtomicInteger count=new AtomicInteger();
    public static final class Sample extends Event {int x;}
    public static final class Other extends Event {}
    private int hits;
    private static void target(Sample e){e.x += 3;}
    private void bound(Sample e){hits++;e.x++;}
    private static void failure(Sample e){throw new UnsupportedOperationException("test");}
    private static void concurrent(Sample e){count.incrementAndGet();}
    private static void invalid(){}
    private static void freshNested(Sample e){e.x += 3;}
    private static void nested(Sample e) {
        try { EventListenerFactory.create(FactoryStudy.class.getDeclaredMethod("freshNested",Sample.class),null).invoke(e); }
        catch(ReflectiveOperationException ex){throw new AssertionError(ex);}
    }
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static EventListener make(String name,Object o)throws Exception {
        return EventListenerFactory.create(FactoryStudy.class.getDeclaredMethod(name,Sample.class),o);
    }
    static void tests(boolean patched)throws Exception {
        check((EventListenerFactory.class.getDeclaredField("eventListenerFactories").getType()==ConcurrentHashMap.class)==patched);
        Sample e=new Sample();
        var a=make("target",null);var b=make("target",null);
        check(a.getClass()==b.getClass());a.invoke(e);b.invoke(e);
        FactoryStudy x=new FactoryStudy(),y=new FactoryStudy();
        var first=make("bound",x);var second=make("bound",y);
        check(first.getClass()==second.getClass());
        first.invoke(e);second.invoke(e);second.invoke(e);
        make("nested",null).invoke(e);
        check(x.hits==1&&y.hits==2&&e.x==12);
        try{make("failure",null).invoke(e);throw new AssertionError();}catch(UnsupportedOperationException ok){}
        try{a.invoke(new Other());throw new AssertionError();}catch(ClassCastException ok){}
        for(int i=0;i<2;i++){
            try{EventListenerFactory.create(FactoryStudy.class.getDeclaredMethod("invalid"),null);throw new AssertionError();}
            catch(RuntimeException ok){check(ok.getCause() instanceof java.lang.invoke.WrongMethodTypeException);}
        }
        // All workers race a first miss for one key. Only the winning wrapper is returned.
        var barrier=new CyclicBarrier(6);
        var winners=ConcurrentHashMap.<Class<?>>newKeySet();
        try(var pool=Executors.newFixedThreadPool(6)){
            var res=new java.util.ArrayList<Future<Void>>();
            for(int j=0;j<6;j++)res.add(pool.submit(()->{
                barrier.await(10,TimeUnit.SECONDS);
                for(int i=0;i<300;i++){
                    var lst=make("concurrent",null);
                    winners.add(lst.getClass());lst.invoke(new Sample());
                }
                return null;
            }));
            for(var f:res)f.get(15,TimeUnit.SECONDS);
        }
        check(winners.size()==1&&count.get()==1800);
        System.out.println("PASS static instance cache nested-handler exception wrong-event failed-create concurrent-first-miss");
    }
    static Method[] methods(String name,int n)throws Exception {
        var cw=new ClassWriter(0);
        String owner="net/neoforged/bus/"+name;
        cw.visit(V21,ACC_PUBLIC,owner,null,"java/lang/Object",null);
        String param=Type.getInternalName(Sample.class);
        for(int i=0;i<n;i++){
            var mv=cw.visitMethod(ACC_PUBLIC|ACC_STATIC,"handle"+i,"(L"+param+";)V",null,null);
            mv.visitCode();mv.visitVarInsn(ALOAD,0);mv.visitInsn(DUP);
            mv.visitFieldInsn(GETFIELD,param,"x","I");mv.visitInsn(ICONST_1);
            mv.visitInsn(IADD);mv.visitFieldInsn(PUTFIELD,param,"x","I");mv.visitInsn(RETURN);
            mv.visitMaxs(3,1);mv.visitEnd();
        }
        cw.visitEnd();
        return MethodHandles.lookup().defineClass(cw.toByteArray()).getDeclaredMethods();
    }
    public static void main(String[] args)throws Exception {
        tests(Boolean.parseBoolean(args[0]));
        if(args.length==1)return;
        int n=Integer.parseInt(args[1]);
        var warm=methods("Warm",100);
        for(var m:warm)EventListenerFactory.create(m,null);
        var batch=methods("SampleHandlers",n);
        Sample e=new Sample();
        long t=System.nanoTime();
        for(var m:batch)EventListenerFactory.create(m,null).invoke(e);
        long cold=System.nanoTime()-t;
        t=System.nanoTime();
        for(var m:batch)EventListenerFactory.create(m,null).invoke(e);
        long hot=System.nanoTime()-t;
        check(e.x==2*n);
        System.out.printf(java.util.Locale.ROOT,"%s,%d,%.3f,%.3f,%d%n",args[0],n,cold/1e6,hot/1e6,e.x);
    }
}
