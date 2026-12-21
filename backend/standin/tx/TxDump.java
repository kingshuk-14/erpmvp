import java.lang.reflect.*; import java.nio.file.*; import java.util.*; import java.util.stream.*;
import org.springframework.transaction.annotation.Transactional;
public class TxDump { public static void main(String[] a) throws Exception {
  Path root=Path.of(a[0]); List<String> out=new ArrayList<>();
  try (Stream<Path> s=Files.walk(root.resolve("com"))) { for (Path p:(Iterable<Path>)s.filter(f->f.toString().endsWith(".class")).sorted()::iterator) {
    String n=root.relativize(p).toString().replace('/','.').replaceAll("\\.class$","");
    Class<?> c=Class.forName(n);
    StringBuilder ifs=new StringBuilder(); for(Class<?> i:c.getInterfaces()) ifs.append(i.getName()).append(",");
    out.add("C\t"+n+"\t"+(c.getSuperclass()==null?"-":c.getSuperclass().getName())+"\t"+ifs+"\t"+c.isInterface());
    Transactional ct=c.getAnnotation(Transactional.class);
    for (Method m:c.getDeclaredMethods()) { Transactional t=m.getAnnotation(Transactional.class); if(t==null) t=ct;
      boolean map=false; for(var an:m.getAnnotations()) if(an.annotationType().getSimpleName().endsWith("Mapping")) map=true;
      out.add("M\t"+n+"\t"+m.getName()+"\t"+(t==null?"none":t.propagation().name())+"\t"+(map&&c.isAnnotationPresent(org.springframework.web.bind.annotation.RestController.class)));
    } } }
  Files.write(Path.of(a[1]),out);
}}
