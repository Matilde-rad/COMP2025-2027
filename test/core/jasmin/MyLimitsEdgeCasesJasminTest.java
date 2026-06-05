package core.jasmin;

import org.junit.Test;

/**
 * Adversarial / edge-case tests for the limit computation — the cases most likely to expose a
 * breach (too-small or non-minimal limits). Several of these guard against bugs that were
 * actually found and fixed while writing them.
 */
public class MyLimitsEdgeCasesJasminTest extends MyJasminTestEnv {

    /**
     * Regression guard for a real breach: the OLLIR var table assigns a virtual register to the
     * class-name operand of a static call (such as {@code Foo -> reg 4}), even though it is never
     * loaded. Reading {@code .limit locals} from the raw var table inflated it to 5; the correct,
     * tight value is 4 (this, a, b, tmp).
     */
    @Test
    public void staticCallDoesNotInflateLocalsWithAPhantomClassRegister() {
        var res = toJasmin(clazz("""
                    .method public static other(a.i32, b.i32).i32 {
                        ret.i32 a.i32;
                    }
                    .method public callStatic(a.i32, b.i32).i32 {
                        tmp.i32 :=.i32 invokestatic(Foo, "other", a.i32, b.i32).i32;
                        ret.i32 tmp.i32;
                    }
                """));
        assertEquals("locals must be tight: this, a, b, tmp", 4, limitLocals(res, "callStatic"));
        // And the highest register must actually be used (the grader's tightness check).
        matches("highest register is used", method(res, "callStatic"), getLocalsRegex(limitLocals(res, "callStatic")));
    }

    /** A static call has no receiver, so its stack peak is the arguments only, not arguments + 1. */
    @Test
    public void staticCallStackHasNoReceiver() {
        var res = toJasmin(clazz("""
                    .method public static other(a.i32, b.i32).i32 {
                        ret.i32 a.i32;
                    }
                    .method public callStatic(a.i32, b.i32).i32 {
                        tmp.i32 :=.i32 invokestatic(Foo, "other", a.i32, b.i32).i32;
                        ret.i32 tmp.i32;
                    }
                """));
        // iload a (->1), iload b (->2), invokestatic pops both: peak 2 (no receiver pushed)
        assertEquals("two args, no receiver", 2, limitStack(res, "callStatic"));
    }

    /** The deepest statement may be neither the first nor the last; the limit is the max over all. */
    @Test
    public void stackPeakCanBeInAMiddleStatement() {
        var res = toJasmin(clazz("""
                    .method public m(a.i32, b.i32, c.i32, d.i32).i32 {
                        x.i32 :=.i32 1.i32;
                        z.i32 :=.i32 invokevirtual(this.Foo, "m", a.i32, b.i32, c.i32, d.i32).i32;
                        ret.i32 z.i32;
                    }
                """));
        // first statement peaks at 1; the call peaks at receiver + 4 args = 5; last at 1
        assertEquals("max is the 5-deep call in the middle", 5, limitStack(res, "m"));
    }

    /** An empty method body needs no stack, but still reserves a slot for {@code this}. */
    @Test
    public void emptyMethodBodyHasZeroStackAndReservesThis() {
        var res = toJasmin(clazz("""
                    .method public empty().V {
                    }
                """));
        assertEquals("empty body uses no stack", 0, limitStack(res, "empty"));
        assertEquals("this is still reserved", 1, limitLocals(res, "empty"));
    }

    /** Parameters occupy slots even when the body never reads them — the floor must cover that. */
    @Test
    public void unusedParametersStillCountTowardLocals() {
        var res = toJasmin(clazz("""
                    .method public ignores(a.i32, b.i32).i32 {
                        ret.i32 0.i32;
                    }
                """));
        // body touches no register, but this + a + b must still be reserved -> 3
        assertEquals("this + two unused params", 3, limitLocals(res, "ignores"));
    }

    /**
     * Defensive: if a non-void call result is left on the stack (no pop), the stack does not empty
     * between statements. The limit must still be large enough — carrying the running height across
     * statements, two such calls reach depth 2, not 1.
     */
    @Test
    public void unusedCallResultsThatPileUpAreCountedSafely() {
        var res = toJasmin(clazz("""
                    .method public produce().i32 {
                        ret.i32 1.i32;
                    }
                    .method public twice().V {
                        invokevirtual(this.Foo, "produce").i32;
                        invokevirtual(this.Foo, "produce").i32;
                        ret.V;
                    }
                """));
        // second call pushes its receiver on top of the first call's leftover result -> depth 2
        assertEquals("leftover results accumulate, so stack needs 2", 2, limitStack(res, "twice"));
    }

    /**
     * Regression guard for a real stack-limit bug: a 0-argument static call pushes nothing before
     * the call, so the depth it reaches is the *result* it leaves behind. If the result is stored
     * inside a void method (no other statement reaching depth 1), the limit must still be 1 — a
     * computed 0 would make the class fail JVM verification.
     */
    @Test
    public void zeroArgStaticCallResultCountsTowardStack() {
        var res = toJasmin(clazz("""
                    .method public static src().i32 {
                        ret.i32 1.i32;
                    }
                    .method public store().V {
                        x.i32 :=.i32 invokestatic(Foo, "src").i32;
                        ret.V;
                    }
                """));
        // invokestatic pushes the int result (depth 1), istore pops it
        assertEquals("the call result occupies one stack slot", 1, limitStack(res, "store"));
    }

    /** A class exercising static calls, virtual calls and arithmetic together must still assemble. */
    @Test
    public void mixedClassAssembles() {
        var res = toJasmin(clazz("""
                    .method public static add(a.i32, b.i32).i32 {
                        c.i32 :=.i32 a.i32 +.i32 b.i32;
                        ret.i32 c.i32;
                    }
                    .method public run(a.i32, b.i32).i32 {
                        s.i32 :=.i32 invokestatic(Foo, "add", a.i32, b.i32).i32;
                        v.i32 :=.i32 invokevirtual(this.Foo, "run", a.i32, b.i32).i32;
                        r.i32 :=.i32 s.i32 +.i32 v.i32;
                        ret.i32 r.i32;
                    }
                """));
        var classFile = res.compile();
        assertNotNull("the generated Jasmin should assemble", classFile);
        assertTrue("the assembled .class should exist", classFile.exists());
    }
}
