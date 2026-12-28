import java.lang.invoke.*;

// Launched separately with only the verified jar and numeric inputs.
public class Preview {
    public static void main(String[] a) throws Throwable {
        var type=MethodType.fromMethodDescriptorString("(DDDIIDDDZDD)D",Preview.class.getClassLoader());
        var fn=MethodHandles.publicLookup().findStatic(Class.forName("ru.rovno.limits.LimitMethodsKt"),a[0],type);
        double value=(double)fn.invokeExact(Double.parseDouble(a[1]),Double.parseDouble(a[2]),Double.parseDouble(a[3]),
            Integer.parseInt(a[4]),Integer.parseInt(a[5]),Double.parseDouble(a[6]),Double.parseDouble(a[7]),
            Double.parseDouble(a[8]),Boolean.parseBoolean(a[9]),Double.parseDouble(a[10]),Double.parseDouble(a[11]));
        System.out.println(value);
    }
}
