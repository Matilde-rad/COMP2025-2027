package core.jasmin;

import org.junit.Test;

/**
 * Tests for the "reading elements from arrays" checklist item (issue iss-18). Reading covers two
 * distinct OLLIR forms:
 * <ul>
 *   <li><b>Element access</b> — {@code a.array.i32[idx].i32}, an {@code ArrayOperand} on the right of
 *       an assignment. It loads the array reference, pushes the index, and reads the element with
 *       {@code iaload} (an {@code int[]}; {@code baload} for {@code boolean[]}).</li>
 *   <li><b>{@code arraylength}</b> — {@code arraylength(a.array.i32).i32}, which loads the array
 *       reference and reads its length.</li>
 * </ul>
 * The concerns exercised, each with edge cases:
 * <ul>
 *   <li><b>iaload emission</b> — the array reference is loaded first, then the index, then
 *       {@code iaload}; the index may be a constant, a variable, or a computed/nested value.</li>
 *   <li><b>arraylength emission</b> — the reference is loaded, then {@code arraylength}, for a local,
 *       a parameter, and a method-call result.</li>
 *   <li><b>Limits</b> — an element read peaks at a stack depth of two (reference + index), a length
 *       read at one.</li>
 *   <li><b>Execution</b> — the generated class assembles and, run through reflection, returns the
 *       element at the requested index and the correct length, including nested and computed indices
 *       and a full front-end round-trip.</li>
 * </ul>
 * Tests build OLLIR inline so they isolate the backend; a couple go through the real front-end
 * ({@link #fromJmm}) to guard against hand-written OLLIR diverging from real instruction shapes.
 */
public class MyArrayReadJasminTest extends MyJasminTestEnv {

    // -------------------------------------------------------------- iaload emission

    @Test
    public void emitsIaloadLoadingReferenceThenIndex() {
        var res = toJasmin(clazz("""
                    .method public read(a.array.i32).i32 {
                        t.i32 :=.i32 a.array.i32[0.i32].i32;
                        ret.i32 t.i32;
                    }
                """));
        // Array reference (parameter 1) loaded first, then the index, then iaload.
        matches("aload array, push index, then iaload", method(res, "read"),
                "aload\\s+1[\\s\\S]*iaload");
    }

    @Test
    public void usesVariableIndexForIaload() {
        var res = toJasmin(clazz("""
                    .method public read(a.array.i32, i.i32).i32 {
                        t.i32 :=.i32 a.array.i32[i.i32].i32;
                        ret.i32 t.i32;
                    }
                """));
        // The index is loaded from its register (i is parameter 2) before iaload.
        matches("array then variable index then iaload", method(res, "read"),
                "aload\\s+1[\\s\\S]*iload\\s+2[\\s\\S]*iaload");
    }

    @Test
    public void readsResultStoredIntoDestination() {
        var res = toJasmin(clazz("""
                    .method public read(a.array.i32).i32 {
                        t.i32 :=.i32 a.array.i32[0.i32].i32;
                        ret.i32 t.i32;
                    }
                """));
        // The int element read is stored with istore (it is consumed by the assignment's dest).
        matches("the element is stored into its register", method(res, "read"),
                "iaload[\\s\\S]*istore");
    }

    // ---------------------------------------------------------- arraylength emission

    @Test
    public void emitsArraylengthAfterLoadingReference() {
        var res = toJasmin(clazz("""
                    .method public len(a.array.i32).i32 {
                        t.i32 :=.i32 arraylength(a.array.i32).i32;
                        ret.i32 t.i32;
                    }
                """));
        matches("aload array then arraylength", method(res, "len"),
                "aload\\s+1[\\s\\S]*arraylength");
    }

    @Test
    public void emitsArraylengthOnMethodCallResult() {
        // The array whose length is read comes from a method call stored into a temp first.
        var res = toJasmin(clazz("""
                    .method public make().array.i32 {
                        t.array.i32 :=.array.i32 new(array, 7.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        ret.array.i32 a.array.i32;
                    }
                    .method public len().i32 {
                        arr.array.i32 :=.array.i32 invokevirtual(this.Foo, "make").array.i32;
                        n.i32 :=.i32 arraylength(arr.array.i32).i32;
                        ret.i32 n.i32;
                    }
                """));
        matches("length read after the call result is loaded", method(res, "len"),
                "invokevirtual\\s+test/Foo/make\\(\\)\\[I[\\s\\S]*arraylength");
    }

    // --------------------------------------------------------------------- limits

    @Test
    public void elementReadPeaksAtStackDepthTwo() {
        var res = toJasmin(clazz("""
                    .method public read(a.array.i32, i.i32).i32 {
                        t.i32 :=.i32 a.array.i32[i.i32].i32;
                        ret.i32 t.i32;
                    }
                """));
        // The reference and the index sit on the stack together before iaload collapses them.
        assertEquals("an element read needs a stack depth of two", 2, limitStack(res, "read"));
    }

    @Test
    public void lengthReadPeaksAtStackDepthOne() {
        var res = toJasmin(clazz("""
                    .method public len(a.array.i32).i32 {
                        t.i32 :=.i32 arraylength(a.array.i32).i32;
                        ret.i32 t.i32;
                    }
                """));
        // Only the reference is on the stack; arraylength replaces it with the length.
        assertEquals("a length read needs a stack depth of one", 1, limitStack(res, "len"));
    }

    // ------------------------------------------------------------------- assembly

    @Test
    public void classWithArrayReadAssembles() {
        var res = toJasmin(clazz("""
                    .method public read(a.array.i32).i32 {
                        t.i32 :=.i32 a.array.i32[0.i32].i32;
                        ret.i32 t.i32;
                    }
                """));
        var classFile = res.compile();
        assertNotNull("a class that reads an array element should assemble", classFile);
        assertTrue("the assembled .class should exist", classFile.exists());
    }

    // ------------------------------------------------------------------ execution

    @Test
    public void executesReadAtConstantIndex() {
        var res = compile(toJasmin(clazz("""
                    .method public read(a.array.i32).i32 {
                        t.i32 :=.i32 a.array.i32[0.i32].i32;
                        ret.i32 t.i32;
                    }
                """)));
        var ret = res.invoke("read", Integer.class, (Object) new int[]{3, 4, 5, 67, 8});
        assertEquals("read a[0] = 3", Integer.valueOf(3), ret.returnValue());
    }

    @Test
    public void executesReadAtEveryVariableIndex() {
        var res = compile(toJasmin(clazz("""
                    .method public read(a.array.i32, i.i32).i32 {
                        t.i32 :=.i32 a.array.i32[i.i32].i32;
                        ret.i32 t.i32;
                    }
                """)));
        var input = new int[]{3, 4, 5, 67, 8};
        for (var n = 0; n < input.length; n++) {
            var ret = res.invoke("read", Integer.class, input, n);
            assertEquals("read a[" + n + "] = " + input[n], Integer.valueOf(input[n]), ret.returnValue());
        }
    }

    @Test
    public void executesNestedRead() {
        // arr[pos[i]]: the inner read produces the index for the outer read.
        var res = compile(toJasmin(clazz("""
                    .method public read(arr.array.i32, pos.array.i32, i.i32).i32 {
                        idx.i32 :=.i32 pos.array.i32[i.i32].i32;
                        t.i32 :=.i32 arr.array.i32[idx.i32].i32;
                        ret.i32 t.i32;
                    }
                """)));
        var arr = new int[]{3, 4, 5, 67, 8};
        var pos = new int[]{4, 3, 2, 1, 0};
        for (var n = 0; n < pos.length; n++) {
            var ret = res.invoke("read", Integer.class, arr, pos, n);
            assertEquals("arr[pos[" + n + "]] = " + arr[pos[n]], Integer.valueOf(arr[pos[n]]),
                    ret.returnValue());
        }
    }

    @Test
    public void executesReadWithComputedIndex() {
        // The index is an expression (i + 1) evaluated onto the stack before iaload.
        var res = compile(toJasmin(clazz("""
                    .method public read(a.array.i32, i.i32).i32 {
                        j.i32 :=.i32 i.i32 +.i32 1.i32;
                        t.i32 :=.i32 a.array.i32[j.i32].i32;
                        ret.i32 t.i32;
                    }
                """)));
        var input = new int[]{3, 4, 5, 67, 8};
        var ret = res.invoke("read", Integer.class, input, 2);
        assertEquals("read a[2+1] = 67", Integer.valueOf(67), ret.returnValue());
    }

    @Test
    public void executesReadFeedingArithmetic() {
        // a[0] + a[1]: two reads whose results feed an add.
        var res = compile(toJasmin(clazz("""
                    .method public sumFirstTwo(a.array.i32).i32 {
                        x.i32 :=.i32 a.array.i32[0.i32].i32;
                        y.i32 :=.i32 a.array.i32[1.i32].i32;
                        s.i32 :=.i32 x.i32 +.i32 y.i32;
                        ret.i32 s.i32;
                    }
                """)));
        var ret = res.invoke("sumFirstTwo", Integer.class, (Object) new int[]{3, 4, 5});
        assertEquals("a[0] + a[1] = 7", Integer.valueOf(7), ret.returnValue());
    }

    @Test
    public void executesLengthOfLocalArray() {
        var res = compile(toJasmin(clazz("""
                    .method public len().i32 {
                        t.array.i32 :=.array.i32 new(array, 5.i32).array.i32;
                        a.array.i32 :=.array.i32 t.array.i32;
                        n.i32 :=.i32 arraylength(a.array.i32).i32;
                        ret.i32 n.i32;
                    }
                """)));
        var ret = res.invoke("len", Integer.class);
        assertEquals("length of new int[5] is 5", Integer.valueOf(5), ret.returnValue());
    }

    @Test
    public void executesLengthOfParameterArray() {
        var res = compile(toJasmin(clazz("""
                    .method public len(a.array.i32).i32 {
                        n.i32 :=.i32 arraylength(a.array.i32).i32;
                        ret.i32 n.i32;
                    }
                """)));
        var ret = res.invoke("len", Integer.class, (Object) new int[105]);
        assertEquals("length of the passed array is 105", Integer.valueOf(105), ret.returnValue());
    }

    // ------------------------------------------------- boolean element reads

    @Test
    public void emitsBaloadForBooleanArrayRead() {
        // A boolean[] reads elements with baload rather than iaload.
        var res = toJasmin(clazz("""
                    .method public read(a.array.bool).bool {
                        t.bool :=.bool a.array.bool[0.i32].bool;
                        ret.bool t.bool;
                    }
                """));
        matches("boolean[] element read uses baload", method(res, "read"), "baload");
    }

    // ---------------------------------------------------- front-end integration

    @Test
    public void executesElementReadFromRealFrontEnd() {
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int read(int[] a, int i) {
                        return a[i];
                    }
                }
                """));
        var input = new int[]{3, 4, 5, 67, 8};
        var ret = res.invoke("read", Integer.class, input, 3);
        assertEquals("front-end a[3] = 67", Integer.valueOf(67), ret.returnValue());
    }

    @Test
    public void executesLengthReadFromRealFrontEnd() {
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int len(int[] a) {
                        return a.length;
                    }
                }
                """));
        var ret = res.invoke("len", Integer.class, (Object) new int[42]);
        assertEquals("front-end a.length = 42", Integer.valueOf(42), ret.returnValue());
    }
}
