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

    // -------------------------------------------------------- size edge cases

    @Test
    public void executesZeroLengthArrayConstruction() {
        // new int[0] is legal: an empty but non-null array. The size push is just a zero.
        var res = compile(toJasmin(clazz("""
                    .method public make().array.i32 {
                        t.array.i32 :=.array.i32 new(array, 0.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """)));
        var ret = res.invoke("make", int[].class);
        assertNotNull("new int[0] is non-null", ret.returnValue());
        assertEquals("new int[0] has length zero", 0, ret.returnValue().length);
    }

    @Test
    public void executesLargeConstantSizeArrayConstruction() {
        // A size that does not fit in a byte still pushes correctly (currently via ldc); the array
        // is allocated at the full length.
        var res = compile(toJasmin(clazz("""
                    .method public make().array.i32 {
                        t.array.i32 :=.array.i32 new(array, 1000.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """)));
        var ret = res.invoke("make", int[].class);
        assertEquals("new int[1000] has length 1000", 1000, ret.returnValue().length);
    }

    @Test
    public void executesArrayConstructionWithMethodCallSize() {
        // The length comes from a method-call result that OLLIR has stored into a register; the
        // newarray consumes that single loaded value.
        var res = compile(toJasmin(clazz("""
                    .method public size().i32 {
                        ret.i32 4.i32;
                    }
                    .method public make().array.i32 {
                        s.i32 :=.i32 invokevirtual(this.Foo, "size").i32;
                        t.array.i32 :=.array.i32 new(array, s.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """)));
        var ret = res.invoke("make", int[].class);
        assertEquals("new int[this.size()] has length 4", 4, ret.returnValue().length);
    }

    @Test
    public void newArrayElementsAreZeroInitialized() {
        // The JVM's newarray zero-initializes every slot, so a fresh int array is all zeros.
        var res = compile(toJasmin(clazz("""
                    .method public make().array.i32 {
                        t.array.i32 :=.array.i32 new(array, 3.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """)));
        var array = res.invoke("make", int[].class).returnValue();
        assertEquals("three slots", 3, array.length);
        for (var i = 0; i < array.length; i++) {
            assertEquals("slot " + i + " is zero-initialized", 0, array[i]);
        }
    }

    // --------------------------------------------------- multiple instantiations

    @Test
    public void emitsOneNewarrayPerInstantiation() {
        var res = toJasmin(clazz("""
                    .method public make().array.i32 {
                        t0.array.i32 :=.array.i32 new(array, 2.i32).array.i32;
                        x.array.i32 :=.array.i32 t0.array.i32;
                        t1.array.i32 :=.array.i32 new(array, 3.i32).array.i32;
                        y.array.i32 :=.array.i32 t1.array.i32;
                        ret.array.i32 y.array.i32;
                    }
                """));
        // Two independent constructions emit two newarray instructions.
        assertEquals("one newarray per array construction", 2, countOccurences(res, "newarray"));
    }

    @Test
    public void executesIndependentArrayConstructions() {
        // Two arrays built in the same method are distinct objects of their own lengths; returning
        // the second proves the second construction is not aliased to the first.
        var res = compile(toJasmin(clazz("""
                    .method public make().array.i32 {
                        t0.array.i32 :=.array.i32 new(array, 2.i32).array.i32;
                        x.array.i32 :=.array.i32 t0.array.i32;
                        t1.array.i32 :=.array.i32 new(array, 3.i32).array.i32;
                        y.array.i32 :=.array.i32 t1.array.i32;
                        ret.array.i32 y.array.i32;
                    }
                """)));
        var ret = res.invoke("make", int[].class);
        assertEquals("the returned array is the second one, length 3", 3, ret.returnValue().length);
    }

    // ------------------------------------------------------- discarded result

    @Test
    public void discardedArrayInstantiationIsPopped() {
        // An array construction whose result is never assigned leaves the reference on the stack;
        // it must be popped so the stack returns to baseline.
        var res = toJasmin(clazz("""
                    .method public make().V {
                        new(array, 5.i32).array.i32;
                        ret.V;
                    }
                """));
        var make = method(res, "make");
        matches("the unused array reference is discarded", make, "newarray\\s+int[\\s\\S]*\\bpop\\b");
        assertEquals("exactly one pop for the one discarded reference", 1, countOccurences(res, "pop"));
    }

    @Test
    public void executesDiscardedArrayInstantiation() {
        // The discarded construction must still assemble and run without unbalancing the stack.
        var res = compile(toJasmin(clazz("""
                    .method public make(x.i32).i32 {
                        new(array, 5.i32).array.i32;
                        ret.i32 x.i32;
                    }
                """)));
        var ret = res.invoke("make", Integer.class, 11);
        assertEquals("the discarded array runs; make returns its own arg", Integer.valueOf(11),
                ret.returnValue());
    }

    // -------------------------------------------------------- boolean element

    @Test
    public void emitsNewarrayBooleanForBooleanArray() {
        // A boolean[] uses the 'boolean' atype rather than 'int'.
        var res = toJasmin(clazz("""
                    .method public make().array.bool {
                        t.array.bool :=.array.bool new(array, 3.i32).array.bool;
                        a.array.bool :=.array.bool t.array.bool;
                        ret.array.bool a.array.bool;
                    }
                """));
        matches("boolean[] uses newarray boolean", method(res, "make"), "newarray\\s+boolean");
    }

    @Test
    public void executesBooleanArrayConstruction() {
        var res = compile(toJasmin(clazz("""
                    .method public make().array.bool {
                        t.array.bool :=.array.bool new(array, 3.i32).array.bool;
                        a.array.bool :=.array.bool t.array.bool;
                        ret.array.bool a.array.bool;
                    }
                """)));
        var ret = res.invoke("make", boolean[].class);
        assertEquals("new boolean[3] has length 3", 3, ret.returnValue().length);
    }

    // --------------------------------------------------------------- stack limit

    @Test
    public void computedSizeReachesStackDepthTwo() {
        // The size n * 2 puts two values on the stack before the multiply collapses them; the
        // newarray itself only ever holds the single resulting length, so the peak is two.
        var res = toJasmin(clazz("""
                    .method public make(n.i32).array.i32 {
                        s0.i32 :=.i32 n.i32 *.i32 2.i32;
                        t.array.i32 :=.array.i32 new(array, s0.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """));
        assertEquals("computing the size needs a stack depth of two", 2, limitStack(res, "make"));
    }
}
