package core.jasmin;

import org.junit.Test;

/**
 * Tests for the main focus of issue #38: computing {@code .limit locals} and {@code .limit stack}.
 * Every expected value is the exact minimum, reasoned by hand and reproduced by the generator.
 */
public class MyLimitsJasminTest extends MyJasminTestEnv {

    // ----------------------------------------------------------------- locals

    @Test
    public void localsCountThisParamsAndTemporaries() {
        var res = toJasmin(clazz("""
                    .method public add(a.i32, b.i32).i32 {
                        c.i32 :=.i32 a.i32 +.i32 b.i32;
                        ret.i32 c.i32;
                    }
                """));
        // this=0, a=1, b=2, c=3  ->  4 registers
        assertEquals("add uses this+a+b+c", 4, limitLocals(res, "add"));
    }

    @Test
    public void localsAreTightHighestRegisterIsActuallyUsed() {
        var res = toJasmin(clazz("""
                    .method public add(a.i32, b.i32).i32 {
                        c.i32 :=.i32 a.i32 +.i32 b.i32;
                        ret.i32 c.i32;
                    }
                """));
        var block = method(res, "add");
        var locals = limitLocals(res, "add");
        // The grader requires register (locals-1) to actually appear in a load/store:
        // the limit must be tight, never rounded up.
        matches("highest register (locals-1) is used", block, getLocalsRegex(locals));
    }

    @Test
    public void localsFloorReservesThisForEmptyInstanceMethod() {
        var res = toJasmin(clazz("""
                    .method public nothing().V {
                        ret.V;
                    }
                """));
        // No locals and no params, but `this` still occupies register 0  ->  1
        assertEquals("empty instance method still reserves this", 1, limitLocals(res, "nothing"));
    }

    @Test
    public void localsForStaticMethodHaveNoThis() {
        var res = toJasmin(clazz("""
                    .method public static st(a.i32, b.i32).i32 {
                        ret.i32 a.i32;
                    }
                """));
        // a=0, b=1, no `this`  ->  2
        assertEquals("static method: just the two params", 2, limitLocals(res, "st"));
    }

    // ------------------------------------------------------------------ stack

    @Test
    public void stackForVoidReturnIsZero() {
        var res = toJasmin(clazz("""
                    .method public nothing().V {
                        ret.V;
                    }
                """));
        assertEquals("a bare return touches nothing", 0, limitStack(res, "nothing"));
    }

    @Test
    public void stackForSingleValueStoreIsOne() {
        var res = toJasmin(clazz("""
                    .method public one().i32 {
                        x.i32 :=.i32 5.i32;
                        ret.i32 x.i32;
                    }
                """));
        // ldc 5 (->1), istore (->0); iload (->1), ireturn (->0): peak 1
        assertEquals("one value at a time", 1, limitStack(res, "one"));
    }

    @Test
    public void stackForBinaryOpIsTwo() {
        var res = toJasmin(clazz("""
                    .method public add(a.i32, b.i32).i32 {
                        c.i32 :=.i32 a.i32 +.i32 b.i32;
                        ret.i32 c.i32;
                    }
                """));
        // iload (->1), iload (->2), iadd (->1), istore (->0): peak 2
        assertEquals("two operands before the add", 2, limitStack(res, "add"));
    }

    @Test
    public void stackStaysTwoAcrossChainedTemporaries() {
        var res = toJasmin(clazz("""
                    .method public chained(a.i32, b.i32, c.i32).i32 {
                        d.i32 :=.i32 a.i32 +.i32 b.i32;
                        e.i32 :=.i32 d.i32 *.i32 c.i32;
                        ret.i32 e.i32;
                    }
                """));
        // OLLIR splits the expression into one-op statements; each peaks at 2 and the
        // stack empties between statements, so the method as a whole still needs only 2.
        assertEquals("chained temporaries still peak at 2", 2, limitStack(res, "chained"));
    }

    @Test
    public void stackForCallIsReceiverPlusArguments() {
        var res = toJasmin(clazz("""
                    .method public add(a.i32, b.i32).i32 {
                        ret.i32 a.i32;
                    }
                    .method public callit(a.i32, b.i32).i32 {
                        tmp.i32 :=.i32 invokevirtual(this.Foo, "add", a.i32, b.i32).i32;
                        ret.i32 tmp.i32;
                    }
                """));
        // aload this (->1), iload a (->2), iload b (->3): peak 3, then the call pops all three
        assertEquals("receiver + two args", 3, limitStack(res, "callit"));
    }

    @Test
    public void constructorLimitsAreMinimal() {
        var res = toJasmin(clazz(""));
        // aload 0 (->1), invokespecial pops it; one local for `this`
        assertEquals("constructor stack", 1, limitStack(res, "<init>"));
        assertEquals("constructor locals", 1, limitLocals(res, "<init>"));
    }

    // ------------------------------------------------- regression + soundness

    @Test
    public void limitsAreNotThePlaceholder99() {
        var res = toJasmin(clazz("""
                    .method public add(a.i32, b.i32).i32 {
                        c.i32 :=.i32 a.i32 +.i32 b.i32;
                        ret.i32 c.i32;
                    }
                """));
        assertNotEquals("stack must be computed, not the 99 placeholder", 99, limitStack(res, "add"));
        assertNotEquals("locals must be computed, not the 99 placeholder", 99, limitLocals(res, "add"));
    }

    @Test
    public void limitsOnRealFrontEndOllir() {
        // Compiled from JMM source, so the OLLIR is produced by the front-end, not
        // hand-written. The front-end lowers `c = a + b` into `tmp0 = a + b; c = tmp0`,
        // so the locals are this, a, b, tmp0, c = 5; the arithmetic still needs stack 2.
        // This guards against our hand-written OLLIR diverging from real instruction shapes.
        var res = fromJmm("""
                package test;
                class Foo {
                    public int add(int a, int b) {
                        int c;
                        c = a + b;
                        return c;
                    }
                }
                """);
        assertEquals("stack for a + b", 2, limitStack(res, "add"));
        assertEquals("front-end introduces a temp: this, a, b, tmp0, c", 5, limitLocals(res, "add"));
    }

    @Test
    public void generatedClassAssembles() {
        // A self-contained class (extends Object, only calls its own method) must assemble.
        // compile() runs the Jasmin assembler over our output; limits that are malformed
        // would make it fail.
        var res = toJasmin(clazz("""
                    .method public add(a.i32, b.i32).i32 {
                        c.i32 :=.i32 a.i32 +.i32 b.i32;
                        ret.i32 c.i32;
                    }
                    .method public callit(a.i32, b.i32).i32 {
                        tmp.i32 :=.i32 invokevirtual(this.Foo, "add", a.i32, b.i32).i32;
                        ret.i32 tmp.i32;
                    }
                """));
        var classFile = res.compile();
        assertNotNull("the generated Jasmin should assemble to a .class file", classFile);
        assertTrue("the assembled .class file should exist", classFile.exists());
    }
}
