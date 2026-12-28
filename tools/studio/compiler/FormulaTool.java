import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler;
import org.jetbrains.kotlin.cli.common.ExitCode;
import org.jetbrains.kotlin.cli.jvm.compiler.*;
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer;
import org.jetbrains.kotlin.com.intellij.psi.PsiElement;
import org.jetbrains.kotlin.config.CompilerConfiguration;
import org.jetbrains.kotlin.psi.*;
import org.jetbrains.org.objectweb.asm.ClassReader;
import org.jetbrains.org.objectweb.asm.tree.*;
import static org.jetbrains.org.objectweb.asm.Opcodes.*;

/** Only this compiler process sees unverified sources. Never load the candidate class here. */
public final class FormulaTool {
    static final String OWNER = "ru/rovno/limits/LimitMethodsKt";
    static final String DESC = "(DDDIIDDDZDD)D";
    static final Set<String> MATH = Set.of("min","max","abs","floor","ceil","round","sqrt","pow","roundToInt");
    static final Set<String> NAMES = Set.of("Double","Int","Long","Float","Boolean","toDouble","toInt",
        "toLong","toFloat","minOf","maxOf","coerceIn","coerceAtLeast","coerceAtMost");
    static void require(boolean valid,String message) {
        if(!valid) throw new IllegalArgumentException(message);
    }

    // Kotlin's own PSI catches disallowed references even in dead or inlined branches.
    static void sourceCheck(String text,Set<String> expected) {
        var disposable=Disposer.newDisposable();
        try {
            var env=KotlinCoreEnvironment.createForProduction(disposable,new CompilerConfiguration(),EnvironmentConfigFiles.JVM_CONFIG_FILES);
            KtFile file=new KtPsiFactory(env.getProject(),false).createFile("LimitMethods.kt",text);
            require(file.getDeclarations().size()==expected.size(),"Допускаются только заданные функции");
            for(var d:file.getDeclarations()){
                require(d instanceof KtNamedFunction && expected.contains(d.getName()),"Лишнее объявление");
                var f=(KtNamedFunction)d;
                var allowed=new HashSet<String>(NAMES);
                allowed.addAll(MATH);
                for(var param:f.getValueParameters()) allowed.add(param.getName());
                require(f.hasBlockBody() && f.getAnnotationEntries().isEmpty(),"Ожидается тело числовой функции");
                f.getBodyExpression().accept(new KtTreeVisitorVoid(){
                    @Override public void visitElement(PsiElement e) {
                        if(e instanceof KtProperty p && p.isLocal()) allowed.add(p.getName());
                        boolean bad=e instanceof KtLoopExpression || e instanceof KtLambdaExpression ||
                            e instanceof KtNamedFunction || e instanceof KtClassOrObject ||
                            e instanceof KtClassLiteralExpression || e instanceof KtCallableReferenceExpression ||
                            e instanceof KtStringTemplateExpression || e instanceof KtAnnotationEntry ||
                            e instanceof KtTryExpression || e instanceof KtThrowExpression ||
                            e instanceof KtThisExpression || e instanceof KtSuperExpression ||
                            e instanceof KtNameReferenceExpression ref && !allowed.contains(ref.getReferencedName());
                        if(bad){
                            int line=1+(int)text.substring(0,e.getTextOffset()).chars().filter(c->c=='\n').count();
                            throw new IllegalArgumentException(f.getName()+", строка "+line+" · недоступно "+e.getText().split("\n")[0]);
                        }
                        super.visitElement(e);
                    }
                });
            }
        } finally { Disposer.dispose(disposable); }
    }

    static boolean allowedCall(MethodInsnNode m) {
        if(m.getOpcode()!=INVOKESTATIC || m.itf) return false;
        if(m.owner.equals("java/lang/Math") && MATH.contains(m.name))
            return m.desc.matches("\\(([DIJF])\\1?\\)[DIJF]");
        if(m.owner.equals("kotlin/ranges/RangesKt") && Set.of("coerceIn","coerceAtLeast","coerceAtMost").contains(m.name))
            return m.desc.matches("\\(([DIJF])\\1\\1?\\)\\1");
        return m.owner.equals("kotlin/math/MathKt") && m.name.equals("roundToInt") && m.desc.matches("\\([DF]\\)I");
    }

    // Fail closed on every unknown opcode, owner, descriptor, field, initializer or companion class.
    static void bytecodeCheck(byte[] bytes,Set<String> expected) {
        var c=new ClassNode();
        new ClassReader(bytes).accept(c,0);
        require(c.name.equals(OWNER) && c.superName.equals("java/lang/Object") && c.interfaces.isEmpty()
            && c.fields.isEmpty() && c.methods.size()==expected.size(),"Обнаружено дополнительное состояние");
        for(var m:c.methods){
            require(expected.contains(m.name) && m.desc.equals(DESC) && m.access==(ACC_PUBLIC|ACC_STATIC|ACC_FINAL)
                && m.tryCatchBlocks.isEmpty() && m.instructions.size()<=3000,"Недопустимый метод "+m.name);
            Set<LabelNode> seen=new HashSet<>();
            int line=0;
            for(var i:m.instructions) {
                if(i instanceof LabelNode l) { seen.add(l); continue; }
                if(i instanceof LineNumberNode n) { line=n.line; continue; }
                if(i instanceof FrameNode) continue;
                int op=i.getOpcode();
                boolean safe=op==NOP || op>=ICONST_M1 && op<=SIPUSH ||
                    op>=ILOAD && op<=DLOAD || op>=ISTORE && op<=DSTORE ||
                    op>=POP && op<=DCMPG || op==DRETURN ||
                    i instanceof LdcInsnNode n && n.cst instanceof Number ||
                    i instanceof JumpInsnNode j && op>=IFEQ && op<=GOTO && op!=IF_ACMPEQ && op!=IF_ACMPNE && !seen.contains(j.label) ||
                    i instanceof MethodInsnNode call && allowedCall(call);
                if(i instanceof TableSwitchInsnNode t) safe=!seen.contains(t.dflt) && Collections.disjoint(seen,t.labels);
                if(i instanceof LookupSwitchInsnNode t) safe=!seen.contains(t.dflt) && Collections.disjoint(seen,t.labels);
                require(safe,m.name+", строка "+line+" · недоступная операция "+
                    (i instanceof MethodInsnNode call ? call.owner+"."+call.name : op));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        Path src=Path.of(args[0]),out=Path.of(args[1]).toAbsolutePath();
        Files.createDirectories(out.getParent());
        Path tmp=Files.createTempFile(out.getParent(),"candidate-",".jar");
        int status=0;
        try {
            String text=Files.readString(src).replace("\r\n","\n");
            var names=Set.of(text.lines().findFirst().orElseThrow().substring("// v1 ".length()).split(" "));
            String stdlib=Path.of(kotlin.Unit.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
            var result=new K2JVMCompiler().exec(System.err,"-no-stdlib","-no-reflect","-classpath",stdlib,
                "-jvm-target","17","-module-name","rovno_limits","-d",tmp.toString(),src.toString());
            if(result!=ExitCode.OK) status=1;
            else {
                sourceCheck(text,names);
                try(var jar=new JarFile(tmp.toFile())) {
                    require(jar.stream().allMatch(e->Set.of(OWNER+".class","META-INF/MANIFEST.MF","META-INF/rovno_limits.kotlin_module")
                        .contains(e.getName())),"Обнаружены дополнительные классы");
                    bytecodeCheck(jar.getInputStream(jar.getJarEntry(OWNER+".class")).readAllBytes(),names);
                }
                Files.move(tmp,out,StandardCopyOption.REPLACE_EXISTING);
            }
        } catch(IllegalArgumentException ex) {
            System.err.println("Песочница · "+ex.getMessage()); status=2;
        } finally { Files.deleteIfExists(tmp); }
        if(status!=0) System.exit(status);
    }
}
