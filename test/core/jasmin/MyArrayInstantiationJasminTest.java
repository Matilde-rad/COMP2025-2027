package core.jasmin;

import org.junit.Test;

/**
 * Tests for the array-instantiation checklist item (issue iss-17): the {@code new int[n]} expression.
 * In OLLIR this is a single instruction — {@code new(array, n.i32).array.i32} — that pushes the size
 * and allocates the array, leaving its reference for the surrounding assignment to store. Unlike
 * object instantiation ({@code new C}), no separate {@code <init>} follows.
 * <p>
 * The concerns exercised, each with edge cases:
 * <ul>
 *   <li><b>{@code newarray} emission</b> — the size is pushed first, then {@code newarray int} for an
 *       {@code int[]}; the size may be a literal, a variable, or a computed expression.</li>
 *   <li><b>Array descriptors</b> — an {@code int[]} return type lowers to {@code [I}, and an array
 *       reference is stored with {@code astore} and returned with {@code areturn} (the reference paths
 *       the {@code a} type-prefix already drives).</li>
 *   <li><b>Limits</b> — a bare construction from a constant needs a stack depth of one.</li>
 *   <li><b>Execution</b> — the generated class assembles and, run through reflection, yields a real
 *       array of the requested length, for constant, variable, and computed sizes.</li>
 * </ul>
 * Tests build OLLIR inline so they isolate the backend; a couple go through the real front-end
 * ({@link #fromJmm}) to guard against hand-written OLLIR diverging from real instruction shapes.
 */
public class MyArrayInstantiationJasminTest extends MyJasminTestEnv {

    // ----------------------------------------------------------- newarray emission

    @Test
    public void emitsNewarrayIntAfterPushingTheSize() {
        var res = toJasmin(clazz("""
                    .method public make().array.i32 {
                        t.array.i32 :=.array.i32 new(array, 5.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """));
        // The length is pushed, then newarray allocates an int array of that size.
        matches("size pushed, then newarray int", method(res, "make"),
                "5[\\s\\S]*newarray\\s+int");
    }

    @Test
    public void usesVariableSizeForNewarray() {
        var res = toJasmin(clazz("""
                    .method public make(n.i32).array.i32 {
                        t.array.i32 :=.array.i32 new(array, n.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """));
        // The size operand is loaded from its register (n is parameter 1) before newarray.
        matches("variable size loaded then newarray int", method(res, "make"),
                "iload\\s+1[\\s\\S]*newarray\\s+int");
    }

    // ---------------------------------------------------------- array descriptors

    @Test
    public void arrayReturnTypeLowersToBracketI() {
        var res = toJasmin(clazz("""
                    .method public make().array.i32 {
                        t.array.i32 :=.array.i32 new(array, 5.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """));
        // int[] return type is the descriptor [I.
        matches("int[] return type is ()[I", method(res, "make"), "make\\(\\)\\[I");
    }

    @Test
    public void arrayReferenceIsStoredAndReturnedAsReference() {
        var res = toJasmin(clazz("""
                    .method public make().array.i32 {
                        t.array.i32 :=.array.i32 new(array, 5.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """));
        var make = method(res, "make");
        // An array is a reference, so it is stored with astore and returned with areturn.
        matches("array reference stored with astore", make, "astore");
        matches("array reference returned with areturn", make, "areturn");
    }

    // --------------------------------------------------------------------- limits

    @Test
    public void constantSizedConstructionNeedsStackDepthOfOne() {
        var res = toJasmin(clazz("""
                    .method public make().array.i32 {
                        t.array.i32 :=.array.i32 new(array, 5.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """));
        // Push the size (depth 1), newarray leaves the reference (still depth 1), astore clears it;
        // nothing ever stacks two values, so the limit is one.
        assertEquals("a constant-sized array construction reaches a stack depth of one",
                1, limitStack(res, "make"));
    }

    // ------------------------------------------------------------------- assembly

    @Test
    public void classWithArrayInstantiationAssembles() {
        var res = toJasmin(clazz("""
                    .method public make().array.i32 {
                        t.array.i32 :=.array.i32 new(array, 5.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """));
        var classFile = res.compile();
        assertNotNull("a class that instantiates an array should assemble", classFile);
        assertTrue("the assembled .class should exist", classFile.exists());
    }

    // ------------------------------------------------------------------ execution

    @Test
    public void executesConstantSizedArrayConstruction() {
        var res = compile(toJasmin(clazz("""
                    .method public make().array.i32 {
                        t.array.i32 :=.array.i32 new(array, 5.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """)));
        var ret = res.invoke("make", int[].class);
        assertNotNull("new int[5] yields a non-null array", ret.returnValue());
        assertEquals("the array has the requested length", 5, ret.returnValue().length);
    }

    @Test
    public void executesVariableSizedArrayConstruction() {
        var res = compile(toJasmin(clazz("""
                    .method public make(n.i32).array.i32 {
                        t.array.i32 :=.array.i32 new(array, n.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """)));
        var ret = res.invoke("make", int[].class, 123);
        assertEquals("new int[n] has length n", 123, ret.returnValue().length);
    }

    @Test
    public void executesArrayConstructionWithComputedSize() {
        // The size is an expression (n * 2 + 1): the whole computation is evaluated onto the stack
        // before newarray consumes its single top value.
        var res = compile(toJasmin(clazz("""
                    .method public make(n.i32).array.i32 {
                        s0.i32 :=.i32 n.i32 *.i32 2.i32;
                        s1.i32 :=.i32 s0.i32 +.i32 1.i32;
                        t.array.i32 :=.array.i32 new(array, s1.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """)));
        var ret = res.invoke("make", int[].class, 10);
        assertEquals("new int[n*2+1] has the computed length", 21, ret.returnValue().length);
    }

    @Test
    public void executesArrayConstructionFromRealFrontEnd() {
        // Through lexer -> parser -> semantics -> OLLIR -> Jasmin: instantiate an int array and
        // return it, proving new int[n] runs end to end on authentic instruction shapes.
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int[] make(int n) {
                        int[] a;
                        a = new int[n];
                        return a;
                    }
                }
                """));
        var ret = res.invoke("make", int[].class, 7);
        assertEquals("front-end new int[7] has length 7", 7, ret.returnValue().length);
    }
}
