import java.lang.classfile.*;
import java.lang.classfile.constantpool.*;
import java.lang.constant.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.stream.*;

public class LinkCheck {
    static final String[] API = {"org/bukkit/","io/papermc/","com/destroystokyo/","net/kyori/","org/spigotmc/","net/md_5/","com/google/","org/jetbrains/annotations"};
    static boolean api(String internal){ for (String p: API) if (internal.startsWith(p)) return true; return false; }
    public static void main(String[] a) throws Exception {
        Path plugin = Path.of(a[0]); Path server = Path.of(a[1]);
        List<URL> urls = new ArrayList<>();
        try (Stream<Path> s = Files.walk(server.resolve("libraries"))) { s.filter(p->p.toString().endsWith(".jar")).forEach(p->{try{urls.add(p.toUri().toURL());}catch(Exception e){throw new RuntimeException(e);}}); }
        try (Stream<Path> s = Files.walk(server.resolve("versions"))) { s.filter(p->p.toString().endsWith(".jar")).forEach(p->{try{urls.add(p.toUri().toURL());}catch(Exception e){throw new RuntimeException(e);}}); }
        URLClassLoader cl = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
        Set<String> problems = new TreeSet<>(); int checked = 0;
        Map<String,Set<String>> usedBy = new TreeMap<>();
        try (JarFile jf = new JarFile(plugin.toFile())) {
            for (JarEntry e : Collections.list(jf.entries())) {
                if (!e.getName().endsWith(".class") || !e.getName().startsWith("org/cubexmc/regions/")) continue;
                if (e.getName().contains("/libs/")) continue;
                ClassModel cm = ClassFile.of().parse(jf.getInputStream(e).readAllBytes());
                String self = cm.thisClass().asInternalName();
                for (PoolEntry pe : cm.constantPool()) {
                    String key = null;
                    try {
                        if (pe instanceof ClassEntry ce) {
                            String n = ce.asInternalName(); while (n.startsWith("[")) n = n.substring(1);
                            if (n.startsWith("L") && n.endsWith(";")) n = n.substring(1, n.length()-1);
                            if (!api(n)) continue; key = "class " + n; checked++;
                            Class.forName(n.replace('/', '.'), false, cl);
                        } else if (pe instanceof MemberRefEntry mr) {
                            String owner = mr.owner().asInternalName(); if (owner.startsWith("[")) continue; if (!api(owner)) continue;
                            String name = mr.nameAndType().name().stringValue(); String desc = mr.nameAndType().type().stringValue();
                            key = (pe instanceof FieldRefEntry ? "field " : "method ") + owner + "." + name + desc; checked++;
                            Class<?> c = Class.forName(owner.replace('/', '.'), false, cl);
                            if (pe instanceof FieldRefEntry) { if (!hasField(c, name, desc)) throw new NoSuchFieldException(); }
                            else if (!hasMethod(c, name, desc)) throw new NoSuchMethodException();
                        }
                    } catch (Throwable t) {
                        if (key != null) { problems.add(key + "  [" + t.getClass().getSimpleName() + "]"); usedBy.computeIfAbsent(key, k->new TreeSet<>()).add(self); }
                    }
                }
            }
        }
        System.out.println("checked refs: " + checked + ", unresolved: " + problems.size());
        for (String p : problems) { String k = p.substring(0, p.indexOf("  [")); System.out.println(p + "  <- " + usedBy.get(k)); }
    }
    static String d(Class<?> c){ return c.describeConstable().map(ClassDesc::descriptorString).orElse("?"); }
    static boolean hasField(Class<?> c, String n, String desc){
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) if (f.getName().equals(n) && d(f.getType()).equals(desc)) return true;
            for (Class<?> i : allIfaces(k)) for (Field f : i.getDeclaredFields()) if (f.getName().equals(n) && d(f.getType()).equals(desc)) return true;
        }
        return false;
    }
    static boolean hasMethod(Class<?> c, String n, String desc){
        if (n.equals("<init>")) { for (Constructor<?> k : c.getDeclaredConstructors()) if (MethodTypeDesc.of(ConstantDescs.CD_void, Arrays.stream(k.getParameterTypes()).map(x->ClassDesc.ofDescriptor(d(x))).toArray(ClassDesc[]::new)).descriptorString().equals(desc)) return true; return false; }
        List<Class<?>> all = new ArrayList<>(); for (Class<?> k = c; k != null; k = k.getSuperclass()) { all.add(k); all.addAll(allIfaces(k)); }
        if (c.isInterface()) all.add(Object.class);
        for (Class<?> k : all) for (Method m : k.getDeclaredMethods()) if (m.getName().equals(n) && mdesc(m).equals(desc)) return true;
        return false;
    }
    static String mdesc(Method m){ StringBuilder b = new StringBuilder("("); for (Class<?> p : m.getParameterTypes()) b.append(d(p)); return b.append(")").append(d(m.getReturnType())).toString(); }
    static Set<Class<?>> allIfaces(Class<?> c){ Set<Class<?>> s = new LinkedHashSet<>(); Deque<Class<?>> q = new ArrayDeque<>(List.of(c.getInterfaces())); while(!q.isEmpty()){ Class<?> i=q.pop(); if(s.add(i)) q.addAll(List.of(i.getInterfaces())); } return s; }
}
