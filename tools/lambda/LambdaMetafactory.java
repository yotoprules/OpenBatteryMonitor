// GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
package java.lang.invoke;

/** Only so that javac accepts lambdas against the API 23 library; D8 turns them into plain classes. */
public class LambdaMetafactory {
    public static CallSite metafactory(MethodHandles.Lookup l, String n, MethodType a, MethodType b, MethodHandle m, MethodType c) { return null; }
    public static CallSite altMetafactory(MethodHandles.Lookup l, String n, MethodType a, Object... b) { return null; }
}

