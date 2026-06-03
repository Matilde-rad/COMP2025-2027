package core.jasmin;

import org.junit.Test;

/**
 * Tests for the class-structure checklist item (issue #36): the class header, the super class,
 * and the generated {@code <init>} constructor.
 */
public class MyClassStructureJasminTest extends MyJasminTestEnv {

    @Test
    public void classIsAlwaysDeclaredPublic() {
        var code = toJasmin(clazz("")).getJasminCode();
        // Required by the grader even when the source class is not public.
        matches("class is declared public", code, "\\.class\\s+public\\s+test/Foo");
    }

    @Test
    public void superDefaultsToObjectWhenThereIsNoExtends() {
        var code = toJasmin(clazz("")).getJasminCode();
        matches("super defaults to java/lang/Object", code, "\\.super\\s+java/lang/Object");
    }

    @Test
    public void superClassFromExtendsIsResolvedToFullName() {
        var code = toJasmin("""
                package test;
                import pkg.Bar;
                Foo extends Bar {
                    .construct "<init>"().V {
                        invokespecial(this."pkg.Bar", "<init>").V;
                    }
                }
                """).getJasminCode();
        matches("super resolved to slash-separated full name", code, "\\.super\\s+pkg/Bar");
    }

    @Test
    public void constructorCallsSuperInit() {
        var ctor = method(toJasmin(clazz("")), "<init>");
        matches("loads this before the super call", ctor, "aload\\s+0");
        matches("chains to Object's <init>", ctor, "invokespecial\\s+java/lang/Object/<init>\\(\\)V");
    }

    @Test
    public void constructorEndsWithReturnAndIsClosed() {
        var ctor = method(toJasmin(clazz("")), "<init>");
        matches("void constructor has a trailing return", ctor, "\\breturn\\b");
        matches("constructor block is closed", ctor, "\\.end method");
    }
}
