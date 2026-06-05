package core.jasmin;

import org.junit.Test;

/**
 * Tests for issue #50 (iss-15): correctly generating instance method invocations
 * ({@code invokevirtual}), together with the object instantiation they build on
 * ({@code new} + {@code invokespecial <init>}).
 * <p>
 * The concerns exercised, each with edge cases:
 * <ul>
 *   <li><b>invokevirtual emission</b> — the right opcode, the <i>receiver loaded first</i> and the
 *       arguments after it in source order, the dispatch class resolved from the receiver's static
 *       type (own class and imported), and the argument/return descriptors.</li>
 *   <li><b>new emission</b> — {@code new <internal-name>} for the fresh reference, paired with the
 *       separate {@code invokespecial <init>}, and crucially <i>no {@code dup}</i>: OLLIR stores the
 *       reference and the {@code <init>} reloads it, so duplicating it would unbalance the stack.</li>
 *   <li><b>The discarded-result {@code pop}</b> — an instance call used as a statement must leave the
 *       stack at baseline; a void call, or one whose result is consumed, must not be popped.</li>
 *   <li><b>Execution</b> — the generated class assembles and, run through reflection, produces the
 *       expected value: a call on {@code this}, on a {@code new} instance, chained, and with
 *       {@code new} flowing in as an argument (the shapes that were broken before the {@code new}
 *       handler existed).</li>
 * </ul>
 * Tests build OLLIR inline so they isolate the backend; a couple go through the real front-end
 * ({@link #fromJmm}) to guard against hand-written OLLIR diverging from real instruction shapes.
 */
public class MyInstanceInvocationJasminTest extends MyJasminTestEnv {

    // -------------------------------------------------- invokevirtual emission

    @Test
    public void emitsInvokevirtualOnThisResolvedAndDescriptor() {
        var res = toJasmin(clazz("""
                    .method public callee().i32 {
                        ret.i32 1.i32;
                    }
                    .method public entry().i32 {
                        r.i32 :=.i32 invokevirtual(this.Foo, "callee").i32;
                        ret.i32 r.i32;
                    }
                """));
        // The dispatch class is the receiver's static type, resolved to the class's own
        // fully-qualified internal name, and the descriptor must be ()I.
        matches("invokevirtual targets test/Foo with ()I", method(res, "entry"),
                "invokevirtual\\s+test/Foo/callee\\(\\)I");
    }

    @Test
    public void loadsReceiverBeforeArgumentsLeftToRight() {
        var res = toJasmin(clazz("""
                    .method public add(a.i32, b.i32).i32 {
                        ret.i32 a.i32;
                    }
                    .method public entry(a.i32, b.i32).i32 {
                        r.i32 :=.i32 invokevirtual(this.Foo, "add", a.i32, b.i32).i32;
                        ret.i32 r.i32;
                    }
                """));
        // Receiver (this) pushed first, then the arguments in source order (a=reg1, b=reg2),
        // then the call. Unlike a static call, a virtual call always loads a receiver.
        matches("receiver then args, left-to-right, before the call", method(res, "entry"),
                "aload[\\s\\S]*iload\\s+1[\\s\\S]*iload\\s+2[\\s\\S]*invokevirtual\\s+test/Foo/add\\(II\\)I");
    }

    @Test
    public void dispatchesOnReceiverStaticTypeForLocalVariable() {
        // The receiver is a local of the class's own type, not `this`: the dispatch class
        // is still resolved from that operand's static type.
        var res = toJasmin(clazz("""
                    .method public callee().i32 {
                        ret.i32 1.i32;
                    }
                    .method public entry(other.Foo).i32 {
                        r.i32 :=.i32 invokevirtual(other.Foo, "callee").i32;
                        ret.i32 r.i32;
                    }
                """));
        matches("dispatch class comes from the receiver operand's type", method(res, "entry"),
                "invokevirtual\\s+test/Foo/callee\\(\\)I");
    }

    @Test
    public void resolvesImportedReceiverClassToInternalName() {
        // A virtual call onto a parameter of an imported type: its short name must expand
        // to the slash-separated import path. Emission only (the class need not exist to run).
        var res = toJasmin("""
                package test;
                import ext.lib.Calc;
                Foo extends Object {
                    .construct "<init>"().V {
                        invokespecial(this."java.lang.Object", "<init>").V;
                    }
                    .method public entry(c.Calc, x.i32).i32 {
                        r.i32 :=.i32 invokevirtual(c.Calc, "twice", x.i32).i32;
                        ret.i32 r.i32;
                    }
                }
                """);
        matches("imported receiver class expands to ext/lib/Calc", method(res, "entry"),
                "invokevirtual\\s+ext/lib/Calc/twice\\(I\\)I");
    }

    @Test
    public void emitsCorrectDescriptorsForEachArgumentAndReturnType() {
        var res = toJasmin(clazz("""
                    .method public flag(b.bool).bool {
                        ret.bool b.bool;
                    }
                    .method public echo(s.String).String {
                        ret.String s.String;
                    }
                    .method public self(o.Foo).Foo {
                        ret.Foo o.Foo;
                    }
                    .method public run().V {
                        ret.V;
                    }
                    .method public callFlag(b.bool).bool {
                        r.bool :=.bool invokevirtual(this.Foo, "flag", b.bool).bool;
                        ret.bool r.bool;
                    }
                    .method public callEcho(s.String).String {
                        r.String :=.String invokevirtual(this.Foo, "echo", s.String).String;
                        ret.String r.String;
                    }
                    .method public callSelf(o.Foo).Foo {
                        r.Foo :=.Foo invokevirtual(this.Foo, "self", o.Foo).Foo;
                        ret.Foo r.Foo;
                    }
                    .method public callRun().V {
                        invokevirtual(this.Foo, "run").V;
                        ret.V;
                    }
                """));
        matches("boolean descriptor (Z)Z", method(res, "callFlag"),
                "invokevirtual\\s+test/Foo/flag\\(Z\\)Z");
        matches("String descriptor", method(res, "callEcho"),
                "invokevirtual\\s+test/Foo/echo\\(Ljava/lang/String;\\)Ljava/lang/String;");
        matches("class-reference descriptor (Ltest/Foo;)Ltest/Foo;", method(res, "callSelf"),
                "invokevirtual\\s+test/Foo/self\\(Ltest/Foo;\\)Ltest/Foo;");
        matches("void descriptor ()V", method(res, "callRun"),
                "invokevirtual\\s+test/Foo/run\\(\\)V");
    }

    // --------------------------------------------------------- new emission

    @Test
    public void emitsNewPairedWithInvokespecialAndNoDup() {
        var res = toJasmin(clazz("""
                    .method public entry().Foo {
                        t.Foo :=.Foo new(Foo).Foo;
                        invokespecial(t.Foo, "<init>").V;
                        ret.Foo t.Foo;
                    }
                """));
        var entry = method(res, "entry");
        // The fresh reference is created, then initialized by the separate invokespecial.
        matches("new pushes the reference, then <init> is invoked", entry,
                "new\\s+test/Foo[\\s\\S]*invokespecial\\s+test/Foo/<init>\\(\\)V");
        // OLLIR stores the reference and the <init> reloads it, so there must be no dup:
        // a stray copy would leave a value on the stack and unbalance the method.
        assertFalse("new must not dup; the reference is stored and reloaded", entry.contains("dup"));
    }

    @Test
    public void resolvesImportedNewClassToInternalName() {
        // Instantiating an imported class: the short name must expand to the import path.
        // Emission only (the class need not exist to run).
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
        matches("imported class expands to ext/lib/Widget", method(res, "make"),
                "new\\s+ext/lib/Widget");
    }

    // --------------------------------------------------------- discarded pop

    @Test
    public void discardedNonVoidInstanceCallIsPopped() {
        var res = toJasmin(clazz("""
                    .method public callee().i32 {
                        ret.i32 1.i32;
                    }
                    .method public entry().V {
                        invokevirtual(this.Foo, "callee").i32;
                        ret.V;
                    }
                """));
        // The unused int result must be discarded so the stack returns to baseline.
        matches("pop follows the discarded call", method(res, "entry"),
                "invokevirtual\\s+test/Foo/callee\\(\\)I[\\s\\S]*\\bpop\\b");
        assertEquals("exactly one pop", 1, countOccurences(res, "pop"));
    }

    @Test
    public void voidInstanceCallStatementIsNotPopped() {
        var res = toJasmin(clazz("""
                    .method public run().V {
                        ret.V;
                    }
                    .method public entry().V {
                        invokevirtual(this.Foo, "run").V;
                        ret.V;
                    }
                """));
        // A void call pushes no result, so there is nothing to discard.
        assertEquals("a void call leaves nothing to pop", 0, countOccurences(res, "pop"));
    }

    @Test
    public void instanceCallResultThatIsAssignedIsNotPopped() {
        var res = toJasmin(clazz("""
                    .method public callee().i32 {
                        ret.i32 1.i32;
                    }
                    .method public entry().i32 {
                        r.i32 :=.i32 invokevirtual(this.Foo, "callee").i32;
                        ret.i32 r.i32;
                    }
                """));
        // The result is consumed by the store, so it must not be popped.
        assertEquals("a consumed result is never popped", 0, countOccurences(res, "pop"));
    }

    // ------------------------------------------------------------ execution

    @Test
    public void executesInstanceCallOnThisReturningValue() {
        var res = compile(toJasmin(clazz("""
                    .method public callee().i32 {
                        ret.i32 42.i32;
                    }
                    .method public entry().i32 {
                        r.i32 :=.i32 invokevirtual(this.Foo, "callee").i32;
                        ret.i32 r.i32;
                    }
                """)));
        var ret = res.invoke("entry", Integer.class);
        assertEquals("entry() calls this.callee() = 42", Integer.valueOf(42), ret.returnValue());
    }

    @Test
    public void executesInstanceCallWithArguments() {
        var res = compile(toJasmin(clazz("""
                    .method public add(a.i32, b.i32).i32 {
                        r.i32 :=.i32 a.i32 +.i32 b.i32;
                        ret.i32 r.i32;
                    }
                    .method public entry(a.i32, b.i32).i32 {
                        r.i32 :=.i32 invokevirtual(this.Foo, "add", a.i32, b.i32).i32;
                        ret.i32 r.i32;
                    }
                """)));
        var ret = res.invoke("entry", Integer.class, 3, 4);
        assertEquals("add(3, 4) = 7", Integer.valueOf(7), ret.returnValue());
    }

    @Test
    public void executesInstanceCallOnFreshlyConstructedInstance() {
        // The shape that was broken before the `new` handler existed: construct an object,
        // initialize it, then invoke a method on it.
        var res = compile(toJasmin(clazz("""
                    .method public callee().i32 {
                        ret.i32 7.i32;
                    }
                    .method public entry().i32 {
                        t.Foo :=.Foo new(Foo).Foo;
                        invokespecial(t.Foo, "<init>").V;
                        r.i32 :=.i32 invokevirtual(t.Foo, "callee").i32;
                        ret.i32 r.i32;
                    }
                """)));
        var ret = res.invoke("entry", Integer.class);
        assertEquals("new Foo().callee() = 7", Integer.valueOf(7), ret.returnValue());
    }

    @Test
    public void executesChainedInstanceCalls() {
        // The result of one call is the receiver of the next: new Foo().self().val().
        var res = compile(toJasmin(clazz("""
                    .method public self().Foo {
                        ret.Foo this.Foo;
                    }
                    .method public val().i32 {
                        ret.i32 9.i32;
                    }
                    .method public entry().i32 {
                        t.Foo :=.Foo new(Foo).Foo;
                        invokespecial(t.Foo, "<init>").V;
                        s.Foo :=.Foo invokevirtual(t.Foo, "self").Foo;
                        r.i32 :=.i32 invokevirtual(s.Foo, "val").i32;
                        ret.i32 r.i32;
                    }
                """)));
        var ret = res.invoke("entry", Integer.class);
        assertEquals("chained call new Foo().self().val() = 9", Integer.valueOf(9), ret.returnValue());
    }

    @Test
    public void executesInstanceCallWithNewInstanceAsArgument() {
        // A freshly-constructed object flows in as an argument: the receiver is `this`, the
        // argument is `new Foo()`, and the callee returns that argument back.
        var res = compile(toJasmin(clazz("""
                    .method public id(o.Foo).Foo {
                        ret.Foo o.Foo;
                    }
                    .method public entry().Foo {
                        t.Foo :=.Foo new(Foo).Foo;
                        invokespecial(t.Foo, "<init>").V;
                        r.Foo :=.Foo invokevirtual(this.Foo, "id", t.Foo).Foo;
                        ret.Foo r.Foo;
                    }
                """)));
        var instance = res.newInstance();
        var ret = res.invoke(instance, "entry", Object.class);
        assertNotNull("id(new Foo()) returns the constructed object", ret.returnValue());
        assertNotEquals("the returned object is the new one, not the calling instance",
                instance, ret.returnValue());
    }

    @Test
    public void executesWithDiscardedInstanceResult() {
        // The call's result is thrown away (then popped). The method must still assemble and
        // run — a missing pop here would risk a VerifyError, a wrong one a crash.
        var res = compile(toJasmin(clazz("""
                    .method public callee().i32 {
                        ret.i32 5.i32;
                    }
                    .method public entry(x.i32).i32 {
                        invokevirtual(this.Foo, "callee").i32;
                        ret.i32 x.i32;
                    }
                """)));
        var ret = res.invoke("entry", Integer.class, 11);
        assertEquals("discarded call runs; entry returns its own arg", Integer.valueOf(11), ret.returnValue());
    }

    @Test
    public void classWithInstanceCallsAssembles() {
        var res = toJasmin(clazz("""
                    .method public callee().i32 {
                        ret.i32 1.i32;
                    }
                    .method public entry().i32 {
                        r.i32 :=.i32 invokevirtual(this.Foo, "callee").i32;
                        ret.i32 r.i32;
                    }
                """));
        var classFile = res.compile();
        assertNotNull("a class using invokevirtual should assemble", classFile);
        assertTrue("the assembled .class should exist", classFile.exists());
    }

    // ---------------------------------------------------- front-end integration

    @Test
    public void executesInstanceCallOnThisFromRealFrontEnd() {
        // Through lexer -> parser -> semantics -> OLLIR -> Jasmin: an instance method
        // calling another instance method of the same object via `this`.
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int callee() {
                        return 42;
                    }
                    public int entry() {
                        return this.callee();
                    }
                }
                """));
        var ret = res.invoke("entry", Integer.class);
        assertEquals("front-end this.callee() = 42", Integer.valueOf(42), ret.returnValue());
    }

    @Test
    public void executesCallOnNewInstanceFromRealFrontEnd() {
        // Through the real front-end: instantiate the class and call a method on the
        // fresh instance, exercising new + invokespecial + invokevirtual end to end.
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public boolean callee() {
                        return true;
                    }
                    public boolean entry() {
                        return new Foo().callee();
                    }
                }
                """));
        var ret = res.invoke("entry", Boolean.class);
        assertEquals("front-end new Foo().callee() = true", Boolean.TRUE, ret.returnValue());
    }
}
