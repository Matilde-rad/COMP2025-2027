package core.jasmin;

import org.junit.Test;

/**
 * Tests for the method-structure checklist item (issue #37): the {@code .method} header
 * (modifiers, name, parameter and return descriptors) and the void-return safety net.
 */
public class MyMethodStructureJasminTest extends MyJasminTestEnv {

    @Test
    public void headerHasParameterAndReturnDescriptors() {
        var block = method(toJasmin(clazz("""
                    .method public add(a.i32, b.i32).i32 {
                        ret.i32 a.i32;
                    }
                """)), "add");
        matches("(II)I signature", block, "\\.method\\s+public\\s+add\\(II\\)I");
    }

    @Test
    public void mixedParameterAndReturnDescriptors() {
        var block = method(toJasmin(clazz("""
                    .method public mixed(n.i32, ok.bool, s.String, vals.array.i32).String {
                        ret.String s.String;
                    }
                """)), "mixed");
        // int->I, bool->Z, String->Ljava/lang/String;, int[]->[I, return String
        matches("mixed descriptors are concatenated", block,
                "\\.method\\s+public\\s+mixed\\(IZLjava/lang/String;\\[I\\)Ljava/lang/String;");
    }

    @Test
    public void staticModifierIsEmitted() {
        var block = method(toJasmin(clazz("""
                    .method public static st(a.i32).i32 {
                        ret.i32 a.i32;
                    }
                """)), "st");
        matches("static keyword present", block, "\\.method\\s+public\\s+static\\s+st");
    }

    @Test
    public void privateAndProtectedModifiersCarryOver() {
        var res = toJasmin(clazz("""
                    .method private priv().i32 {
                        ret.i32 0.i32;
                    }
                    .method protected prot().i32 {
                        ret.i32 0.i32;
                    }
                """));
        matches("private modifier", method(res, "priv"), "\\.method\\s+private\\s+priv");
        matches("protected modifier", method(res, "prot"), "\\.method\\s+protected\\s+prot");
    }

    @Test
    public void voidMethodWithoutReturnGetsOneAdded() {
        // The OLLIR body has no `ret`; the generator must append a trailing `return`,
        // otherwise the method would not assemble.
        var block = method(toJasmin(clazz("""
                    .method public p().V {
                        x.i32 :=.i32 1.i32;
                    }
                """)), "p");
        matches("implicit void return added", block, "\\breturn\\b");
        matches("method block is closed", block, "\\.end method");
    }

    @Test
    public void referenceReturnUsesAreturn() {
        var block = method(toJasmin(clazz("""
                    .method public self(s.String).String {
                        ret.String s.String;
                    }
                """)), "self");
        matches("a String (reference) return uses areturn", block, "\\bareturn\\b");
    }
}
