import java.lang.module.*;
import java.util.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import static java.lang.module.ModuleDescriptor.Requires.Modifier.*;

public class GraphTests {
    static final Configuration BOOT=ModuleLayer.boot().configuration();
    static ModuleDescriptor auto(String n) {
        return ModuleDescriptor.newAutomaticModule(n).packages(Set.of("p."+n)).build();
    }
    static Configuration resolve(List<Configuration> parents, List<ModuleDescriptor> descriptors, boolean bind) {
        Map<String,ModuleReference> refs=new TreeMap<>();
        for(var d:descriptors) refs.put(d.name(),new ModuleReference(d,null) {
            public ModuleReader open(){ throw new UnsupportedOperationException(); }
        });
        var finder = new ModuleFinder() {
            public Optional<ModuleReference> find(String n){return Optional.ofNullable(refs.get(n));}
            public Set<ModuleReference> findAll(){return Set.copyOf(refs.values());}
        };
        return bind?Configuration.resolveAndBind(finder,parents,ModuleFinder.of(),refs.keySet()):
                    Configuration.resolve(finder,parents,ModuleFinder.of(),refs.keySet());
    }
    static String signature(Configuration cfg) throws Exception {
        var md=MessageDigest.getInstance("SHA-256");
        for(var m:cfg.modules().stream().sorted(Comparator.comparing(ResolvedModule::name)).toList()){
            String row=m.name()+"="+String.join(",",m.reads().stream().map(ResolvedModule::name).sorted().toList())+"\n";
            md.update(row.getBytes(StandardCharsets.UTF_8));
        }
        return HexFormat.of().formatHex(md.digest());
    }
    static void run(String label, List<Configuration> parents, List<ModuleDescriptor> list,boolean bind) throws Exception {
        long t=System.nanoTime();
        Configuration cfg=resolve(parents,list,bind);
        long elapsed=System.nanoTime()-t;
        if(cfg.modules().size()!=list.size()) throw new AssertionError("module count");
        System.out.println(label+" "+signature(cfg)+" "+elapsed/1000000.0);
    }
    static void invalid(String name, List<ModuleDescriptor> list) {
        try {
            resolve(List.of(BOOT),list,false);
            throw new AssertionError("expected failure");
        } catch(ResolutionException | FindException e) {
            System.out.println(name+" "+e.getClass().getSimpleName()+" 0");
        }
    }
    public static void main(String[] args) throws Exception {
        int n=Integer.parseInt(args[0]);
        var autos=new ArrayList<ModuleDescriptor>();
        for(int i=0;i<n;i++) autos.add(auto("a"+i));
        run("auto"+n,List.of(BOOT),autos,true);
        var parent1=resolve(List.of(BOOT),List.of(auto("p1"),auto("p2")),false);
        var parent2=resolve(List.of(BOOT),List.of(auto("p3"),ModuleDescriptor.newModule("p4").requires(Set.of(TRANSITIVE),"p3").build()),false);
        var parents=List.of(parent1,parent2);
        for(int i=0;i<24;i++) {
            var random=new Random(i);
            var ds=new ArrayList<ModuleDescriptor>();
            for(int j=0;j<i;j++) ds.add(auto("s"+j));
            for(int j=0;j<20;j++){
                var d=ModuleDescriptor.newModule("e"+j);
                if(j>0)d.requires(Set.of(TRANSITIVE),"e"+random.nextInt(j));
                if(i>0)d.requires(Set.of(TRANSITIVE),"s"+random.nextInt(i));
                d.requires("p"+(1+random.nextInt(4)));
                d.requires(Set.of(STATIC),"optional");
                ds.add(d.build());
            }
            run("mixed"+i,parents,ds,i%2==0);
        }
        invalid("split",List.of(auto("alpha"),ModuleDescriptor.newAutomaticModule("beta").packages(Set.of("p.alpha")).build()));
        invalid("missing",List.of(auto("ok"),ModuleDescriptor.newModule("broken").requires("missing").build()));
        invalid("cycle",List.of(auto("ok"),ModuleDescriptor.newModule("one").requires("two").build(),ModuleDescriptor.newModule("two").requires("one").build()));
    }
}
