package core.jasmin;

import org.junit.Test;

/**
 * Tests for writing elements to multidimensional arrays (extension item 2.2.5). A multidimensional
 * array is an array whose elements are themselves arrays, so reaching a deep element walks one level
 * at a time. In OLLIR each level is a separate {@code ArrayOperand} access whose result type is one
 * dimension shallower:
 * <pre>
 *   a_0.array.array.i32   :=.array.array.i32 a.array.array.array.i32[0.i32].array.array.i32; // aaload
 *   a_0_1.array.i32       :=.array.i32       a_0.array.array.i32[1.i32].array.i32;           // aaload
 *   a_0_1.array.i32[2.i32].i32 :=.i32 13.i32;                                                 // iastore
 *   a_1.array.array.i32[2.i32].array.i32 :=.array.i32 b.array.i32;                            // aastore
 * </pre>
 * The opcode is chosen by the element type: a primitive element uses {@code iaload}/{@code iastore},
 * while an element that is itself an array (a sub-array) is a reference and uses
 * {@code aaload}/{@code aastore}. Writing a deep element therefore depends on the sub-array reads that
 * walk down to it, so both forms are exercised here.
 * <p>
 * Tests build OLLIR inline to isolate the backend, plus one real front-end ({@link #fromJmm}) test:
 * the front-end emits one {@code .array} per dimension (see {@code OptUtils.toOllirType}), so the full
 * pipeline now produces correct multidimensional OLLIR rather than collapsing {@code int[][][]} to
 * {@code int[]}.
 */
public class MyMultiDimArrayWriteJasminTest extends MyJasminTestEnv {

    // ----------------------------------------------------- sub-array (reference) access

    @Test
    public void emitsAastoreWhenStoringASubArray() {
        // a_1 is int[][]; storing an int[] (b) into it writes a reference element with aastore.
        var res = toJasmin(clazz("""
                    .method public store(a.array.array.i32, b.array.i32).V {
                        a.array.array.i32[2.i32].array.i32 :=.array.i32 b.array.i32;
                        ret.V;
                    }
                """));
        var store = method(res, "store");
        matches("storing a sub-array uses aastore", store, "aastore");
        assertFalse("a reference element write must not use iastore", store.contains("iastore"));
    }

    @Test
    public void emitsAaloadWhenReadingASubArray() {
        // Reading a[i] where a is int[][] yields an int[] reference element, loaded with aaload.
        var res = toJasmin(clazz("""
                    .method public sub(a.array.array.i32).array.i32 {
                        t.array.i32 :=.array.i32 a.array.array.i32[1.i32].array.i32;
                        ret.array.i32 t.array.i32;
                    }
                """));
        var sub = method(res, "sub");
        matches("reading a sub-array uses aaload", sub, "aaload");
        assertFalse("a reference element read must not use iaload", sub.contains("iaload"));
    }

    @Test
    public void innermostPrimitiveWriteStillUsesIastore() {
        // After walking down to the innermost int[], the final element write is a plain iastore.
        var res = toJasmin(clazz("""
                    .method public deep(a.array.array.array.i32).V {
                        a0.array.array.i32 :=.array.array.i32 a.array.array.array.i32[0.i32].array.array.i32;
                        a01.array.i32 :=.array.i32 a0.array.array.i32[1.i32].array.i32;
                        a01.array.i32[2.i32].i32 :=.i32 13.i32;
                        ret.V;
                    }
                """));
        var deep = method(res, "deep");
        // Two aaload to walk down, then iastore for the int element.
        matches("walk down with aaload then iastore the int", deep,
                "aaload[\\s\\S]*aaload[\\s\\S]*iastore");
    }

    // ----------------------------------------------------------------- descriptors

    @Test
    public void nestedArrayParameterAndReturnDescriptors() {
        var res = toJasmin(clazz("""
                    .method public method(a.array.array.array.i32, b.array.i32).array.array.array.i32 {
                        ret.array.array.array.i32 a.array.array.array.i32;
                    }
                """));
        // int[][][] is [[[I and int[] is [I in the method descriptor.
        matches("nested array descriptors", method(res, "method"),
                "method\\(\\[\\[\\[I\\[I\\)\\[\\[\\[I");
    }

    // ------------------------------------------------------------------- assembly

    @Test
    public void classWithMultiDimWriteAssembles() {
        var res = toJasmin(clazz("""
                    .method public store(a.array.array.i32, b.array.i32).V {
                        a.array.array.i32[2.i32].array.i32 :=.array.i32 b.array.i32;
                        ret.V;
                    }
                """));
        var classFile = res.compile();
        assertNotNull("a class writing a sub-array should assemble", classFile);
        assertTrue("the assembled .class should exist", classFile.exists());
    }

    // ------------------------------------------------------------------ execution

    @Test
    public void executesSubArrayStoreMutatingTheOuterArray() {
        // a[2] = b: the outer array's slot 2 now references b.
        var res = compile(toJasmin(clazz("""
                    .method public store(a.array.array.i32, b.array.i32).V {
                        a.array.array.i32[2.i32].array.i32 :=.array.i32 b.array.i32;
                        ret.V;
                    }
                """)));
        var a = new int[3][];
        var b = new int[]{10, 11, 12};
        res.invoke("store", (Object) a, (Object) b);
        assertEquals("a[2] now references b", b, a[2]);
        assertEquals("reachable through a[2]", 11, a[2][1]);
    }

    @Test
    public void executesDeepWriteAndSubArrayWrite() {
        // The full MultiDimWrite scenario: a[0][1][2] = 13 and a[1][2] = b, then return a.
        var res = compile(toJasmin(clazz("""
                    .method public method(a.array.array.array.i32, b.array.i32).array.array.array.i32 {
                        a0.array.array.i32 :=.array.array.i32 a.array.array.array.i32[0.i32].array.array.i32;
                        a01.array.i32 :=.array.i32 a0.array.array.i32[1.i32].array.i32;
                        a01.array.i32[2.i32].i32 :=.i32 13.i32;

                        a1.array.array.i32 :=.array.array.i32 a.array.array.array.i32[1.i32].array.array.i32;
                        a1.array.array.i32[2.i32].array.i32 :=.array.i32 b.array.i32;

                        ret.array.array.array.i32 a.array.array.array.i32;
                    }
                """)));
        var a = new int[4][5][3];
        var b = new int[]{10, 11, 12};
        var ret = res.invoke("method", int[][][].class, a, b).returnValue();
        assertEquals("a[0][1][2] was written", 13, ret[0][1][2]);
        assertEquals("a[1][2][0] comes from b", 10, ret[1][2][0]);
        assertEquals("a[1][2][1] comes from b", 11, ret[1][2][1]);
        assertEquals("a[1][2][2] comes from b", 12, ret[1][2][2]);
    }

    // ---------------------------------------------------- front-end integration

    @Test
    public void executesMultiDimWriteFromRealFrontEnd() {
        // Exercises the full pipeline now that toOllirType emits one '.array' per dimension, so the
        // front-end no longer collapses int[][][] to int[].
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int[][][] method(int[][][] a, int[] b) {
                        a[0][1][2] = 13;
                        a[1][2] = b;
                        return a;
                    }
                }
                """));
        var a = new int[4][5][3];
        var b = new int[]{10, 11, 12};
        var ret = res.invoke("method", int[][][].class, a, b).returnValue();
        assertEquals("front-end a[0][1][2] = 13", 13, ret[0][1][2]);
        assertEquals("front-end a[1][2][0] = b[0]", 10, ret[1][2][0]);
        assertEquals("front-end a[1][2][2] = b[2]", 12, ret[1][2][2]);
    }
}
