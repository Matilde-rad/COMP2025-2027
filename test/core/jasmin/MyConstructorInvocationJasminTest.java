package core.jasmin;

import org.junit.Test;

/**
 * Tests for issue #51 (iss-16): correctly generating constructor invocations without arguments,
 * the {@code new Foo()} expression. In OLLIR this is two instructions — {@code new(Foo).Foo}, which
 * pushes the fresh, uninitialized reference, and {@code invokespecial(t.Foo, "<init>").V}, which
 * initializes it in place — so the backend has to emit both, in order, and resolve the class name
 * for each.
 * <p>
 * The concerns exercised, each with edge cases:
 * <ul>
 *   <li><b>{@code new} emission</b> — {@code new <internal-name>} for the constructed class, with the
 *       short name resolved to its slash-separated internal form (own class and imported).</li>
 *   <li><b>{@code invokespecial <init>} emission</b> — the descriptor is exactly {@code ()V} (the
 *       constructor takes no arguments), the dispatch class is resolved from the constructed operand's
 *       static type rather than a literal, and it is the constructed class's <i>own</i> {@code <init>}
 *       even when that class extends another.</li>
 *   <li><b>No {@code dup}</b> — OLLIR stores the reference into a register and the {@code <init>}
 *       reloads it, so a {@code dup} would leave a stray copy and unbalance the stack.</li>
 *   <li><b>Limits</b> — a bare construction needs a stack depth of one for the reference.</li>
 *   <li><b>Execution</b> — the generated class assembles and, run through reflection, yields a fresh,
 *       non-null instance of the right class, with each construction producing a distinct object.</li>
 * </ul>
 * Tests build OLLIR inline so they isolate the backend; a couple go through the real front-end
 * ({@link #fromJmm}) to guard against hand-written OLLIR diverging from real instruction shapes.
 */
public class MyConstructorInvocationJasminTest extends MyJasminTestEnv {

    // ------------------------------------------------------- new + <init> emission

    @Test
    public void emitsNewThenInvokespecialInitWithVoidDescriptor() {
        var res = toJasmin(clazz("""
                    .method public entry().Foo {
                        t.Foo :=.Foo new(Foo).Foo;
                        invokespecial(t.Foo, "<init>").V;
                        ret.Foo t.Foo;
                    }
                """));
        // The fresh reference is created, then the no-argument constructor initializes it.
        // The descriptor is exactly ()V: a constructor without arguments returns void.
        matches("new pushes the reference, then its ()V <init> runs", method(res, "entry"),
                "new\\s+test/Foo[\\s\\S]*invokespecial\\s+test/Foo/<init>\\(\\)V");
    }

    @Test
    public void doesNotEmitDupForConstruction() {
        var res = toJasmin(clazz("""
                    .method public entry().Foo {
                        t.Foo :=.Foo new(Foo).Foo;
                        invokespecial(t.Foo, "<init>").V;
                        ret.Foo t.Foo;
                    }
                """));
        // OLLIR stores the reference and the <init> reloads it; a stray dup would leave a
        // copy on the stack and unbalance the method.
        assertFalse("construction must not dup the reference", method(res, "entry").contains("dup"));
    }

    @Test
    public void invokespecialInitClassComesFromConstructedOperandType() {
        // The <init>'s class is not a literal in the OLLIR: it is resolved from the static
        // type of the operand passed as the receiver of the invokespecial.
        var res = toJasmin(clazz("""
                    .method public entry().Foo {
                        obj.Foo :=.Foo new(Foo).Foo;
                        invokespecial(obj.Foo, "<init>").V;
                        ret.Foo obj.Foo;
                    }
                """));
        matches("init class resolved from the constructed operand's type", method(res, "entry"),
                "invokespecial\\s+test/Foo/<init>\\(\\)V");
    }

    @Test
    public void resolvesImportedConstructedClassAndItsInit() {
        // Instantiating an imported class: both the `new` and the `<init>` must expand the short
        // name to the slash-separated import path. Emission only (the class need not exist to run).
        var res = toJasmin("""
                package test;
                import ext.lib.Widget;
                Foo extends Object {
                    .construct "<init>"().V {
                        invokespecial(this."java.lang.Object", "<init>").V;
                    }
                    .method public make().Widget {
                        w.Widget :=.Widget new(Widget).Widget;
                        invokespecial(w.Widget, "<init>").V;
                        ret.Widget w.Widget;
                    }
                }
                """);
        var make = method(res, "make");
        matches("imported class expands to ext/lib/Widget on new", make, "new\\s+ext/lib/Widget");
        matches("imported class expands to ext/lib/Widget on <init>", make,
                "invokespecial\\s+ext/lib/Widget/<init>\\(\\)V");
    }

    @Test
    public void constructsOwnInitEvenWhenClassExtendsAnother() {
        // `new Foo()` calls Foo's own <init>, not the superclass's, even when Foo extends Bar.
        var res = toJasmin("""
                package test;
                import pkg.Bar;
                Foo extends Bar {
                    .construct "<init>"().V {
                        invokespecial(this."pkg.Bar", "<init>").V;
                    }
                    .method public make().Foo {
                        f.Foo :=.Foo new(Foo).Foo;
                        invokespecial(f.Foo, "<init>").V;
                        ret.Foo f.Foo;
                    }
                }
                """);
        matches("construction invokes the class's own <init>, not the super's", method(res, "make"),
                "invokespecial\\s+test/Foo/<init>\\(\\)V");
    }

    // --------------------------------------------------------------------- limits

    @Test
    public void bareConstructionNeedsStackDepthOfOne() {
        var res = toJasmin(clazz("""
                    .method public entry().Foo {
                        t.Foo :=.Foo new(Foo).Foo;
                        invokespecial(t.Foo, "<init>").V;
                        ret.Foo t.Foo;
                    }
                """));
        // The fresh reference is the only thing on the stack at the deepest point: one slot for
        // the new, then one for the aload that feeds the <init>, then one for the areturn.
        assertEquals("a bare construction reaches a stack depth of one", 1, limitStack(res, "entry"));
    }

    // ------------------------------------------------------------------- assembly

    @Test
    public void classWithConstructionAssembles() {
        var res = toJasmin(clazz("""
                    .method public entry().Foo {
                        t.Foo :=.Foo new(Foo).Foo;
                        invokespecial(t.Foo, "<init>").V;
                        ret.Foo t.Foo;
                    }
                """));
        var classFile = res.compile();
        assertNotNull("a class that constructs an object should assemble", classFile);
        assertTrue("the assembled .class should exist", classFile.exists());
    }

    // ------------------------------------------------------------------ execution

    @Test
    public void executesConstructionReturningFreshInstance() {
        var res = compile(toJasmin(clazz("""
                    .method public entry().Foo {
                        t.Foo :=.Foo new(Foo).Foo;
                        invokespecial(t.Foo, "<init>").V;
                        ret.Foo t.Foo;
                    }
                """)));
        var ret = res.invoke("entry", Object.class);
        assertNotNull("new Foo() yields a non-null instance", ret.returnValue());
        assertEquals("the instance is of the constructed class", "test.Foo",
                ret.returnValue().getClass().getName());
    }

    @Test
    public void eachConstructionProducesADistinctInstance() {
        // Two invocations construct independently: a fresh object each time, never aliased.
        var res = compile(toJasmin(clazz("""
                    .method public entry().Foo {
                        t.Foo :=.Foo new(Foo).Foo;
                        invokespecial(t.Foo, "<init>").V;
                        ret.Foo t.Foo;
                    }
                """)));
        var first = res.invoke("entry", Object.class).returnValue();
        var second = res.invoke("entry", Object.class).returnValue();
        assertNotNull("first construction is non-null", first);
        assertNotNull("second construction is non-null", second);
        assertNotEquals("each construction is a distinct object", first, second);
    }

    @Test
    public void executesConstructionFromRealFrontEnd() {
        // Through lexer -> parser -> semantics -> OLLIR -> Jasmin: construct the class and call a
        // method on the fresh instance, proving new + invokespecial <init> runs end to end.
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int value() {
                        return 7;
                    }
                    public int entry() {
                        Foo f;
                        f = new Foo();
                        return f.value();
                    }
                }
                """));
        var ret = res.invoke("entry", Integer.class);
        assertEquals("front-end new Foo().value() = 7", Integer.valueOf(7), ret.returnValue());
    }
}
