package core.jasmin;

import org.junit.Test;

/**
 * Tests for issue #49 (iss-14): correctly generating static method invocations (`invokestatic`).
 * <p>
 * Three concerns are exercised, each with edge cases:
 * <ul>
 *   <li><b>Emission</b> — the right opcode, the target class resolved to its internal name, and the
 *       argument/return descriptors, with <i>no receiver</i> loaded (the one thing that sets a static
 *       call apart from a virtual one).</li>
 *   <li><b>The discarded-result {@code pop}</b> — a call used as a statement must leave the stack at
 *       baseline; a call whose result is consumed (assigned, returned) must not.</li>
 *   <li><b>Execution</b> — the generated class assembles and, run through reflection, produces the
 *       expected value, including when the call is nested, discarded, or feeds an arithmetic op.</li>
 * </ul>
 * Tests build OLLIR inline so they isolate the backend; a couple go through the real front-end
 * ({@link #fromJmm}) to guard against hand-written OLLIR diverging from real instruction shapes.
 */
public class MyStaticInvocationJasminTest extends MyJasminTestEnv {

    // ------------------------------------------------------------- emission

    @Test
    public void emitsInvokestaticWithOwnClassResolvedAndDescriptor() {
        var res = toJasmin(clazz("""
                    .method public static helper(a.i32).i32 {
                        ret.i32 a.i32;
                    }
                    .method public entry(x.i32).i32 {
                        r.i32 :=.i32 invokestatic(Foo, "helper", x.i32).i32;
                        ret.i32 r.i32;
                    }
                """));
        // The class's own simple name must resolve to its fully-qualified internal name,
        // and the descriptor must be (I)I.
        matches("invokestatic targets test/Foo with (I)I", method(res, "entry"),
                "invokestatic\\s+test/Foo/helper\\(I\\)I");
    }

    @Test
    public void resolvesImportedClassToInternalName() {
        // A static call onto an imported class: its short name must expand to the
        // slash-separated import path. Emission only (the class need not exist to run).
        var res = toJasmin("""
                package test;
                import ext.lib.Calc;
                Foo extends Object {
                    .construct "<init>"().V {
                        invokespecial(this."java.lang.Object", "<init>").V;
                    }
                    .method public entry(x.i32).i32 {
                        r.i32 :=.i32 invokestatic(Calc, "twice", x.i32).i32;
                        ret.i32 r.i32;
                    }
                }
                """);
        matches("imported class expands to ext/lib/Calc", method(res, "entry"),
                "invokestatic\\s+ext/lib/Calc/twice\\(I\\)I");
    }

    @Test
    public void loadsArgumentsLeftToRightWithNoReceiver() {
        var res = toJasmin(clazz("""
                    .method public static add(a.i32, b.i32).i32 {
                        ret.i32 a.i32;
                    }
                    .method public entry(a.i32, b.i32).i32 {
                        r.i32 :=.i32 invokestatic(Foo, "add", a.i32, b.i32).i32;
                        ret.i32 r.i32;
                    }
                """));
        var entry = method(res, "entry");
        // Arguments pushed in source order (a=reg1, then b=reg2), then the call.
        matches("args pushed left-to-right before the call", entry,
                "iload\\s+1[\\s\\S]*iload\\s+2[\\s\\S]*invokestatic\\s+test/Foo/add\\(II\\)I");
        // A static call has no receiver: the instance method never loads `this`.
        assertFalse("static call loads no receiver", entry.contains("aload"));
    }

    @Test
    public void zeroArgStaticCallPushesNothingBeforeTheCall() {
        var res = toJasmin(clazz("""
                    .method public static answer().i32 {
                        ret.i32 42.i32;
                    }
                    .method public static entry().i32 {
                        r.i32 :=.i32 invokestatic(Foo, "answer").i32;
                        ret.i32 r.i32;
                    }
                """));
        matches("no-arg static call emits () descriptor", method(res, "entry"),
                "invokestatic\\s+test/Foo/answer\\(\\)I");
    }

    @Test
    public void emitsCorrectDescriptorsForEachArgumentAndReturnType() {
        var res = toJasmin(clazz("""
                    .method public static flag(b.bool).bool {
                        ret.bool b.bool;
                    }
                    .method public static echo(s.String).String {
                        ret.String s.String;
                    }
                    .method public static size(arr.array.i32).i32 {
                        ret.i32 0.i32;
                    }
                    .method public static run().V {
                        ret.V;
                    }
                    .method public callFlag(b.bool).bool {
                        r.bool :=.bool invokestatic(Foo, "flag", b.bool).bool;
                        ret.bool r.bool;
                    }
                    .method public callEcho(s.String).String {
                        r.String :=.String invokestatic(Foo, "echo", s.String).String;
                        ret.String r.String;
                    }
                    .method public callSize(arr.array.i32).i32 {
                        r.i32 :=.i32 invokestatic(Foo, "size", arr.array.i32).i32;
                        ret.i32 r.i32;
                    }
                    .method public callRun().V {
                        invokestatic(Foo, "run").V;
                        ret.V;
                    }
                """));
        matches("boolean descriptor (Z)Z", method(res, "callFlag"),
                "invokestatic\\s+test/Foo/flag\\(Z\\)Z");
        matches("String descriptor", method(res, "callEcho"),
                "invokestatic\\s+test/Foo/echo\\(Ljava/lang/String;\\)Ljava/lang/String;");
        matches("int-array descriptor ([I)I", method(res, "callSize"),
                "invokestatic\\s+test/Foo/size\\(\\[I\\)I");
        matches("void descriptor ()V", method(res, "callRun"),
                "invokestatic\\s+test/Foo/run\\(\\)V");
    }

    // --------------------------------------------------------- discarded pop

    @Test
    public void discardedNonVoidStaticCallIsPopped() {
        var res = toJasmin(clazz("""
                    .method public static helper(a.i32).i32 {
                        ret.i32 a.i32;
                    }
                    .method public entry(x.i32).V {
                        invokestatic(Foo, "helper", x.i32).i32;
                        ret.V;
                    }
                """));
        // The unused int result must be discarded so the stack returns to baseline.
        matches("pop follows the discarded call", method(res, "entry"),
                "invokestatic\\s+test/Foo/helper\\(I\\)I[\\s\\S]*\\bpop\\b");
        assertEquals("exactly one pop", 1, countOccurences(res, "pop"));
    }

    @Test
    public void voidStaticCallStatementIsNotPopped() {
        var res = toJasmin(clazz("""
                    .method public static run().V {
                        ret.V;
                    }
                    .method public entry().V {
                        invokestatic(Foo, "run").V;
                        ret.V;
                    }
                """));
        // Nothing was pushed, so there is nothing to discard.
        assertEquals("a void call leaves nothing to pop", 0, countOccurences(res, "pop"));
    }

    @Test
    public void staticCallResultThatIsAssignedIsNotPopped() {
        var res = toJasmin(clazz("""
                    .method public static helper(a.i32).i32 {
                        ret.i32 a.i32;
                    }
                    .method public entry(x.i32).i32 {
                        r.i32 :=.i32 invokestatic(Foo, "helper", x.i32).i32;
                        ret.i32 r.i32;
                    }
                """));
        // The result is consumed by the store, so it must not be popped.
        assertEquals("a consumed result is never popped", 0, countOccurences(res, "pop"));
    }

    // ------------------------------------------------------------ execution

    @Test
    public void executesStaticCallReturningValue() {
        var res = compile(toJasmin(clazz("""
                    .method public static twice(a.i32).i32 {
                        r.i32 :=.i32 a.i32 +.i32 a.i32;
                        ret.i32 r.i32;
                    }
                    .method public entry(x.i32).i32 {
                        r.i32 :=.i32 invokestatic(Foo, "twice", x.i32).i32;
                        ret.i32 r.i32;
                    }
                """)));
        var ret = res.invoke("entry", Integer.class, 5);
        assertEquals("entry(5) calls twice(5) = 10", Integer.valueOf(10), ret.returnValue());
    }

    @Test
    public void executesZeroArgStaticCall() {
        var res = compile(toJasmin(clazz("""
                    .method public static answer().i32 {
                        ret.i32 42.i32;
                    }
                    .method public entry().i32 {
                        r.i32 :=.i32 invokestatic(Foo, "answer").i32;
                        ret.i32 r.i32;
                    }
                """)));
        var ret = res.invoke("entry", Integer.class);
        assertEquals("entry() returns answer() = 42", Integer.valueOf(42), ret.returnValue());
    }

    @Test
    public void executesWithDiscardedStaticResult() {
        // The call's result is thrown away (then popped). The method must still assemble
        // and run — a missing pop here would risk a VerifyError, a wrong one a crash.
        var res = compile(toJasmin(clazz("""
                    .method public static twice(a.i32).i32 {
                        r.i32 :=.i32 a.i32 +.i32 a.i32;
                        ret.i32 r.i32;
                    }
                    .method public entry(x.i32).i32 {
                        invokestatic(Foo, "twice", x.i32).i32;
                        ret.i32 x.i32;
                    }
                """)));
        var ret = res.invoke("entry", Integer.class, 7);
        assertEquals("discarded call runs; entry returns its own arg", Integer.valueOf(7), ret.returnValue());
    }

    @Test
    public void executesStaticCallResultFeedingArithmetic() {
        // Exercises the static call together with subtraction: 0 - twice(x).
        var res = compile(toJasmin(clazz("""
                    .method public static twice(a.i32).i32 {
                        r.i32 :=.i32 a.i32 +.i32 a.i32;
                        ret.i32 r.i32;
                    }
                    .method public entry(x.i32).i32 {
                        t.i32 :=.i32 invokestatic(Foo, "twice", x.i32).i32;
                        r.i32 :=.i32 0.i32 -.i32 t.i32;
                        ret.i32 r.i32;
                    }
                """)));
        var ret = res.invoke("entry", Integer.class, 6);
        assertEquals("0 - twice(6) = -12", Integer.valueOf(-12), ret.returnValue());
    }

    @Test
    public void executesNestedStaticCallAsArgument() {
        // The result of one static call is the argument of another: twice(twice(x)).
        var res = compile(toJasmin(clazz("""
                    .method public static twice(a.i32).i32 {
                        r.i32 :=.i32 a.i32 +.i32 a.i32;
                        ret.i32 r.i32;
                    }
                    .method public entry(x.i32).i32 {
                        t.i32 :=.i32 invokestatic(Foo, "twice", x.i32).i32;
                        r.i32 :=.i32 invokestatic(Foo, "twice", t.i32).i32;
                        ret.i32 r.i32;
                    }
                """)));
        var ret = res.invoke("entry", Integer.class, 3);
        assertEquals("twice(twice(3)) = 12", Integer.valueOf(12), ret.returnValue());
    }

    @Test
    public void classWithStaticCallsAssembles() {
        var res = toJasmin(clazz("""
                    .method public static helper(a.i32).i32 {
                        ret.i32 a.i32;
                    }
                    .method public entry(x.i32).i32 {
                        r.i32 :=.i32 invokestatic(Foo, "helper", x.i32).i32;
                        ret.i32 r.i32;
                    }
                """));
        var classFile = res.compile();
        assertNotNull("a class using invokestatic should assemble", classFile);
        assertTrue("the assembled .class should exist", classFile.exists());
    }

    // ---------------------------------------------------- front-end integration

    @Test
    public void executesStaticCallFromRealFrontEnd() {
        // Through lexer -> parser -> semantics -> OLLIR -> Jasmin: an instance method
        // calling the class's own static method, the way the localstatic public tests do.
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public static int twice(int a) {
                        return a + a;
                    }
                    public int entry(int x) {
                        return Foo.twice(x);
                    }
                }
                """));
        var ret = res.invoke("entry", Integer.class, 8);
        assertEquals("front-end static call: twice(8) = 16", Integer.valueOf(16), ret.returnValue());
    }
}
